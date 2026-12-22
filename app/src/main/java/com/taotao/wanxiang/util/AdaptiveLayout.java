package com.taotao.wanxiang.util;

public final class AdaptiveLayout {

    public static final int COVER_CELL_DP = 96;
    public static final int EPISODE_CELL_DP = 72;
    public static final int READER_MAX_CONTENT_DP = 640;
    public static final int SHEET_MAX_WIDTH_DP = 560;
    public static final int MINE_MAX_WIDTH_DP = 640;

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
}
