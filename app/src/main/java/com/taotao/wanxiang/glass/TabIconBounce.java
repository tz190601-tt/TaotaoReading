package com.taotao.wanxiang.glass;

public final class TabIconBounce {

    public static final long DURATION_MS = 300;

    public static final float PEAK = 1.25f;

    private TabIconBounce() {}

    public static float scaleAt(float t) {
        if (t <= 0f || t >= 1f) return 1f;
        if (t < 0.35f) {

            float u = t / 0.35f;
            float ease = 1f - (1f - u) * (1f - u);
            return 1f + (PEAK - 1f) * ease;
        }
        if (t < 0.7f) {

            float u = (t - 0.35f) / 0.35f;
            return PEAK - (PEAK - 0.94f) * u;
        }

        float u = (t - 0.7f) / 0.3f;
        return 0.94f + 0.06f * u * u;
    }
}
