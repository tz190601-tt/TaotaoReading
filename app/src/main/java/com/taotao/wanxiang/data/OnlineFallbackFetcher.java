package com.taotao.wanxiang.data;

import android.content.Context;

import com.taotao.wanxiang.source.BackupSourcePicker;
import com.taotao.wanxiang.source.BookDetail;
import com.taotao.wanxiang.source.BookSource;
import com.taotao.wanxiang.source.ChapterAlign;
import com.taotao.wanxiang.source.SearchBook;
import com.taotao.wanxiang.source.SourceChanger;
import com.taotao.wanxiang.source.SourceEngine;
import com.taotao.wanxiang.source.TocItem;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

public final class OnlineFallbackFetcher {

    public static final String PREF_KEY_ONLINE_FALLBACK = "online_chapter_fallback";

    public static final long BUDGET_MS = 12_000L;

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread th = new Thread(r, "online-fallback");
        th.setDaemon(true);
        return th;
    });
    private static final AtomicBoolean IN_FLIGHT = new AtomicBoolean(false);

    private OnlineFallbackFetcher() {
    }

    public static boolean isTimedOut(long startMs, long nowMs, long budgetMs) {
        return nowMs - startMs >= budgetMs;
    }

    public static String fetchBackupText(final Context ctx, final Book book,
                                         final List<Chapter> chapters, final int chapterIndex) {
        if (ctx == null || book == null || chapters == null
                || chapterIndex < 0 || chapterIndex >= chapters.size()) {
            return null;
        }
        if (!IN_FLIGHT.compareAndSet(false, true)) {
            return null;
        }
        Future<String> future = WORKER.submit(new Callable<String>() {
            @Override public String call() {
                try {
                    return fetchBackupTextInternal(ctx, book, chapters, chapterIndex);
                } finally {
                    IN_FLIGHT.set(false);
                }
            }
        });
        try {
            return future.get(BUDGET_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            return null;
        } catch (Exception e) {
            future.cancel(true);
            return null;
        }
    }

    private static String fetchBackupTextInternal(Context ctx, Book book,
                                                  List<Chapter> chapters, int chapterIndex) {
        final long deadline = System.currentTimeMillis() + BUDGET_MS;
        try {
            SourceDao dao = new SourceDao(ctx);
            SourceDao.SourceRow mainRow = book.sourceUrl == null
                    ? null : dao.getByUrl(book.sourceUrl);
            String mainName = "";
            if (mainRow != null && mainRow.rawJson != null) {
                try {
                    BookSource ms = BookSource.parse(mainRow.rawJson);
                    if (ms != null && ms.bookSourceName != null) {
                        mainName = ms.bookSourceName;
                    }
                } catch (Exception ignored) {

                }
            }
            List<SourceDao.SourceRow> rows = dao.listAll();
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
            List<BackupSourcePicker.SourceInfo> picked =
                    BackupSourcePicker.pick(infos, mainName, book.sourceUrl);
            if (picked.isEmpty()) {
                return null;
            }

            SourceDao.SourceRow row = byUrl.get(picked.get(0).url);
            if (row == null) {
                return null;
            }
            BookSource bsrc = BookSource.parse(row.rawJson);

            if (System.currentTimeMillis() > deadline) return null;
            List<SearchBook> found = SourceEngine.search(
                    bsrc, book.name == null ? "" : book.name);
            List<SourceChanger.Scored> ranked =
                    SourceChanger.rank(found, book.name, book.author, book.sourceUrl);
            if (ranked.isEmpty()) {
                return null;
            }
            if (System.currentTimeMillis() > deadline) return null;
            BookDetail detail = SourceEngine.fetchDetail(bsrc, ranked.get(0).book);
            String tocUrl = detail.tocUrl != null && !detail.tocUrl.isEmpty()
                    ? detail.tocUrl : detail.bookUrl;
            if (System.currentTimeMillis() > deadline) return null;
            List<TocItem> toc = SourceEngine.fetchToc(bsrc, detail.bookUrl, tocUrl);
            if (toc == null || toc.isEmpty()) {
                return null;
            }
            List<String> mainTitles = new ArrayList<String>();
            for (Chapter c : chapters) {
                mainTitles.add(c.title);
            }
            List<String> bTitles = new ArrayList<String>();
            for (TocItem t : toc) {
                bTitles.add(t.title);
            }
            int[] align = ChapterAlign.align(mainTitles, bTitles);
            int bi = chapterIndex < align.length ? align[chapterIndex] : -1;
            if (bi < 0 || bi >= toc.size()) {
                return null;
            }
            TocItem item = toc.get(bi);
            if (item.url == null || item.url.isEmpty()) {
                return null;
            }
            if (System.currentTimeMillis() > deadline) return null;
            String txt = SourceEngine.fetchContent(bsrc, detail.bookUrl, item.url);
            if (System.currentTimeMillis() > deadline) return null;
            return (txt == null || txt.isEmpty()) ? null : txt;
        } catch (Exception e) {

            return null;
        }
    }
}
