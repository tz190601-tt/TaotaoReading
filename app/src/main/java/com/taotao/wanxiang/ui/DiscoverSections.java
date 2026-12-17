package com.taotao.wanxiang.ui;

import com.taotao.wanxiang.source.ExploreCategories;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class DiscoverSections {

    private DiscoverSections() {
    }

    public static final int NOVEL_LIMIT = 12;

    public static final int COMIC_LIMIT = 16;

    public static final int SORT_LIMIT = 6;

    public static final int SORT_GROUP_LIMIT = 3;

    private static final String[] SORT_ORDER = {"热门", "最新", "完结", "推荐", "连载", "全部"};

    public static <T> List<T> visible(List<T> all, int limit, boolean expanded) {
        List<T> out = new ArrayList<>();
        if (all == null) return out;
        int n = expanded ? all.size() : Math.min(all.size(), Math.max(0, limit));
        for (int i = 0; i < n; i++) out.add(all.get(i));
        return out;
    }

    public static int hiddenCount(int total, int limit, boolean expanded) {
        if (expanded) return 0;
        return Math.max(0, total - Math.max(0, limit));
    }

    public static boolean needsToggle(int total, int limit) {
        return total > Math.max(0, limit);
    }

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
