package com.taotao.wanxiang.reader;

public final class ComicPageMode {

    public static final int SCROLL = 0;
    public static final int PAGE = 1;
    public static final int DUAL = 2;
    public static final int DUAL_MIN_WIDTH_DP = 600;

    private ComicPageMode() {
    }

    public static int sanitize(int mode, boolean dualAllowed) {
        if (mode == DUAL) {
            return dualAllowed ? DUAL : PAGE;
        }
        return mode == PAGE ? PAGE : SCROLL;
    }

    public static int next(int mode, boolean dualAllowed) {
        if (mode == SCROLL) {
            return PAGE;
        }
        if (mode == PAGE) {
            return dualAllowed ? DUAL : SCROLL;
        }
        return SCROLL;
    }

    public static String label(int mode) {
        if (mode == PAGE) {
            return "分页";
        }
        if (mode == DUAL) {
            return "双页";
        }
        return "竖读";
    }

    public static int step(int mode) {
        return mode == DUAL ? 2 : 1;
    }

    public static int pairStart(int page) {
        return Math.max(0, page) & ~1;
    }

    public static int clampTurn(int page, int delta, int total) {
        if (total <= 0) {
            return 0;
        }
        int target = page + delta;
        if (target < 0) {
            return 0;
        }
        return Math.min(target, total - 1);
    }

    public static String indicator(int mode, int page, int total) {
        if (total <= 0) {
            return "";
        }
        int cur = Math.max(0, Math.min(page, total - 1));
        if (mode == DUAL && cur + 1 < total) {
            return (cur + 1) + "-" + (cur + 2) + " / " + total;
        }
        return (cur + 1) + " / " + total;
    }
}
