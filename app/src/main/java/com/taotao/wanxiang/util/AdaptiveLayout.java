package com.taotao.wanxiang.util;

public final class AdaptiveLayout {

    public static final int COVER_CELL_DP = 96;
    public static final int EPISODE_CELL_DP = 72;
    public static final int READER_MAX_CONTENT_DP = 640;
    public static final int SHEET_MAX_WIDTH_DP = 560;
    public static final int MINE_MAX_WIDTH_DP = 640;
    public static final int COMPACT_MAX_DP = 599;
    public static final int MEDIUM_MAX_DP = 839;
    public static final int TWO_PANE_MIN_DP = 840;
    public static final int DETAIL_PANE_MIN_DP = 320;
    public static final int DETAIL_PANE_MAX_DP = 420;
    public static final int MASTER_PANE_MIN_DP = 420;
    public static final int CHROME_MAX_WIDTH_DP = 640;

    private AdaptiveLayout() {
    }

    public static int autoFitColumns(int availablePx, int columnWidthPx,
                                     int spacingPx) {
        if (availablePx <= 0 || columnWidthPx <= 0) return 1;
        int spacing = Math.max(0, spacingPx);
        return Math.max(1, (availablePx + spacing) / (columnWidthPx + spacing));
    }

    public static int readerContentWidthPx(int viewWidthPx, int marginPx,
                                           int maxContentPx) {
        int available = Math.max(0, viewWidthPx - Math.max(0, marginPx) * 2);
        if (maxContentPx <= 0) return available;
        return Math.min(available, maxContentPx);
    }

    public static int readerContentLeftPx(int viewWidthPx, int contentWidthPx) {
        return Math.max(0, (viewWidthPx - contentWidthPx) / 2);
    }

    public static int sheetWidthPx(int screenWidthPx, int maxSheetPx) {
        if (screenWidthPx <= 0) return maxSheetPx;
        if (maxSheetPx <= 0) return screenWidthPx;
        return Math.min(screenWidthPx, maxSheetPx);
    }

    public static int widthDpFromPx(int widthPx, float density) {
        if (widthPx <= 0 || density <= 0f) return 0;
        return Math.round(widthPx / density);
    }

    public static int windowClass(int widthDp) {
        if (widthDp <= COMPACT_MAX_DP) return 0;
        if (widthDp <= MEDIUM_MAX_DP) return 1;
        return 2;
    }

    public static boolean isTwoPane(int widthDp) {
        return widthDp >= TWO_PANE_MIN_DP;
    }

    public static int detailPaneWidthDp(int windowWidthDp) {
        if (!isTwoPane(windowWidthDp)) return 0;
        int wanted = Math.round(windowWidthDp * 0.38f);
        int clamped = Math.max(DETAIL_PANE_MIN_DP,
                Math.min(DETAIL_PANE_MAX_DP, wanted));
        return Math.min(clamped, windowWidthDp - MASTER_PANE_MIN_DP);
    }

    public static int masterPaneWidthDp(int windowWidthDp) {
        if (windowWidthDp <= 0) return 0;
        return windowWidthDp - detailPaneWidthDp(windowWidthDp);
    }

    public static int chromeSideMarginPx(int windowWidthPx, int maxChromePx,
                                         int minMarginPx) {
        int min = Math.max(0, minMarginPx);
        if (windowWidthPx <= 0 || maxChromePx <= 0) return min;
        int centered = (windowWidthPx - maxChromePx) / 2;
        return Math.max(min, centered);
    }

    public static int restoredIndex(long savedId, long[] ids) {
        if (savedId <= 0 || ids == null) return -1;
        for (int i = 0; i < ids.length; i++) {
            if (ids[i] == savedId) return i;
        }
        return -1;
    }
}
