package com.taotao.wanxiang.reader;

public final class CurlGesture {

    private CurlGesture() {}

    public static boolean isHorizontalDrag(float dx, float dy, float slopPx) {
        return Math.abs(dx) > slopPx && Math.abs(dx) > Math.abs(dy);
    }

    public static boolean isTap(float dx, float dy, float slopPx) {
        return Math.abs(dx) <= slopPx && Math.abs(dy) <= slopPx;
    }

    public static int dirForDx(float dx) {
        return dx < 0 ? -1 : 1;
    }

    public static final float COMMIT_RATIO = 0.25f;

    public static final float FLING_COMMIT_PX_PER_SEC = 800f;

    public static float commitRewriteX(float dx, float vx, float width,
                                       float flingThresholdPxPerSec,
                                       float minFlingDistPx) {
        if (!(width > 0)) return Float.NaN;
        if (Math.abs(dx) >= width * COMMIT_RATIO) {
            return dx < 0 ? width * 0.40f : width * 0.60f;
        }
        if (dx != 0f
                && Math.abs(vx) >= flingThresholdPxPerSec
                && Math.abs(dx) >= minFlingDistPx
                && Math.signum(vx) == Math.signum(dx)) {
            return dx < 0 ? width * 0.40f : width * 0.60f;
        }
        return Float.NaN;
    }

    public static boolean isFlingTurn(float dx, float dy, float vx, float minFlingDistPx) {
        return Math.abs(vx) >= FLING_COMMIT_PX_PER_SEC
                && Math.abs(dx) >= minFlingDistPx
                && Math.abs(dx) > Math.abs(dy);
    }

    public static final float CORNER_BAND_RATIO = 0.16f;

    public static final float MIN_OBLIQUE_X = 0.45f;

    public static boolean isCornerAnchorBand(float downY, float h) {
        if (!(h > 0)) return false;
        float band = h * CORNER_BAND_RATIO;
        return downY <= band || downY >= h - band;
    }

    public static void effectiveTouch(boolean cornerAnchored, float cx, float cy,
                                      float fx, float fy, float w, float h, float[] out) {
        out[0] = fx;
        out[1] = fy;
        if (!cornerAnchored) return;
        float vx = fx - cx, vy = fy - cy;
        float len = (float) Math.hypot(vx, vy);
        if (!(len > 1f)) return;
        if (Math.abs(vx) / len >= MIN_OBLIQUE_X) return;
        float sx = vx < 0 ? -1f : vx > 0 ? 1f : (cx > w / 2f ? -1f : 1f);
        float sy = vy < 0 ? -1f : vy > 0 ? 1f : (cy > h / 2f ? -1f : 1f);
        float ny = (float) Math.sqrt(1f - MIN_OBLIQUE_X * MIN_OBLIQUE_X);
        out[0] = cx + sx * MIN_OBLIQUE_X * len;
        out[1] = cy + sy * ny * len;
    }

    public static float[] cornerFor(int dir, float downY, float w, float h) {
        float cx = dir < 0 ? w : 0f;
        float middle = h / 2f;
        float away = Math.abs(downY - middle);
        float twist = Math.min(h * 0.018f, away * 0.04f);
        float cy = downY + (downY < middle ? -twist : downY > middle ? twist : 0f);
        if (cy < 0f) cy = 0f;
        if (cy > h) cy = h;
        return new float[]{cx, cy};
    }
}
