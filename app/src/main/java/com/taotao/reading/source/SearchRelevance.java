package com.taotao.reading.source;

import java.util.ArrayList;
import java.util.List;

/**
 * 发现页搜索结果的相关性分级与「书本 / 漫画」分组（纯类，JVM 可测）。
 *
 * v2.2.3：此前搜索结果只由 {@link SearchRanker} 按相关性+登录层级全局
 * 排序、再由页面把漫画稳定挪到文字之后（v2.1.0）——搜「火影忍者」时
 * 268 条文字同人小说在前，漫画被埋到列表末尾翻不到。本类把两件事分开：
 *  1) 分组：按 {@link SearchBook#sourceType}（2=漫画）拆成书本组与
 *     漫画组，书本组在前、漫画组紧随，页面据此渲染分组标题与分段筛选，
 *     漫画组的位置由标题/筛选项直接可见，不再靠翻页找；
 *  2) 组内相关性：五级——书名与关键词完全一致 &gt; 书名以关键词开头
 *     &gt; 书名包含关键词 &gt; 作者包含关键词 &gt; 其他。同级保持输入
 *     顺序（稳定排序），即保留 SearchRanker 已排好的登录层级/源优先
 *     级次序，本类只在其上补「以关键词开头」这一级并按组重排。
 *
 * 关键词与书名/作者的归一化复用 {@link SourceChanger#normalize}（去
 * 空白与书名号/括号家族、转小写），与 SearchRanker 同口径。
 */
public final class SearchRelevance {

    /** 书名与关键词完全一致。 */
    public static final int RANK_NAME_EXACT = 0;
    /** 书名以关键词开头（不含完全一致）。 */
    public static final int RANK_NAME_STARTS_WITH = 1;
    /** 书名包含关键词（不在开头）。 */
    public static final int RANK_NAME_CONTAINS = 2;
    /** 作者包含关键词（书名不含）。 */
    public static final int RANK_AUTHOR_CONTAINS = 3;
    /** 书名与作者都不含关键词。 */
    public static final int RANK_OTHER = 4;

    private SearchRelevance() {
    }

    /** 是否漫画结果（sourceType == 2，与 BookSource.TYPE_COMIC 对齐）。 */
    public static boolean isComic(SearchBook book) {
        return book != null && book.sourceType == 2;
    }

    /** 单本相对关键词的相关性等级（越小越相关）。 */
    public static int rankOf(SearchBook book, String keyword) {
        String k = SourceChanger.normalize(keyword);
        if (book == null || k.isEmpty()) return RANK_OTHER;
        String name = SourceChanger.normalize(book.name);
        if (name.equals(k)) return RANK_NAME_EXACT;
        if (name.startsWith(k)) return RANK_NAME_STARTS_WITH;
        if (name.contains(k)) return RANK_NAME_CONTAINS;
        String author = SourceChanger.normalize(book.author);
        if (!author.isEmpty() && author.contains(k)) return RANK_AUTHOR_CONTAINS;
        return RANK_OTHER;
    }

    /**
     * 组内按相关性稳定排序（原地）。同级保持原有相对顺序；关键词为空
     * 时不排序（无相关性可言，保留输入次序）。
     */
    public static void sortGroup(List<SearchBook> group, String keyword) {
        if (group == null || group.size() < 2) return;
        if (SourceChanger.normalize(keyword).isEmpty()) return;
        // List.sort 是稳定排序（TimSort）：同级元素保持 SearchRanker 排好的次序
        group.sort((a, b) -> Integer.compare(rankOf(a, keyword), rankOf(b, keyword)));
    }

    /** 一组同类结果（书本或漫画），items 已按相关性稳定排序。 */
    public static final class Group {
        public final boolean comic;
        public final List<SearchBook> items;

        Group(boolean comic, List<SearchBook> items) {
            this.comic = comic;
            this.items = items;
        }
    }

    /**
     * 拆组并各自排序：返回 0–2 组，书本组在前、漫画组在后，空组不
     * 返回（页面据此决定是否渲染该组标题/筛选项）。入参顺序即各组内
     * 的稳定次序基准（应为 SearchRanker 排序后的结果）。
     */
    public static List<Group> groupByType(List<SearchBook> results, String keyword) {
        List<SearchBook> texts = new ArrayList<>();
        List<SearchBook> comics = new ArrayList<>();
        if (results != null) {
            for (SearchBook b : results) {
                if (b == null) continue;
                (isComic(b) ? comics : texts).add(b);
            }
        }
        sortGroup(texts, keyword);
        sortGroup(comics, keyword);
        List<Group> out = new ArrayList<>(2);
        if (!texts.isEmpty()) out.add(new Group(false, texts));
        if (!comics.isEmpty()) out.add(new Group(true, comics));
        return out;
    }
}
