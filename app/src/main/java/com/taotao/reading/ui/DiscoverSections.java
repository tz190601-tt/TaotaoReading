package com.taotao.reading.ui;

import com.taotao.reading.source.ExploreCategories;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 发现页浏览态的展示划分纯逻辑（v2.3.18）：分类折叠（默认只展示
 * 高频前 N 个、其余「展开全部」）与榜单区的成对排序。
 *
 * <p>只决定「展示哪些、以什么顺序展示」，不碰分类映射与聚合抓取；
 * 零 Android 依赖，可 JVM 自测。渲染在 {@link DiscoverPage}。</p>
 */
public final class DiscoverSections {

    private DiscoverSections() {
    }

    /** 小说分类默认展示数（4 列网格 × 3 行）。 */
    public static final int NOVEL_LIMIT = 12;
    /** 漫画分类默认展示数（4 列网格 × 4 行，漫画是主逛区多给一行）。 */
    public static final int COMIC_LIMIT = 16;
    /** 榜单与更新默认展示数（小说/漫画两组各前 3：热门/最新/完结）。 */
    public static final int SORT_LIMIT = 6;
    /** 榜单每组（小说/漫画）默认展示数。 */
    public static final int SORT_GROUP_LIMIT = 3;

    /** 榜单入口的展示顺序（与 ExploreCategories 的归并口径一致）。 */
    private static final String[] SORT_ORDER = {"热门", "最新", "完结", "推荐", "连载", "全部"};

    /**
     * 折叠划分：未展开时只取前 {@code limit} 个，展开或总数不超过
     * limit 时全部展示。返回新列表，不改入参；null 按空表处理。
     */
    public static <T> List<T> visible(List<T> all, int limit, boolean expanded) {
        List<T> out = new ArrayList<>();
        if (all == null) return out;
        int n = expanded ? all.size() : Math.min(all.size(), Math.max(0, limit));
        for (int i = 0; i < n; i++) out.add(all.get(i));
        return out;
    }

    /** 当前折叠状态下被藏起来的个数（展开时为 0）。 */
    public static int hiddenCount(int total, int limit, boolean expanded) {
        if (expanded) return 0;
        return Math.max(0, total - Math.max(0, limit));
    }

    /** 是否需要「展开全部 / 收起」开关：总数超过默认展示数才需要。 */
    public static boolean needsToggle(int total, int limit) {
        return total > Math.max(0, limit);
    }

    /**
     * 榜单分组（v2.3.19）：小说与漫画整齐分开，各组内按排序语义排
     * （热门/最新/完结/推荐/连载/全部，未知排序名排最后）。
     * 返回新列表，不改入参；null 按空表处理。
     */
    public static List<ExploreCategories.Category> sortGroup(
            List<ExploreCategories.Category> sorts, boolean comic) {
        List<ExploreCategories.Category> out = new ArrayList<>();
        if (sorts != null) {
            for (ExploreCategories.Category c : sorts) {
                if (c.comic == comic) out.add(c);
            }
        }
        out.sort(Comparator.comparingInt(
                (ExploreCategories.Category c) -> sortRank(c.name)));
        return out;
    }

    private static int sortRank(String name) {
        for (int i = 0; i < SORT_ORDER.length; i++) {
            if (SORT_ORDER[i].equals(name)) return i;
        }
        return SORT_ORDER.length;
    }
}
