package com.taotao.reading.source;

import java.util.List;

/**
 * 搜索结果相关性排序（v1.0.7）：多源聚合结果原本按「哪个源先返回」排列，
 * 搜《活着》时 185 条里正版被不相干的书压到第 5 位。收尾时按相关性稳定
 * 重排：书名与关键词规范化后完全相等最前，其次书名包含关键词，其次
 * 作者匹配，其余保持原有相对顺序（{@link List#sort} 为稳定排序）。
 * 规范化复用 {@link SourceChanger#normalize}（去空白/书名号、转小写）。
 */
public final class SearchRanker {

    public static final int RANK_NAME_EXACT = 0;
    public static final int RANK_NAME_CONTAINS = 1;
    public static final int RANK_AUTHOR_MATCH = 2;
    public static final int RANK_OTHER = 3;

    private SearchRanker() {}

    /** 单条结果的相关性等级（越小越靠前）。keyword 为空时一律 RANK_OTHER。 */
    public static int rankOf(SearchBook book, String keyword) {
        String k = SourceChanger.normalize(keyword);
        if (book == null || k.isEmpty()) {
            return RANK_OTHER;
        }
        String name = SourceChanger.normalize(book.name);
        if (name.equals(k)) {
            return RANK_NAME_EXACT;
        }
        if (name.contains(k)) {
            return RANK_NAME_CONTAINS;
        }
        String author = SourceChanger.normalize(book.author);
        if (!author.isEmpty() && (author.equals(k) || author.contains(k) || k.contains(author))) {
            return RANK_AUTHOR_MATCH;
        }
        return RANK_OTHER;
    }

    /** 按相关性稳定重排（同级保持原顺序）。 */
    public static void sortByRelevance(List<SearchBook> list, String keyword) {
        if (list == null || list.size() < 2) {
            return;
        }
        if (SourceChanger.normalize(keyword).isEmpty()) {
            return;
        }
        list.sort((a, b) -> Integer.compare(rankOf(a, keyword), rankOf(b, keyword)));
    }
}
