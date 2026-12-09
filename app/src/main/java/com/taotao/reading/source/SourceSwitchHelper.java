package com.taotao.reading.source;

import android.content.Context;

import com.taotao.reading.data.Book;
import com.taotao.reading.data.BookDao;
import com.taotao.reading.data.Chapter;
import com.taotao.reading.data.SourceDao;
import com.taotao.reading.util.App;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 换源共享逻辑（ReaderActivity 与 BookDetailActivity 复用）：
 * 候选并发搜索（{@link #searchCandidates}）与切换落库（{@link #switchBook}）。
 * 两个方法都是同步阻塞的，必须在后台线程调用。
 *
 * <p>switchBook 的原子性：先把新源详情/目录全部抓取成功、章节映射算好，
 * 最后才更新 Book 行 + 章节表 + 进度；抓取阶段抛异常时原书源数据完全不动。</p>
 */
public final class SourceSwitchHelper {

    private SourceSwitchHelper() {
    }

    /** 切换结果：更新后的 Book（已落库）、新章节列表、章节映射结果、新源名称。 */
    public static class Result {
        public Book book;
        public List<Chapter> chapters;
        public SourceChanger.MapResult map;
        public String sourceName;
    }

    /** 换源候选搜索总等待上限（秒）：到点以已汇聚候选收尾，不再无限等。 */
    private static final long CANDIDATE_WAIT_SECONDS = 30L;

    /**
     * 落库结果断言：组合事务返回 false（已回滚）时抛异常，让调用方走
     * 失败提示路径。独立成方法以便 JVM 自测钉住「失败必须上抛」的契约。
     */
    static void ensurePersisted(boolean ok) throws Exception {
        if (!ok) {
            throw new Exception("换源落库失败，书籍数据未变更");
        }
    }

    /**
     * 并发搜索全部 enabled 书源（排除 excludeSourceUrl）找同名书，
     * 单源失败忽略，结果经 SourceChanger.rank 过滤排序（score&gt;=50）。
     *
     * <p>1.0.1 修复：内层扇出改投搜索专用池 {@link App#searchIo()}（原先投全局
     * 交互池，与发现页搜索洪水共用一条 FIFO 队列时，外层任务和这批内层任务
     * 会互相排队饿死，弹窗「正在搜索其他书源…」永不结束）；CountDownLatch
     * 总等待 60 秒降为 30 秒，且排队任务过了截止期直接免跑，
     * 让搜索池在收尾后快速排空。本方法本身仍须在后台线程（交互池）调用。</p>
     */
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
                    + CANDIDATE_WAIT_SECONDS * 1000L + 5000L;
            for (final SourceDao.SourceRow row : targets) {
                App.searchIo().execute(new Runnable() {
                    @Override public void run() {
                        try {
                            // 过期免跑：latch 已超时收尾的排队任务不再真跑
                            if (System.currentTimeMillis() > deadlineMs) {
                                return;
                            }
                            BookSource src = BookSource.parse(row.rawJson);
                            List<SearchBook> found = SourceEngine.search(src, name);
                            if (found != null) {
                                all.addAll(found);
                            }
                        } catch (Exception ignored) {
                            // 单源失败忽略
                        } finally {
                            latch.countDown();
                        }
                    }
                });
            }
            try {
                latch.await(CANDIDATE_WAIT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        // 快照拷贝：30 秒超时后未完成任务仍会往 all 里 addAll，
        // synchronizedList 的迭代必须持锁手动同步——直接把 all 交给 rank 迭代
        // 会抛 ConcurrentModificationException 或读到撕裂结果。
        // 先在锁内拷贝一份稳定快照再排序；迟到的结果自然丢弃。
        final List<SearchBook> snapshot;
        synchronized (all) {
            snapshot = new ArrayList<SearchBook>(all);
        }
        return SourceChanger.rank(snapshot, name, author, excludeSourceUrl);
    }

    /**
     * 把 book 切换到 target 候选所在书源：抓新源详情校正 bookUrl/tocUrl → 抓新目录 →
     * SourceChanger.mapChapter 映射当前章 → 一次性落库（update Book 行、saveChapters、
     * updateProgress 到映射章 offset=0）。抓取任一步失败抛异常且不落库。
     *
     * @param oldChapters 切换前的章节列表（可为 null/空，此时按从第一章开始处理）
     * @param oldIndex    切换前正在读的章节下标
     */
    public static Result switchBook(Context ctx, Book book, List<Chapter> oldChapters,
                                    int oldIndex, SearchBook target) throws Exception {
        if (book == null || target == null) {
            throw new Exception("换源参数无效");
        }
        SourceDao.SourceRow row = new SourceDao(ctx).getByUrl(target.sourceUrl);
        if (row == null || row.rawJson == null) {
            throw new Exception("目标书源不存在");
        }
        BookSource src = BookSource.parse(row.rawJson);
        // 1) 详情校正 bookUrl / tocUrl
        BookDetail detail = SourceEngine.fetchDetail(src, target);
        String newBookUrl = detail.bookUrl != null && !detail.bookUrl.isEmpty()
                ? detail.bookUrl : target.bookUrl;
        String newTocUrl = detail.tocUrl != null && !detail.tocUrl.isEmpty()
                ? detail.tocUrl : newBookUrl;
        // 2) 新目录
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
        // 3) 章节映射
        List<String> oldTitles = new ArrayList<String>();
        if (oldChapters != null) {
            for (Chapter c : oldChapters) {
                oldTitles.add(c == null ? "" : c.title);
            }
        }
        SourceChanger.MapResult map = SourceChanger.mapChapter(oldTitles, oldIndex, newTitles);
        int mapped = map.index < 0 ? 0 : map.index;
        // 4) 全部抓取成功后才落库（原子性）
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
        // v1.5.1：三步落库合并为 BookDao 的单事务组合方法，失败整笔回滚，
        // 并在此抛异常——两个调用方（ReaderActivity / BookDetailActivity）
        // 都有现成的 catch →「换源失败」提示路径，界面不会再按成功继续。
        BookDao dao = new BookDao(ctx);
        ensurePersisted(dao.applySourceSwitch(book, newChapters, mapped, 0));

        Result r = new Result();
        r.book = book;
        r.chapters = newChapters;
        r.map = new SourceChanger.MapResult(mapped, map.exact);
        r.sourceName = target.sourceName != null && !target.sourceName.isEmpty()
                ? target.sourceName : target.sourceUrl;
        return r;
    }
}
