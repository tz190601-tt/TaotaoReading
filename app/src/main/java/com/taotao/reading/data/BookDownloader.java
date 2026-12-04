package com.taotao.reading.data;

import android.content.Context;

import com.taotao.reading.source.BookSource;
import com.taotao.reading.source.SourceEngine;
import com.taotao.reading.source.TocItem;
import com.taotao.reading.util.App;
import com.taotao.reading.util.FriendlyError;

import java.util.ArrayList;
import java.util.List;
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

    private BookDownloader() {}

    public boolean isDownloading(long bookId) {
        return activeBookId == bookId;
    }

    public boolean isBusy() {
        return activeBookId != -1;
    }

    /** 取消当前下载（已下载章节保留）。 */
    public void cancel() {
        cancelRequested = true;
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
        if (activeBookId == book.id) {
            listener = l;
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

            List<Chapter> chapters = bookDao.chapters(book.id);
            if (chapters == null || chapters.isEmpty()) {
                String tocUrl = book.tocUrl != null ? book.tocUrl : book.bookUrl;
                List<TocItem> items = SourceEngine.fetchToc(src, tocUrl);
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

            long lastNotify = System.currentTimeMillis();
            for (int idx : queue) {
                if (cancelRequested) {
                    result.cancelled = true;
                    break;
                }
                Chapter ch = chapters.get(idx);
                boolean ok = false;
                try {
                    String txt = ch.url == null ? null : cache.get(ch.url);
                    boolean fromNetwork = false;
                    if (txt == null || txt.isEmpty()) {
                        if (ch.url == null || ch.url.isEmpty()) {
                            throw new Exception("章节地址为空");
                        }
                        txt = SourceEngine.fetchContent(src, ch.url);
                        fromNetwork = true;
                    }
                    if (txt != null && !txt.isEmpty()) {
                        ok = store.put(book.id, idx, ch.url, txt);
                    }
                    if (fromNetwork) {
                        try { Thread.sleep(FETCH_GAP_MS); } catch (InterruptedException e) {
                            // 恢复中断标志，让外层取消检查能及时停下（v1.3.0 审查）
                            Thread.currentThread().interrupt();
                        }
                    }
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
            activeBookId = -1;
            final Listener l = listener;
            listener = null;
            final Result r = result;
            if (l != null) {
                App.onMain(() -> l.onFinished(book.id, r));
            }
        }
    }

    private void notifyProgress(long bookId, int done, int total, int failedCount) {
        final Listener l = listener;
        if (l == null) return;
        App.onMain(() -> l.onProgress(bookId, done, total, failedCount));
    }
}
