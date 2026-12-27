package com.taotao.wanxiang.source;

import android.content.Context;

import com.taotao.wanxiang.data.Book;
import com.taotao.wanxiang.data.BookDao;
import com.taotao.wanxiang.data.Chapter;
import com.taotao.wanxiang.data.SourceDao;
import com.taotao.wanxiang.util.App;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class SourceSwitchHelper {

    private SourceSwitchHelper() {
    }

    public static class Result {
        public Book book;
        public List<Chapter> chapters;
        public SourceChanger.MapResult map;
        public String sourceName;
    }

    private static final long CANDIDATE_WAIT_SECONDS = 30L;

    static void ensurePersisted(boolean ok) throws Exception {
        if (!ok) {
            throw new Exception("换源落库失败，书籍数据未变更");
        }
    }

    public static List<SourceChanger.Scored> searchCandidates(Context ctx, final String name,
                                                               String author, String excludeSourceUrl) {
        List<SourceDao.SourceRow> rows = new SourceDao(ctx).listAll();
        final List<SourceDao.SourceRow> targets = new ArrayList<SourceDao.SourceRow>();
        for (SourceDao.SourceRow r : rows) {
            if (r == null || !r.enabled || r.rawJson == null) continue;
            if (excludeSourceUrl != null && excludeSourceUrl.equals(r.url)) continue;
            targets.add(r);
        }
        final List<SearchBook> all = Collections.synchronizedList(new ArrayList<SearchBook>());
        if (!targets.isEmpty()) {
            final CountDownLatch latch = new CountDownLatch(targets.size());

            final long deadlineMs = System.currentTimeMillis()
                    + CANDIDATE_WAIT_SECONDS * 1000L;
            for (final SourceDao.SourceRow row : targets) {
                App.submitSearch(new Runnable() {
                    @Override public void run() {
                        try {

                            if (System.currentTimeMillis() > deadlineMs) {
                                return;
                            }
                            BookSource src = BookSource.parse(row.rawJson);
                            List<SearchBook> found =
                                    SourceEngine.search(src, name, deadlineMs);
                            if (found != null) {
                                all.addAll(found);
                            }
                        } catch (Exception ignored) {

                        } finally {
                            latch.countDown();
                        }
                    }
                }, latch::countDown);
            }
            try {
                latch.await(CANDIDATE_WAIT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        final List<SearchBook> snapshot;
        synchronized (all) {
            snapshot = new ArrayList<SearchBook>(all);
        }
        return SourceChanger.rank(snapshot, name, author, excludeSourceUrl);
    }

    public static Result switchBook(Context ctx, Book book, List<Chapter> oldChapters,
                                    int oldIndex, SearchBook target) throws Exception {
        return switchBook(ctx, book, oldChapters, oldIndex, target, null);
    }

    public static Result switchBook(Context ctx, Book book, List<Chapter> oldChapters,
                                    int oldIndex, SearchBook target,
                                    String anchor) throws Exception {
        if (book == null || target == null) {
            throw new Exception("换源参数无效");
        }
        SourceDao.SourceRow row = new SourceDao(ctx).getByUrl(target.sourceUrl);
        if (row == null || row.rawJson == null) {
            throw new Exception("目标书源不存在");
        }
        BookSource src = BookSource.parse(row.rawJson);

        BookDetail detail = SourceEngine.fetchDetail(src, target);
        String newBookUrl = detail.bookUrl != null && !detail.bookUrl.isEmpty()
                ? detail.bookUrl : target.bookUrl;
        String newTocUrl = detail.tocUrl != null && !detail.tocUrl.isEmpty()
                ? detail.tocUrl : newBookUrl;

        List<TocItem> toc = SourceEngine.fetchToc(src, newBookUrl, newTocUrl);
        if (toc == null || toc.isEmpty()) {
            throw new Exception("新书源目录为空");
        }
        List<Chapter> newChapters = new ArrayList<Chapter>();
        List<String> newTitles = new ArrayList<String>();
        for (int i = 0; i < toc.size(); i++) {
            Chapter c = new Chapter();
            c.bookId = book.id;
            c.index = i;
            c.title = toc.get(i).title;
            c.url = toc.get(i).url;
            newChapters.add(c);
            newTitles.add(c.title);
        }

        List<String> oldTitles = new ArrayList<String>();
        if (oldChapters != null) {
            for (Chapter c : oldChapters) {
                oldTitles.add(c == null ? "" : c.title);
            }
        }
        SourceChanger.MapResult map = SourceChanger.mapChapter(oldTitles, oldIndex, newTitles);
        int mapped = map.index < 0 ? 0 : map.index;

        Book updated = copyOf(book);
        updated.sourceUrl = target.sourceUrl;
        updated.bookUrl = newBookUrl;
        updated.tocUrl = newTocUrl;
        if (detail.lastChapter != null && !detail.lastChapter.isEmpty()) {
            updated.lastChapterTitle = detail.lastChapter;
        } else {
            updated.lastChapterTitle = newTitles.get(newTitles.size() - 1);
        }
        updated.totalChapters = newChapters.size();
        updated.lastChapterIndex = mapped;
        updated.lastReadOffset = 0;
        if (anchor != null && !anchor.trim().isEmpty()) {
            updated.lastReadAnchor = anchor;
        }

        BookDao dao = new BookDao(ctx);
        ensurePersisted(dao.applySourceSwitch(updated, newChapters, mapped, 0));
        copyInto(updated, book);

        Result r = new Result();
        r.book = book;
        r.chapters = newChapters;
        r.map = new SourceChanger.MapResult(mapped, map.exact);
        r.sourceName = target.sourceName != null && !target.sourceName.isEmpty()
                ? target.sourceName : target.sourceUrl;
        return r;
    }

    static Book copyOf(Book b) {
        Book c = new Book();
        copyInto(b, c);
        return c;
    }

    static void copyInto(Book src, Book dst) {
        dst.id = src.id;
        dst.name = src.name;
        dst.author = src.author;
        dst.intro = src.intro;
        dst.coverUrl = src.coverUrl;
        dst.localPath = src.localPath;
        dst.charset = src.charset;
        dst.sourceUrl = src.sourceUrl;
        dst.bookUrl = src.bookUrl;
        dst.tocUrl = src.tocUrl;
        dst.lastChapterTitle = src.lastChapterTitle;
        dst.totalChapters = src.totalChapters;
        dst.lastChapterIndex = src.lastChapterIndex;
        dst.lastReadOffset = src.lastReadOffset;
        dst.lastReadAnchor = src.lastReadAnchor;
        dst.localKind = src.localKind;
        dst.type = src.type;
        dst.lastReadTime = src.lastReadTime;
        dst.addTime = src.addTime;
    }
}
