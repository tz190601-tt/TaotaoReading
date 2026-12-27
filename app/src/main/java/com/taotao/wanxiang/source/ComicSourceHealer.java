package com.taotao.wanxiang.source;

import android.content.Context;

import com.taotao.wanxiang.data.Book;
import com.taotao.wanxiang.data.BookDao;
import com.taotao.wanxiang.data.Chapter;
import com.taotao.wanxiang.data.ContentCache;
import com.taotao.wanxiang.data.SourceDao;
import com.taotao.wanxiang.data.SourceStatsStore;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class ComicSourceHealer {

    private ComicSourceHealer() {
    }

    public static class Result {
        public Book book;
        public List<Chapter> chapters;
        public int chapterIndex;
        public String sourceName;
        public List<String> imageUrls;
    }

    public static Result heal(Context ctx, Book book, List<Chapter> oldChapters,
                              int oldIndex) throws Exception {
        return heal(ctx, book, oldChapters, oldIndex, () -> true);
    }

    public static Result heal(Context ctx, Book book, List<Chapter> oldChapters,
                              int oldIndex, java.util.function.BooleanSupplier active) throws Exception {
        if (!active.getAsBoolean()) return null;
        if (ctx == null || book == null) {
            throw new Exception("自动换源参数无效");
        }

        List<SourceChanger.Scored> ranked = SourceSwitchHelper.searchCandidates(
                ctx, book.name, book.author, book.sourceUrl);
        List<SourceChanger.Scored> cands = new ArrayList<SourceChanger.Scored>();
        for (SourceChanger.Scored s : ranked) {
            if (s != null && s.book != null && s.book.sourceType == 2) {
                cands.add(s);
            }
        }
        if (cands.isEmpty()) {
            throw new Exception("没有其他漫画源有同名书，无法自动换源");
        }

        List<String> urls = new ArrayList<String>();
        for (SourceChanger.Scored s : cands) {
            urls.add(s.book.sourceUrl);
        }
        Map<String, SourceStats.Record> stats = SourceStatsStore.loadAll(ctx, urls);
        SourceStats.orderByHealth(cands, stats);

        List<String> oldTitles = new ArrayList<String>();
        if (oldChapters != null) {
            for (Chapter c : oldChapters) {
                oldTitles.add(c == null ? "" : c.title);
            }
        }

        StringBuilder tried = new StringBuilder();
        int attempts = Math.min(ComicHealPolicy.MAX_CANDIDATES, cands.size());
        for (int i = 0; i < attempts; i++) {
            if (!active.getAsBoolean()) return null;
            SearchBook target = cands.get(i).book;
            String label = target.sourceName != null && !target.sourceName.isEmpty()
                    ? target.sourceName : target.sourceUrl;
            try {
                Result r = tryCandidate(ctx, book, oldTitles, oldIndex, target, active);
                if (r != null) {
                    return r;
                }
            } catch (Exception e) {
                if (tried.length() > 0) {
                    tried.append("；");
                }
                tried.append(label).append("：")
                        .append(com.taotao.wanxiang.util.FriendlyError.of(e));
            }
        }
        throw new Exception("自动换源未成功（已试 " + attempts + " 家）："
                + (tried.length() == 0 ? "候选源正文均不可用" : tried.toString()));
    }

    private static Result tryCandidate(Context ctx, Book book, List<String> oldTitles,
                                       int oldIndex, SearchBook target,
                                       java.util.function.BooleanSupplier active) throws Exception {
        SourceDao.SourceRow row = new SourceDao(ctx).getByUrl(target.sourceUrl);
        if (row == null || row.rawJson == null) {
            throw new Exception("目标书源不存在");
        }
        BookSource src = BookSource.parse(row.rawJson);
        if (!src.isComic()) {
            throw new Exception("目标不是漫画源");
        }

        BookDetail detail = SourceEngine.fetchDetail(src, target);
        if (!active.getAsBoolean()) return null;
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
        SourceChanger.MapResult map = SourceChanger.mapChapter(oldTitles, oldIndex, newTitles);
        int mapped = map.index < 0 ? 0 : map.index;
        Chapter mappedChapter = newChapters.get(mapped);

        if (!active.getAsBoolean()) return null;
        List<String> images = SourceEngine.fetchComicImages(src, newBookUrl, mappedChapter.url);
        if (images == null || images.isEmpty()) {
            throw new Exception("新书源本章没有图片");
        }

        Book updated = SourceSwitchHelper.copyOf(book);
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
        BookDao dao = new BookDao(ctx);
        if (!active.getAsBoolean()) return null;
        SourceSwitchHelper.ensurePersisted(
                dao.applySourceSwitch(updated, newChapters, mapped, 0));

        if (mappedChapter.url != null) {
            new ContentCache(ctx).put(
                    ContentCache.key(
                            ContentCache.scope("comic", updated.id, updated.sourceUrl),
                            mappedChapter.url),
                    ComicPages.joinImages(images));
        }
        Result r = new Result();
        r.book = updated;
        r.chapters = newChapters;
        r.chapterIndex = mapped;
        r.sourceName = target.sourceName != null && !target.sourceName.isEmpty()
                ? target.sourceName : target.sourceUrl;
        r.imageUrls = images;
        return r;
    }
}
