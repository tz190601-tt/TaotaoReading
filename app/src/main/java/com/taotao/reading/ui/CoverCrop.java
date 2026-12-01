package com.taotao.reading.ui;

/**
 * 封面 centerCrop 的纯数学部分（零 Android 依赖，供 CoverView 调用与 JVM 自测）。
 */
public final class CoverCrop {

    private CoverCrop() {
    }

    /**
     * centerCrop 的源裁剪矩形：从 bw×bh 的原图中央裁出与目标 vw×vh 同宽高比
     * 的最大矩形，返回 {left, top, right, bottom}。任一尺寸非法时返回整图矩形。
     */
    public static float[] centerCropSrc(int bw, int bh, int vw, int vh) {
        if (bw <= 0 || bh <= 0 || vw <= 0 || vh <= 0) {
            return new float[]{0, 0, Math.max(0, bw), Math.max(0, bh)};
        }
        float scale = Math.max((float) vw / bw, (float) vh / bh);
        float cropW = vw / scale, cropH = vh / scale;
        float left = (bw - cropW) / 2f, top = (bh - cropH) / 2f;
        return new float[]{left, top, left + cropW, top + cropH};
    }
}
