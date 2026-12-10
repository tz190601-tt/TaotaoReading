package com.taotao.reading.data;

import android.content.Context;

import com.taotao.reading.source.BackupSourcePicker;
import com.taotao.reading.source.BookDetail;
import com.taotao.reading.source.BookSource;
import com.taotao.reading.source.ChapterAlign;
import com.taotao.reading.source.ChapterQuality;
import com.taotao.reading.source.SearchBook;
import com.taotao.reading.source.SourceChanger;
import com.taotao.reading.source.SourceEngine;
import com.taotao.reading.source.TocItem;
import com.taotao.reading.util.App;
import com.taotao.reading.util.FriendlyError;
import com.taotao.reading.util.Prefs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 整本下载执行器（1.0.5）：按目录逐章抓正文存入 {@link DownloadedStore}。
 *
 * <p>口径：单任务单线程串行抓取，网络抓取之间留间隔，对源站礼貌；
 * 已下载章跳过、临时缓存命中直接转存，都不发网络请求；单章失败只记录
 * 章下标并继续，绝不整本作废；可取消，取消后已下章节保留，下次续下。
 * 回调一律切主线程。进程级单例（同一时刻只下一本书）。</p>
 *
 * <p>v1.6.0 多源交叉校验（开关 {@link #PREF_KEY_CROSS_CHECK}，默认开）：
 * 开启时下载前从其他已启用书源解析同一本书（选取见
 * {@link BackupSourcePicker}，目录对齐见 {@link ChapterAlign}），
 * 每章主源之外再抓 1–2 个备用源同章，按洁净度整章选优
 * （{@link ChapterQuality}）后存胜出原文；备用解析/抓取失败一律
 * 静默回退主源，绝不阻塞下载。关闭时行为与 v1.5.3 完全一致。</p>
 */
public final class BookDownloader {

    public interface Listener {
        void onProgress(long bookId, int done, int total, int failedCount);
        void onFinished(long bookId, Result result);
    }

    public static final class Result {
        public int total;
        public int done;
        public List<Integer> failed = new ArrayList<Integer>();
        public boolean cancelled;
        /** 整本级失败的人话原因（书源不存在/目录拉取失败等）；null 表示流程正常结束。 */
        public String error;
        /** 本轮是否实际启用了多源交叉校验（至少解析出一个备用源）。 */
        public boolean crossChecked;
        /** 交叉校验计数（仅统计本轮成功存下的章）：主源胜出章数。 */
        public int mainWins;
        /** 交叉校验计数：备用源胜出章数。 */
        public int backupWins;
        /** 交叉校验计数：仅主源可得（无备用候选）的章数。 */
        public int mainOnly;
        /**
         * 残留污染计数（v1.9.0）：本轮成功存下的章节里，胜出原文仍属
         * 重污染（{@link ChapterQuality#isHeavilyPolluted}）的章数——
         * 全源都脏时选优只能挑最不脏的，存下来的仍可能是脏章，如实计数
         * 供完成提示告知用户，不假装校验过就干净。
         */
        public int residualPolluted;
    }

    /** 「多源交叉校验」开关的 Prefs 键（「我的 → 下载」里拨动），默认开。 */
    public static final String PREF_KEY_CROSS_CHECK = "cross_check_download";

    /** 一个已解析就绪的备用源通道：书源 + 其目录 + 对齐到主目录的下标表。 */
    private static final class BackupChannel {
        BookSource source;
        List<TocItem> toc;
        int[] align;
    }

    /** 相邻两次网络抓取的最小间隔（毫秒）：串行 + 限速，不把源站打挂。 */
    private static final long FETCH_GAP_MS = 150L;
    /** 进度回调节流：至少间隔这么久才再发一次（最后一章必发）。 */
    private static final long PROGRESS_GAP_MS = 150L;

    private static final BookDownloader INSTANCE = new BookDownloader();

    public static BookDownloader get() { return INSTANCE; }

    private final ExecutorService exec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "book-downloader");
        t.setDaemon(true);
        return t;
    });

    private volatile long activeBookId = -1;
    private volatile boolean cancelRequested = false;
    private volatile Listener listener;
    /** 取消后立即重下同书的排队重启（审查 H7），由 startLock 保护。 */
    private final Object startLock = new Object();
    private Context pendingCtx;
    private Book pendingBook;
    private Listener pendingListener;

    private BookDownloader() {}

    public boolean isDownloading(long bookId) {
        return activeBookId == bookId;
    }

    public boolean isBusy() {
        return activeBookId != -1;
    }

    /** 取消当前下载（已下载章节保留）。 */
    public void cancel() {
        synchronized (startLock) {
            cancelRequested = true;
            pendingBook = null;
            pendingCtx = null;
            pendingListener = null;
        }
    }

    /** 取消当前任务，并在下载线程真正退出后执行清理动作。 */
    public void cancelAndThen(Runnable action) {
        cancelRequested = true;
        if (action != null) {
            exec.execute(action);
        }
    }

    /**
     * 开始/续下整本。已在下载同一本书时只换监听器（进度不断）；
     * 正在下另一本书时以 error 回调拒绝，避免多任务并发打源站。
     */
    public void start(Context ctx, final Book book, Listener l) {
        if (book == null) return;
        synchronized (startLock) {
            if (activeBookId == book.id) {
                if (cancelRequested) {
                    // 审查 H7：取消后立即重下同书——排队等当前任务退出后重启，
                    // 不再只换 listener 把重下吞掉
                    pendingCtx = ctx.getApplicationContext();
                    pendingBook = book;
                    pendingListener = l;
                } else {
                    listener = l;
                }
                return;
            }
            if (activeBookId != -1) {
                final Result r = new Result();
                r.error = "另一本书正在下载中，请等它完成或先取消";
                if (l != null) {
                    App.onMain(() -> l.onFinished(book.id, r));
                }
                return;
            }
            final Context appCtx = ctx.getApplicationContext();
            listener = l;
            cancelRequested = false;
            activeBookId = book.id;
            exec.execute(() -> run(appCtx, book));
        }
    }

    private void run(Context ctx, Book book) {
        Result result = new Result();
        BookDao bookDao = new BookDao(ctx);
        DownloadedStore store = new DownloadedStore(ctx);
        ContentCache cache = new ContentCache(ctx);
        try {
            if (book.type != 1) {
                result.error = "本地书籍已保存在设备上，无需下载";
                return;
            }
            SourceDao.SourceRow row = book.sourceUrl == null
                    ? null : new SourceDao(ctx).getByUrl(book.sourceUrl);
            if (row == null || row.rawJson == null) {
                result.error = "书源不存在，无法下载（可先换源再试）";
                return;
            }
            BookSource src = BookSource.parse(row.rawJson);
            // v2.1.0：漫画书（type=2）下载走图片分支：清单文本 + 图片落盘，
            // 不做文字口径的多源交叉校验与污染计分（对 URL 清单无意义）
            final boolean comic = src.isComic();

            List<Chapter> chapters = bookDao.chapters(book.id);
            if (chapters == null || chapters.isEmpty()) {
                String tocUrl = book.tocUrl != null ? book.tocUrl : book.bookUrl;
                // 存量 tocUrl 若其实是详情页地址，先重新推导（同阅读器口径）
                SearchBook sb = new SearchBook();
                sb.name = book.name;
                sb.author = book.author;
                sb.bookUrl = book.bookUrl;
                sb.tocUrl = tocUrl;
                sb.sourceUrl = book.sourceUrl;
                tocUrl = SourceEngine.resolveTocUrl(src, sb, tocUrl);
                List<TocItem> items = SourceEngine.fetchToc(src, book.bookUrl, tocUrl);
                chapters = new ArrayList<Chapter>();
                if (items != null) {
                    for (int i = 0; i < items.size(); i++) {
                        Chapter c = new Chapter();
                        c.bookId = book.id;
                        c.index = i;
                        c.title = items.get(i).title;
                        c.url = items.get(i).url;
                        chapters.add(c);
                    }
                }
                if (!chapters.isEmpty()) bookDao.saveChapters(book.id, chapters);
            }
            if (chapters == null || chapters.isEmpty()) {
                result.error = "没有可下载的章节（目录为空）";
                return;
            }

            final int total = chapters.size();
            result.total = total;
            Set<Integer> have = store.downloadedIndexes(book.id);
            List<Integer> queue = DownloadLogic.pending(total, have);
            int done = total - queue.size();
            List<Integer> failed = new ArrayList<Integer>();
            store.saveMeta(book.id, total, done, DownloadedStore.STATUS_DOWNLOADING, failed);
            notifyProgress(book.id, done, total, 0);

            // v1.6.0：交叉校验准备（开关关或无待下章节时跳过，行为同旧版）；
            // 解析失败整体静默回退纯主源下载
            List<BackupChannel> backups = new ArrayList<BackupChannel>();
            if (!comic && !queue.isEmpty()
                    && Prefs.getBool(ctx, PREF_KEY_CROSS_CHECK, true)) {
                backups = prepareBackups(ctx, book, src, chapters);
            }
            result.crossChecked = !backups.isEmpty();
            int mainWins = 0;
            int backupWins = 0;
            int mainOnly = 0;
            int residualPolluted = 0;

            long lastNotify = System.currentTimeMillis();
            for (int idx : queue) {
                if (cancelRequested) {
                    result.cancelled = true;
                    break;
                }
                Chapter ch = chapters.get(idx);
                boolean ok = false;
                try {
                    if (comic) {
                        ok = downloadComicChapter(ctx, cache, store, src, book.id,
                                book.bookUrl, idx, ch);
                    } else {
                    // 主源正文：缓存优先、其次网络（与旧版同口径）；
                    // 抓取异常不直接判失败——交叉校验开启时备用源还能兜底
                    String mainTxt = ch.url == null ? null : cache.get(ch.url);
                    if ((mainTxt == null || mainTxt.isEmpty())
                            && ch.url != null && !ch.url.isEmpty()) {
                        try {
                            mainTxt = SourceEngine.fetchContent(src, book.bookUrl, ch.url);
                        } catch (Exception ignored) {
                            mainTxt = null;
                        } finally {
                            // v2.0.1：失败路径也留间隔——原先只有成功才睡，
                            // 源站秒拒时逐章失败几乎无间隔，与类注释的礼貌口径不符
                            gapSleep();
                        }
                    }
                    String winTxt = mainTxt;
                    String winUrl = ch.url;
                    int winKind = 0; // 0=未定/纯主源 1=主源胜出 2=备用胜出 3=仅主源可得
                    if (!backups.isEmpty()) {
                        List<ChapterQuality.Candidate> cands =
                                new ArrayList<ChapterQuality.Candidate>();
                        List<String> candUrls = new ArrayList<String>();
                        if (mainTxt != null && !mainTxt.isEmpty()) {
                            cands.add(new ChapterQuality.Candidate(mainTxt, true));
                            candUrls.add(ch.url);
                        }
                        boolean gotBackup = false;
                        for (BackupChannel b : backups) {
                            int bi = idx < b.align.length ? b.align[idx] : -1;
                            if (bi < 0 || bi >= b.toc.size()) {
                                continue;
                            }
                            TocItem item = b.toc.get(bi);
                            if (item.url == null || item.url.isEmpty()) {
                                continue;
                            }
                            String bt = null;
                            try {
                                bt = SourceEngine.fetchContent(b.source, item.url);
                            } catch (Exception ignored) {
                                bt = null; // 单个备用源单章失败：静默跳过
                            } finally {
                                gapSleep(); // v2.0.1：同主源路径，失败也留间隔
                            }
                            if (bt != null && !bt.isEmpty()) {
                                cands.add(new ChapterQuality.Candidate(bt, false));
                                candUrls.add(item.url);
                                gotBackup = true;
                            }
                        }
                        if (!cands.isEmpty()) {
                            int w = ChapterQuality.pickBest(cands);
                            winTxt = cands.get(w).text;
                            winUrl = candUrls.get(w);
                            winKind = !gotBackup ? 3 : (cands.get(w).main ? 1 : 2);
                        }
                    }
                    if (winTxt != null && !winTxt.isEmpty()) {
                        ok = store.put(book.id, idx, winUrl, winTxt);
                    }
                    if (ok && ChapterQuality.isHeavilyPolluted(winTxt)) {
                        residualPolluted++;
                    }
                    if (ok && result.crossChecked) {
                        if (winKind == 1) {
                            mainWins++;
                        } else if (winKind == 2) {
                            backupWins++;
                        } else {
                            mainOnly++;
                        }
                    }
                    } // else（文字章节路径）结束
                } catch (Exception e) {
                    ok = false;
                }
                if (ok) {
                    done++;
                } else {
                    failed.add(idx);
                }
                long now = System.currentTimeMillis();
                if (now - lastNotify >= PROGRESS_GAP_MS || done + failed.size() >= queue.size() + have.size()) {
                    lastNotify = now;
                    notifyProgress(book.id, done, total, failed.size());
                    store.saveMeta(book.id, total, done,
                            DownloadedStore.STATUS_DOWNLOADING, failed);
                }
            }

            result.mainWins = mainWins;
            result.backupWins = backupWins;
            result.mainOnly = mainOnly;
            result.residualPolluted = residualPolluted;
            result.done = Math.min(total, store.count(book.id));
            result.failed = failed;
            int status = result.cancelled
                    ? DownloadedStore.STATUS_PARTIAL
                    : (failed.isEmpty() && DownloadLogic.isComplete(total, result.done)
                            ? DownloadedStore.STATUS_COMPLETE
                            : DownloadedStore.STATUS_PARTIAL);
            store.saveMeta(book.id, total, result.done, status, failed);
            notifyProgress(book.id, result.done, total, failed.size());
        } catch (Exception e) {
            result.error = FriendlyError.of(e);
            try {
                DownloadedStore.Meta m = store.meta(book.id);
                if (m != null) {
                    store.saveMeta(book.id, m.total, store.count(book.id),
                            DownloadedStore.STATUS_PARTIAL, m.failed);
                }
            } catch (Exception ignored) {
                // 元数据回写失败不掩盖原始错误
            }
        } finally {
            final Listener l;
            synchronized (startLock) {
                activeBookId = -1;
                l = listener;
                listener = null;
                if (pendingBook != null) {
                    Context pc = pendingCtx;
                    Book pb = pendingBook;
                    pendingCtx = null;
                    pendingBook = null;
                    listener = pendingListener;
                    pendingListener = null;
                    cancelRequested = false;
                    activeBookId = pb.id;
                    exec.execute(() -> run(pc, pb));
                }
            }
            final Result r = result;
            if (l != null) {
                App.onMain(() -> l.onFinished(book.id, r));
            }
        }
    }

    /**
     * 漫画章节下载（v2.1.0）：抓图片清单 → 清单文本存入 DownloadedStore
     * （与正文缓存同一语义借用：content 存「每行一个图片 URL」，见
     * ComicPages 类注释）→ 图片逐张落盘到 ComicImageLoader 磁盘缓存。
     * 成功口径（v2.3.19 审查 H4）：全部图片落盘后才存清单并算成功；
     * 缺图/取消整章判失败进 failed 列表，续下时会重试，不再出现
     * 「清单已落库、图没下完却报完成且永不续下」。
     */
    private boolean downloadComicChapter(Context ctx, ContentCache cache,
                                         DownloadedStore store, BookSource src,
                                         long bookId, String bookUrl, int idx, Chapter ch) {
        try {
            String listText = ch.url == null ? null : cache.get(ch.url);
            List<String> urls = com.taotao.reading.source.ComicPages.splitImages(listText);
            if (urls.isEmpty()) {
                if (ch.url == null || ch.url.isEmpty()) {
                    return false;
                }
                urls = SourceEngine.fetchComicImages(src, bookUrl, ch.url);
                listText = com.taotao.reading.source.ComicPages.joinImages(urls);
                if (!listText.isEmpty()) {
                    cache.put(ch.url, listText);
                }
            }
            if (urls.isEmpty() || listText == null || listText.isEmpty()) {
                return false;
            }
            int got = 0;
            for (String u : urls) {
                if (cancelRequested) {
                    break;
                }
                if (ComicImageLoader.downloadToCache(ctx, u)) {
                    got++;
                }
                gapSleep();
            }
            if (got < urls.size()) {
                return false;
            }
            return store.put(bookId, idx, ch.url, listText);
        } catch (Exception e) {
            return false;
        }
    }

    /** 两次网络抓取之间的礼貌间隔；被中断时恢复中断标志（v1.3.0 审查口径）。 */
    private void gapSleep() {
        try {
            Thread.sleep(FETCH_GAP_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 交叉校验准备：按 {@link BackupSourcePicker} 选出备用源，逐个搜索同一本书
     * （{@link SourceChanger#rank} 按书名归一化相等/作者相符打分取最佳）、
     * 抓详情与目录、与主目录对齐。任一备用源解析失败只跳过该源；
     * 整体异常返回已就绪的部分（可为空），绝不抛出。
     */
    private List<BackupChannel> prepareBackups(Context ctx, Book book,
                                               BookSource mainSrc, List<Chapter> chapters) {
        List<BackupChannel> out = new ArrayList<BackupChannel>();
        try {
            List<SourceDao.SourceRow> rows = new SourceDao(ctx).listAll();
            List<BackupSourcePicker.SourceInfo> infos =
                    new ArrayList<BackupSourcePicker.SourceInfo>();
            Map<String, SourceDao.SourceRow> byUrl =
                    new HashMap<String, SourceDao.SourceRow>();
            int ord = 0;
            for (SourceDao.SourceRow r : rows) {
                if (r == null || !r.enabled || r.rawJson == null || r.url == null) {
                    continue;
                }
                infos.add(new BackupSourcePicker.SourceInfo(r.name, r.url, r.group, ord++));
                byUrl.put(r.url, r);
            }
            List<BackupSourcePicker.SourceInfo> picked = BackupSourcePicker.pick(
                    infos, mainSrc == null ? "" : mainSrc.bookSourceName, book.sourceUrl);
            List<String> mainTitles = new ArrayList<String>();
            for (Chapter c : chapters) {
                mainTitles.add(c.title);
            }
            String keyword = book.name == null ? "" : book.name;
            for (BackupSourcePicker.SourceInfo info : picked) {
                if (cancelRequested) {
                    break;
                }
                try {
                    SourceDao.SourceRow row = byUrl.get(info.url);
                    if (row == null) {
                        continue;
                    }
                    BookSource bsrc = BookSource.parse(row.rawJson);
                    List<SearchBook> found = SourceEngine.search(bsrc, keyword);
                    List<SourceChanger.Scored> ranked =
                            SourceChanger.rank(found, book.name, book.author, book.sourceUrl);
                    if (ranked.isEmpty()) {
                        continue;
                    }
                    SearchBook best = ranked.get(0).book;
                    BookDetail detail = SourceEngine.fetchDetail(bsrc, best);
                    String tocUrl = detail.tocUrl != null && !detail.tocUrl.isEmpty()
                            ? detail.tocUrl : detail.bookUrl;
                    List<TocItem> toc = SourceEngine.fetchToc(bsrc, tocUrl);
                    if (toc == null || toc.isEmpty()) {
                        continue;
                    }
                    List<String> bTitles = new ArrayList<String>();
                    for (TocItem t : toc) {
                        bTitles.add(t.title);
                    }
                    BackupChannel ch = new BackupChannel();
                    ch.source = bsrc;
                    ch.toc = toc;
                    ch.align = ChapterAlign.align(mainTitles, bTitles);
                    out.add(ch);
                } catch (Exception ignored) {
                    // 单个备用源解析失败：静默跳过，不影响其余备用源与主下载
                }
            }
        } catch (Exception ignored) {
            // 准备阶段整体失败：回退纯主源下载
        }
        return out;
    }

    private void notifyProgress(long bookId, int done, int total, int failedCount) {
        final Listener l = listener;
        if (l == null) return;
        App.onMain(() -> l.onProgress(bookId, done, total, failedCount));
    }
}
