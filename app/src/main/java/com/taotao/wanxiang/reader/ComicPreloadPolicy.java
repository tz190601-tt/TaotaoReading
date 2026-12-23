package com.taotao.wanxiang.reader;

import java.util.List;

public final class ComicPreloadPolicy {

    public static final int NEAR_END_PAGES = 3;
    public static final int MAX_PRELOAD_IMAGES = 1;

    private ComicPreloadPolicy() {
    }

    public static boolean shouldPreloadNext(int currentPage, int pageCount,
                                            int chapterIndex, int chapterCount,
                                            int alreadyPreloadedChapter) {
        if (pageCount <= 0 || chapterCount <= 0) return false;
        if (chapterIndex < 0 || chapterIndex + 1 >= chapterCount) return false;
        if (alreadyPreloadedChapter == chapterIndex + 1) return false;
        int page = Math.max(0, Math.min(currentPage, pageCount - 1));
        return page >= pageCount - NEAR_END_PAGES;
    }

    public static String firstImageOnly(List<String> urls) {
        if (urls == null) return null;
        for (String u : urls) {
            if (u != null && !u.trim().isEmpty()) return u;
        }
        return null;
    }
}
