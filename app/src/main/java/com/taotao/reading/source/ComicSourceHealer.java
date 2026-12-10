package com.taotao.reading.source;

import android.content.Context;

import com.taotao.reading.data.Book;
import com.taotao.reading.data.BookDao;
import com.taotao.reading.data.Chapter;
import com.taotao.reading.data.ContentCache;
import com.taotao.reading.data.SourceDao;
import com.taotao.reading.data.SourceStatsStore;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 漫画正文自动换源（v2.3.16，漫画根治 D 包第 1 件）。
 *
 * <p>触发点在 ComicReaderActivity：本章正文抓取抛错（v2.3.15 的
 * EMPTY/INVALID/网络任一型），或图片大面积加载失败。本类负责
 * 「换到哪家、换过去能不能读」的全链路，同步阻塞，必须在后台
 * 线程调用：</p>
 *
 * <ol>
 *   <li>候选：复用 {@link SourceSwitchHelper#searchCandidates} 并发
 *       搜索全部启用源找同名书（与手动换源同一候选池与打分），
 *       只保留漫画源（sourceType=2）候选；</li>
 *   <li>排序：{@link SourceStats#orderByHealth} 按真机健康统计重排
 *       （不健康沉底、正文成功率高者优先），最多试
 *       {@link ComicHealPolicy#MAX_CANDIDATES} 家；</li>
 *   <li>逐家验证：详情 → 目录 → {@link SourceChanger#mapChapter}
 *       章节对齐 → {@code fetchComicImages} 实际抓到本章图片才算数
 *       （只验目录不验正文会把「目录通正文死」的源换进来，等于
 *       白换）；</li>
 *   <li>落库：全部验证通过后才 {@link BookDao#applySourceSwitch}
 *       原子切换（与手动换源同一落库口径，失败整笔回滚并抛错），
 *       已验证的图片清单顺手写入正文缓存，阅读器可直接呈现。</li>
 * </ol>
 *
 * <p>全败抛汇总异常；调用方（阅读器）捕获后回落展示原始错误——
 * 自愈是增益通道，绝不把错误吞成空白页。只服务漫画书，文字书
 * 正文有自己的多源机制（OnlineChapterFallback 等），不在此动。</p>
 */
public final class ComicSourceHealer {

    private ComicSourceHealer() {
    }

    /** 换源成功结果：已落库的 Book、新章节列表、对齐后的章序、目标源名与本章图片清单。 */
    public static class Result {
        public Book book;
        public List<Chapter> chapters;
        public int chapterIndex;
        public String sourceName;
        public List<String> imageUrls;
    }

    /**
     * 为 book 的第 oldIndex 章自动换源。成功返回 Result（已落库）；
     * 无候选或候选全败抛 Exception（消息汇总各家失败原因）。
     *
     * @param oldChapters 当前（旧源）章节列表，用于章节标题对齐
     * @param oldIndex    正在读的章序（旧目录下标）
     */
    public static Result heal(Context ctx, Book book, List<Chapter> oldChapters,
                              int oldIndex) throws Exception {
        if (ctx == null || book == null) {
            throw new Exception("自动换源参数无效");
        }
        // 1) 候选：与手动换源同一候选池，只留漫画源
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
        // 2) 健康排序（真机统计；无统计的源按中性参与）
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

        // 3) 逐家验证（最多 MAX_CANDIDATES 家），全过才落库
        StringBuilder tried = new StringBuilder();
        int attempts = Math.min(ComicHealPolicy.MAX_CANDIDATES, cands.size());
        for (int i = 0; i < attempts; i++) {
            SearchBook target = cands.get(i).book;
            String label = target.sourceName != null && !target.sourceName.isEmpty()
                    ? target.sourceName : target.sourceUrl;
            try {
                Result r = tryCandidate(ctx, book, oldTitles, oldIndex, target);
                if (r != null) {
                    return r;
                }
            } catch (Exception e) {
                if (tried.length() > 0) {
                    tried.append("；");
                }
                tried.append(label).append("：")
                        .append(com.taotao.reading.util.FriendlyError.of(e));
            }
        }
        throw new Exception("自动换源未成功（已试 " + attempts + " 家）："
                + (tried.length() == 0 ? "候选源正文均不可用" : tried.toString()));
    }

    /**
     * 验证并切换到单个候选：详情→目录→对齐→抓本章图片，全过才
     * 原子落库。任一步失败抛该步异常，book 与库内数据不动。
     */
    private static Result tryCandidate(Context ctx, Book book, List<String> oldTitles,
                                       int oldIndex, SearchBook target) throws Exception {
        SourceDao.SourceRow row = new SourceDao(ctx).getByUrl(target.sourceUrl);
        if (row == null || row.rawJson == null) {
            throw new Exception("目标书源不存在");
        }
        BookSource src = BookSource.parse(row.rawJson);
        if (!src.isComic()) {
            throw new Exception("目标不是漫画源");
        }
        // 详情校正 bookUrl / tocUrl（与 SourceSwitchHelper.switchBook 同口径）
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
        SourceChanger.MapResult map = SourceChanger.mapChapter(oldTitles, oldIndex, newTitles);
        int mapped = map.index < 0 ? 0 : map.index;
        Chapter mappedChapter = newChapters.get(mapped);
        // 关键一步：先验正文真能抓到图，再动库——目录通正文死的源不许换进来
        List<String> images = SourceEngine.fetchComicImages(src, newBookUrl, mappedChapter.url);
        if (images == null || images.isEmpty()) {
            throw new Exception("新书源本章没有图片");
        }
        // 全部验证通过：原子落库（与手动换源同一组合事务，失败回滚并抛错）
        book.sourceUrl = target.sourceUrl;
        book.bookUrl = newBookUrl;
        book.tocUrl = newTocUrl;
        if (detail.lastChapter != null && !detail.lastChapter.isEmpty()) {
            book.lastChapterTitle = detail.lastChapter;
        } else {
            book.lastChapterTitle = newTitles.get(newTitles.size() - 1);
        }
        book.totalChapters = newChapters.size();
        book.lastChapterIndex = mapped;
        book.lastReadOffset = 0;
        BookDao dao = new BookDao(ctx);
        SourceSwitchHelper.ensurePersisted(dao.applySourceSwitch(book, newChapters, mapped, 0));
        // 已验证的图片清单写入正文缓存：阅读器重开本章直接命中，不再重抓
        if (mappedChapter.url != null) {
            new ContentCache(ctx).put(mappedChapter.url, ComicPages.joinImages(images));
        }
        Result r = new Result();
        r.book = book;
        r.chapters = newChapters;
        r.chapterIndex = mapped;
        r.sourceName = target.sourceName != null && !target.sourceName.isEmpty()
                ? target.sourceName : target.sourceUrl;
        r.imageUrls = images;
        return r;
    }
}
