package com.taotao.reading.glass;

/**
 * 底部 Tab 图标点击跳动的缩放曲线（纯函数，v1.0.8 新增，可 JVM 自测）。
 * t: 0..1（动画进度）-> scale：1.0 起，约 1/3 处冲到 1.25 峰值，
 * 回落时略过冲到 0.94，再平滑收回 1.0，形成一次「弹跳-回弹」。
 */
public final class TabIconBounce {

    /** 动画时长（ms）。 */
    public static final long DURATION_MS = 300;
    /** 峰值缩放。 */
    public static final float PEAK = 1.25f;

    private TabIconBounce() {}

    public static float scaleAt(float t) {
        if (t <= 0f || t >= 1f) return 1f;
        if (t < 0.35f) {
            // 上冲：二次减速到峰值
            float u = t / 0.35f;
            float ease = 1f - (1f - u) * (1f - u);
            return 1f + (PEAK - 1f) * ease;
        }
        if (t < 0.7f) {
            // 回落：越过 1.0 到 0.94（回弹过冲）
            float u = (t - 0.35f) / 0.35f;
            return PEAK - (PEAK - 0.94f) * u;
        }
        // 收尾：从 0.94 平滑回到 1.0
        float u = (t - 0.7f) / 0.3f;
        return 0.94f + 0.06f * u * u;
    }
}
