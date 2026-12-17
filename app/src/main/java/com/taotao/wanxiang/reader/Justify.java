package com.taotao.wanxiang.reader;

public final class Justify {

    public static final float MAX_SPACING_EM = 0.30f;

    private Justify() {}

    public static float letterSpacingEm(float naturalWidthPx, float availPx,
                                        int charCount, float textSizePx) {
        if (charCount <= 1 || textSizePx <= 0f) return 0f;
        if (Float.isNaN(naturalWidthPx) || Float.isNaN(availPx)) return 0f;
        float slack = availPx - naturalWidthPx;
        if (!(slack > 0.5f)) return 0f;

        float perPx = slack / charCount;
        float em = perPx / textSizePx;
        if (em > MAX_SPACING_EM) return 0f;
        return em;
    }

    public static float drawnWidthPx(float naturalWidthPx, int charCount,
                                     float spacingEm, float textSizePx) {
        return naturalWidthPx + charCount * spacingEm * textSizePx;
    }

    public static int glyphCount(String s, int start, int end) {
        if (s == null || start < 0 || end < start || end > s.length()) return 0;
        return Character.codePointCount(s, start, end);
    }
}
