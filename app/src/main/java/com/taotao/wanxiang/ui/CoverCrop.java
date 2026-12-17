package com.taotao.wanxiang.ui;

public final class CoverCrop {

    private CoverCrop() {
    }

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
