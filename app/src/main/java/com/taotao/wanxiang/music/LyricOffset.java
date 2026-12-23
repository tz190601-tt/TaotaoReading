package com.taotao.wanxiang.music;

import java.util.Locale;

public final class LyricOffset {

    public static final int MAX_MS = 10000;
    public static final int STEP_MS = 500;
    public static final int SLIDER_MAX = MAX_MS / STEP_MS * 2;

    private LyricOffset() {
    }

    public static int clampMs(int ms) {
        int bounded = Math.max(-MAX_MS, Math.min(MAX_MS, ms));
        int stepped = Math.round(bounded / (float) STEP_MS) * STEP_MS;
        return Math.max(-MAX_MS, Math.min(MAX_MS, stepped));
    }

    public static int sliderToMs(int progress) {
        int p = Math.max(0, Math.min(SLIDER_MAX, progress));
        return (p - SLIDER_MAX / 2) * STEP_MS;
    }

    public static int msToSlider(int ms) {
        return clampMs(ms) / STEP_MS + SLIDER_MAX / 2;
    }

    public static String label(int ms) {
        int value = clampMs(ms);
        if (value == 0) {
            return "无";
        }
        return String.format(Locale.ROOT, "%+.1f 秒", value / 1000f);
    }

    public static long seekTargetMs(long lineTimeMs, int offsetMs) {
        return Math.max(0L, lineTimeMs - clampMs(offsetMs));
    }
}
