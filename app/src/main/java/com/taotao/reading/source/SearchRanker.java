package com.taotao.reading.source;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 搜索结果排序（纯逻辑，JVM 可测）。
 *
 * <p>v1.0.7 相关性分级：书名与关键词规范化后完全相等最前，其次书名
 * 包含关键词，其次作者匹配，其余垫底。规范化复用
 * {@link SourceChanger#normalize}（去空白/书名号、转小写）。</p>
 *
 * <p>v1.1.3 两项细化（tao 真机反馈：搜「活着」流式阶段满屏蹭词长标题、
 * 精确匹配等收尾才置顶；同名异作者孤本混进精确档）：</p>
 * <ul>
 *   <li>登录优先级（B 组）：同相关性等级内，免登录源（或已登录源）
 *       排在需登录源之前。等级仍是第一排序键——「精确+免登录」最前。</li>
 *   <li>精确档次级键：同名同作者的跨源出现频次降序（多源命中的版本
 *       更可信，压过同名异作者孤本）。频次在排序入口对全表预计算，
 *       比较器只查表，不反复扫描。</li>
 *   <li>包含档次级键：书名（规范化）长度升序，越短越相关，
 *       压住「得知战神还活着…」这类长标题蹭词结果。</li>
 * </ul>
 * 其余同键保持原相对顺序（{@link List#sort} 稳定排序）。
 */
public final class SearchRanker {

    public static final int RANK_NAME_EXACT = 0;
    public static final int RANK_NAME_CONTAINS = 1;
    public static final int RANK_AUTHOR_MATCH = 2;
    public static final int RANK_OTHER = 3;

    /** 登录层级：免登录 / 已登录 = 0，需登录且未登录 = 1。 */
    public static final int TIER_FREE = 0;
    public static final int TIER_LOGIN = 1;

    /** 按 SearchBook.sourceUrl 给出登录层级的查询（排序入口注入，便于自测）。 */
    public interface LoginTierLookup {
        int tierOf(String sourceUrl);
    }

    private static final LoginTierLookup ALL_FREE = url -> TIER_FREE;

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

    /** 按相关性稳定重排（同级保持原顺序，不考虑登录层级）。 */
    public static void sortByRelevance(List<SearchBook> list, String keyword) {
        sortForSearch(list, keyword, ALL_FREE);
    }

    /**
     * 搜索排序全量版（v1.1.3）：相关性等级 → 登录层级 → 精确档频次 /
     * 包含档名长。流式阶段每批并入后与收尾都走这里，全量稳定排序，
     * 几百条开销可忽略。
     */
    public static void sortForSearch(List<SearchBook> list, String keyword,
                                     LoginTierLookup tierLookup) {
        if (list == null || list.size() < 2) {
            return;
        }
        if (SourceChanger.normalize(keyword).isEmpty()) {
            return;
        }
        final LoginTierLookup lookup = tierLookup != null ? tierLookup : ALL_FREE;
        // 精确档频次预计算：同名同作者（均规范化）在全表出现的次数
        final Map<String, Integer> freq = new HashMap<>();
        for (SearchBook b : list) {
            if (b == null) continue;
            String key = freqKey(b);
            Integer c = freq.get(key);
            freq.put(key, c == null ? 1 : c + 1);
        }
        list.sort((a, b) -> {
            int ra = rankOf(a, keyword), rb = rankOf(b, keyword);
            if (ra != rb) return Integer.compare(ra, rb);
            int ta = lookup.tierOf(a == null ? null : a.sourceUrl);
            int tb = lookup.tierOf(b == null ? null : b.sourceUrl);
            if (ta != tb) return Integer.compare(ta, tb);
            if (ra == RANK_NAME_EXACT) {
                int fa = freq.getOrDefault(freqKey(a), 0);
                int fb = freq.getOrDefault(freqKey(b), 0);
                if (fa != fb) return Integer.compare(fb, fa); // 频次降序
            } else if (ra == RANK_NAME_CONTAINS) {
                int la = SourceChanger.normalize(a == null ? null : a.name).length();
                int lb = SourceChanger.normalize(b == null ? null : b.name).length();
                if (la != lb) return Integer.compare(la, lb); // 名长升序
            }
            return 0;
        });
    }

    private static String freqKey(SearchBook b) {
        if (b == null) return "";
        return SourceChanger.normalize(b.name) + "\n" + SourceChanger.normalize(b.author);
    }
}
