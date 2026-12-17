package com.taotao.wanxiang.ui;

public class CoverCropTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {

        float[] r = CoverCrop.centerCropSrc(800, 600, 300, 400);
        checkRect("横图入竖框", r, 175f, 0f, 625f, 600f);

        r = CoverCrop.centerCropSrc(600, 800, 300, 400);
        checkRect("同比例整图", r, 0f, 0f, 600f, 800f);

        r = CoverCrop.centerCropSrc(120, 160, 480, 640);
        checkRect("小图铺满", r, 0f, 0f, 120f, 160f);

        r = CoverCrop.centerCropSrc(400, 1600, 300, 400);
        checkRect("超高图入竖框", r, 0f, 533.333f, 400f, 1066.667f);

        r = CoverCrop.centerCropSrc(500, 500, 300, 400);
        checkRect("方图入竖框", r, 62.5f, 0f, 437.5f, 500f);

        int[][] cases = {{1024, 768, 200, 300}, {333, 999, 111, 222}, {50, 50, 400, 300}};
        boolean invariant = true;
        for (int[] c : cases) {
            float[] s = CoverCrop.centerCropSrc(c[0], c[1], c[2], c[3]);
            float ratio = (s[2] - s[0]) / (s[3] - s[1]);
            float want = (float) c[2] / c[3];
            if (Math.abs(ratio - want) > 0.01f || s[0] < -0.01f || s[1] < -0.01f
                    || s[2] > c[0] + 0.01f || s[3] > c[1] + 0.01f) {
                invariant = false;
            }
        }
        check("不变量：比例一致且不越界", invariant);

        r = CoverCrop.centerCropSrc(0, 100, 300, 400);
        check("非法尺寸退回整图", r[0] == 0 && r[1] == 0 && r[2] == 0 && r[3] == 100);

        System.out.println("==================================");
        System.out.println("PASS: " + passed + "  FAIL: " + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void checkRect(String label, float[] r,
                                  float l, float t, float rr, float b) {
        boolean ok = r != null && r.length == 4
                && Math.abs(r[0] - l) < 0.6f && Math.abs(r[1] - t) < 0.6f
                && Math.abs(r[2] - rr) < 0.6f && Math.abs(r[3] - b) < 0.6f;
        if (ok) {
            passed++;
            System.out.println("[PASS] " + label);
        } else {
            failed++;
            System.out.println("[FAIL] " + label + " 实际=" + java.util.Arrays.toString(r));
        }
    }

    private static void check(String label, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("[PASS] " + label);
        } else {
            failed++;
            System.out.println("[FAIL] " + label);
        }
    }
}
