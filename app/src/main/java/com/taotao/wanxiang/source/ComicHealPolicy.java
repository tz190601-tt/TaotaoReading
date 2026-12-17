package com.taotao.wanxiang.source;

public final class ComicHealPolicy {

    public static final int MAX_CANDIDATES = 3;

    public static final int PAGED_FAIL_TRIGGER = 3;

    private ComicHealPolicy() {
    }

    public static boolean shouldHealChapter(int total, int failed) {
        if (total <= 0 || failed <= 0) {
            return false;
        }
        if (failed >= total) {
            return true;
        }
        return failed * 2 >= total;
    }

    public static boolean shouldHealPaged(int distinctFailedPages) {
        return distinctFailedPages >= PAGED_FAIL_TRIGGER;
    }
}
