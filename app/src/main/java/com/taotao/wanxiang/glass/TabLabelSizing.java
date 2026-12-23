package com.taotao.wanxiang.glass;

public final class TabLabelSizing {

    public static final float BASE_SIZE_SP = 12f;
    public static final float MAX_EFFECTIVE_SIZE_DP = 14f;

    private TabLabelSizing() {}

    public static float labelSizeSp(float fontScale) {
        float scale = fontScale > 0f && !Float.isNaN(fontScale)
                && !Float.isInfinite(fontScale) ? fontScale : 1f;
        float effective = BASE_SIZE_SP * scale;
        if (effective <= MAX_EFFECTIVE_SIZE_DP) {
            return BASE_SIZE_SP;
        }
        return MAX_EFFECTIVE_SIZE_DP / scale;
    }

    public static float effectiveSizeDp(float fontScale) {
        float scale = fontScale > 0f && !Float.isNaN(fontScale)
                && !Float.isInfinite(fontScale) ? fontScale : 1f;
        return labelSizeSp(scale) * scale;
    }
}
