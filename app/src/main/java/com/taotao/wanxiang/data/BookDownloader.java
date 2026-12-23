package com.taotao.wanxiang.data;

import android.content.Context;

import com.taotao.wanxiang.source.BackupSourcePicker;
import com.taotao.wanxiang.source.BookDetail;
import com.taotao.wanxiang.source.BookSource;
import com.taotao.wanxiang.source.ChapterAlign;
import com.taotao.wanxiang.source.ChapterQuality;
import com.taotao.wanxiang.source.SearchBook;
import com.taotao.wanxiang.source.SourceChanger;
import com.taotao.wanxiang.source.SourceEngine;
import com.taotao.wanxiang.source.TocItem;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.FriendlyError;
import com.taotao.wanxiang.util.Prefs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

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
        public boolean paused;

        public String error;

        public boolean crossChecked;

        public int mainWins;

        public int backupWins;

        public int mainOnly;

        public int residualPolluted;
    }

    public static final String PREF_KEY_CROSS_CHECK = "cross_check_download";

    private static final class BackupChannel {
        BookSource source;
        List<TocItem> toc;
        int[] align;
    }

    private static final long FETCH_GAP_MS = 150L;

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

    private volatile Future<?> currentTask;
    private volatile boolean taskRunning;

    private final Object startLock = new Object();
    private Context pendingCtx;
    private Book pendingBook;
    private Listener pendingListener;
    private volatile boolean pauseRequested = false;

    private static final class Queued {
        Context ctx;
        Book book;
        Listener listener;
    }

    private final DownloadQueue<Queued> queue = new DownloadQueue<Queued>();

    private BookDownloader() {}

    public boolean isDownloading(long bookId) {
        return activeBookId == bookId;
    }

    public boolean isBusy() {
        return activeBookId != -1;
    }

    public int queuedCount() {
        synchronized (startLock) {
            return queue.size();
        }
    }

    public int queuePosition(long bookId) {
        synchronized (startLock) {
            return queue.positionOf(bookId);
        }
    }

    public boolean isQueued(long bookId) {
        synchronized (startLock) {
            return queue.contains(bookId);
        }
    }

    public boolean removeQueued(long bookId) {
        synchronized (startLock) {
            return queue.remove(bookId);
        }
    }

    public void pause() {
        Future<?> f;
        boolean running;
        synchronized (startLock) {
            if (activeBookId == -1) return;
            pauseRequested = true;
            cancelRequested = true;
            f = currentTask;
            running = taskRunning;
        }
        if (running && f != null) {
            f.cancel(true);
        }
    }

    public void cancel() {
        Future<?> f;
        boolean running;
        java.util.List<Queued> dropped =
                new java.util.ArrayList<Queued>();
        synchronized (startLock) {
            cancelRequested = true;
            pauseRequested = false;
            Queued q;
            while ((q = queue.poll()) != null) dropped.add(q);
            pendingBook = null;
            pendingCtx = null;
            pendingListener = null;
            f = currentTask;
            running = taskRunning;
        }
        if (running && f != null) {
            f.cancel(true);
        }
        for (Queued q : dropped) {
            if (q.listener != null && q.book != null) {
                final Listener l = q.listener;
                final long id = q.book.id;
                final Result r = new Result();
                r.cancelled = true;
                App.onMain(() -> l.onFinished(id, r));
            }
        }
    }

    public void cancelBook(long bookId) {
        Future<?> f = null;
        boolean running = false;
        Listener queuedListener = null;
        synchronized (startLock) {
            if (activeBookId == bookId) {
                cancelRequested = true;
                pauseRequested = false;
                f = currentTask;
                running = taskRunning;
            } else if (queue.contains(bookId)) {
                queuedListener = queueListenerOf(bookId);
                queue.remove(bookId);
            }
        }
        if (running && f != null) {
            f.cancel(true);
        }
        if (queuedListener != null) {
            final Listener l = queuedListener;
            final Result r = new Result();
            r.cancelled = true;
            App.onMain(() -> l.onFinished(bookId, r));
        }
    }

    private Listener queueListenerOf(long bookId) {
        java.util.List<Queued> held = new java.util.ArrayList<Queued>();
        Listener found = null;
        Queued q;
        while ((q = queue.poll()) != null) {
            held.add(q);
            if (q.book != null && q.book.id == bookId) {
                found = q.listener;
            }
        }
        for (Queued item : held) {
            queue.enqueue(item.book.id, item);
        }
        return found;
    }

    public void detachListener(Listener l) {
        synchronized (startLock) {
            if (listener == l) listener = null;
            if (pendingListener == l) pendingListener = null;
            java.util.List<Queued> held =
                    new java.util.ArrayList<Queued>();
            Queued q;
            while ((q = queue.poll()) != null) {
                if (q.listener == l) q.listener = null;
                held.add(q);
            }
            for (Queued item : held) {
                queue.enqueue(item.book.id, item);
            }
        }
    }

    public void cancelAndThen(Runnable action) {
        cancel();
        if (action != null) {
            exec.execute(action);
        }
    }

    public int start(Context ctx, final Book book, Listener l) {
        if (book == null) return -1;
        synchronized (startLock) {
            if (activeBookId == book.id) {
                if (cancelRequested) {

                    pendingCtx = ctx.getApplicationContext();
                    pendingBook = book;
                    pendingListener = l;
                } else {
                    listener = l;
                }
                return 0;
            }
            if (activeBookId != -1) {
                Queued q = new Queued();
                q.ctx = ctx.getApplicationContext();
                q.book = book;
                q.listener = l;
                DownloadQueue.Enqueue outcome = queue.enqueue(book.id, q);
                if (outcome == DownloadQueue.Enqueue.QUEUED) {
                    return queue.positionOf(book.id);
                }
                final Result r = new Result();
                r.error = outcome == DownloadQueue.Enqueue.FULL
                        ? "下载队列已满，请等前面的下载完成"
                        : "本书已在下载队列中";
                if (l != null) {
                    App.onMain(() -> l.onFinished(book.id, r));
                }
                return -1;
            }
            final Context appCtx = ctx.getApplicationContext();
            listener = l;
            cancelRequested = false;
            activeBookId = book.id;
            taskRunning = false;
            pauseRequested = false;
            currentTask = exec.submit(() -> run(appCtx, book));
            return 0;
        }
    }

    public boolean resumeQueue() {
        synchronized (startLock) {
            if (activeBookId != -1) return false;
            Queued next = queue.poll();
            if (next == null) return false;
            listener = next.listener;
            cancelRequested = false;
            pauseRequested = false;
            activeBookId = next.book.id;
            taskRunning = false;
            Context nc = next.ctx;
            Book nb = next.book;
            currentTask = exec.submit(() -> run(nc, nb));
            return true;
        }
    }

    private void run(Context ctx, Book book) {
        taskRunning = true;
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

            final boolean comic = src.isComic();

            List<Chapter> chapters = bookDao.chapters(book.id);
            if (chapters == null || chapters.isEmpty()) {
                String tocUrl = book.tocUrl != null ? book.tocUrl : book.bookUrl;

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
                if (!chapters.isEmpty()) {
                    bookDao.saveChaptersIfSource(book.id, chapters, book.sourceUrl, book.bookUrl);
                }
            }
            if (chapters == null || chapters.isEmpty()) {
                result.error = "没有可下载的章节（目录为空）";
                return;
            }

            final int total = chapters.size();
            result.total = total;
            Set<Integer> have = store.downloadedIndexes(book.id);
            List<Integer> queue = DownloadLogic.pending(total, have);

            int done = DownloadLogic.validDoneCount(total, have);
            List<Integer> failed = new ArrayList<Integer>();
            store.saveMetaForSource(book.id, total, done, DownloadedStore.STATUS_DOWNLOADING,
                    failed, book.sourceUrl, book.bookUrl);
            notifyProgress(book.id, done, total, 0);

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
                if (!store.isSourceCurrent(book.id, book.sourceUrl, book.bookUrl)) {
                    result.error = "书籍来源已变更，已停止旧下载";
                    break;
                }
                Chapter ch = chapters.get(idx);
                boolean ok = false;
                try {
                    if (comic) {
                        ok = downloadComicChapter(ctx, cache, store, src, book.id,
                                book.bookUrl, idx, ch, cacheScope(book, true));
                    } else {

                    String mainTxt = ch.url == null ? null
                            : cache.get(ContentCache.key(cacheScope(book, false), ch.url));
                    if ((mainTxt == null || mainTxt.isEmpty())
                            && ch.url != null && !ch.url.isEmpty()) {
                        try {
                            mainTxt = SourceEngine.fetchContent(src, book.bookUrl, ch.url);
                        } catch (Exception ignored) {
                            mainTxt = null;
                        } finally {

                            gapSleep();
                        }
                    }
                    String winTxt = mainTxt;
                    String winUrl = ch.url;
                    int winKind = 0;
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
                            if (cancelRequested) break;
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
                                bt = null;
                            } finally {
                                gapSleep();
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
                        ok = store.putForSource(book.id, idx, winUrl, winTxt,
                                book.sourceUrl, book.bookUrl);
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
                if (now - lastNotify >= PROGRESS_GAP_MS
                        || done + failed.size() >= total) {
                    lastNotify = now;
                    notifyProgress(book.id, done, total, failed.size());
                    store.saveMetaForSource(book.id, total, done,
                            DownloadedStore.STATUS_DOWNLOADING, failed,
                            book.sourceUrl, book.bookUrl);
                }
            }

            result.mainWins = mainWins;
            result.backupWins = backupWins;
            result.mainOnly = mainOnly;
            result.residualPolluted = residualPolluted;
            result.done = DownloadLogic.validDoneCount(total, store.downloadedIndexes(book.id));
            result.failed = failed;
            result.paused = pauseRequested;
            int status = result.cancelled
                    ? DownloadedStore.STATUS_PARTIAL
                    : (failed.isEmpty() && DownloadLogic.isComplete(total, result.done)
                            ? DownloadedStore.STATUS_COMPLETE
                            : DownloadedStore.STATUS_PARTIAL);
            if (result.error == null) {
                store.saveMetaForSource(book.id, total, result.done, status, failed,
                        book.sourceUrl, book.bookUrl);
                notifyProgress(book.id, result.done, total, failed.size());
            }
        } catch (Exception e) {
            result.error = FriendlyError.of(e);
            try {
                DownloadedStore.Meta m = store.meta(book.id);
                if (m != null) {
                    store.saveMetaForSource(book.id, m.total, store.count(book.id),
                            DownloadedStore.STATUS_PARTIAL, m.failed,
                            book.sourceUrl, book.bookUrl);
                }
            } catch (Exception ignored) {

            }
        } finally {
            final Listener l;
            synchronized (startLock) {
                activeBookId = -1;
                taskRunning = false;
                currentTask = null;
                l = listener;
                listener = null;
                Queued next = null;
                if (pendingBook == null && !pauseRequested) {
                    next = queue.poll();
                }
                if (next != null) {
                    listener = next.listener;
                    cancelRequested = false;
                    activeBookId = next.book.id;
                    Context nc = next.ctx;
                    Book nb = next.book;
                    currentTask = exec.submit(() -> run(nc, nb));
                } else if (pendingBook != null) {
                    Context pc = pendingCtx;
                    Book pb = pendingBook;
                    pendingCtx = null;
                    pendingBook = null;
                    listener = pendingListener;
                    pendingListener = null;
                    cancelRequested = false;
                    pauseRequested = false;
                    activeBookId = pb.id;
                    currentTask = exec.submit(() -> run(pc, pb));
                }
            }
            final Result r = result;
            if (l != null) {
                App.onMain(() -> l.onFinished(book.id, r));
            }
        }
    }

    private boolean downloadComicChapter(Context ctx, ContentCache cache,
                                         DownloadedStore store, BookSource src,
                                         long bookId, String bookUrl, int idx, Chapter ch,
                                         String cacheScope) {
        try {
            String cacheKey = ch.url == null ? null
                    : ContentCache.key(cacheScope, ch.url);
            String listText = cacheKey == null ? null : cache.get(cacheKey);
            List<String> urls = com.taotao.wanxiang.source.ComicPages.splitImages(listText);
            if (urls.isEmpty()) {
                if (ch.url == null || ch.url.isEmpty()) {
                    return false;
                }
                urls = SourceEngine.fetchComicImages(src, bookUrl, ch.url);
                listText = com.taotao.wanxiang.source.ComicPages.joinImages(urls);

                if (!listText.isEmpty() && !cancelRequested && cacheKey != null) {
                    cache.put(cacheKey, listText);
                }
            }
            if (urls.isEmpty() || listText == null || listText.isEmpty()) {
                return false;
            }
            int got = 0;
            for (String u : urls) {
                if (cancelRequested
                        || !store.isSourceCurrent(bookId, src.bookSourceUrl, bookUrl)) {
                    break;
                }
                if (ComicImageLoader.downloadToCache(ctx, u)) {
                    got++;
                }
                gapSleep();
            }
            if (got < urls.size()
                    || !store.isSourceCurrent(bookId, src.bookSourceUrl, bookUrl)) {
                return false;
            }
            return store.putForSource(bookId, idx, ch.url, listText,
                    src.bookSourceUrl, bookUrl);
        } catch (Exception e) {
            return false;
        }
    }

    private void gapSleep() {
        if (cancelRequested) return;
        try {
            Thread.sleep(FETCH_GAP_MS);
        } catch (InterruptedException e) {

        }
    }

    private static String cacheScope(Book book, boolean comic) {
        return ContentCache.scope(comic ? "comic" : "text", book.id, book.sourceUrl);
    }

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

                }
            }
        } catch (Exception ignored) {

        }
        return out;
    }

    private void notifyProgress(long bookId, int done, int total, int failedCount) {
        final Listener l = listener;
        if (l == null) return;
        App.onMain(() -> l.onProgress(bookId, done, total, failedCount));
    }
}
