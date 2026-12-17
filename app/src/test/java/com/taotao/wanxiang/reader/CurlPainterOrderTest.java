package com.taotao.wanxiang.reader;

public final class CurlPainterOrderTest {

    private static int failures = 0;

    private CurlPainterOrderTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static BendFold.Result compute(float w, float h, float cx, float cy, float px, float py) {
        CurlRoll.Result roll = new CurlRoll.Result();
        CurlRoll.compute(roll, w, h, cx, cy, px, py);
        BendFold.Result b = new BendFold.Result();
        BendFold.compute(b, roll, w, h);
        return b;
    }

    private static float phiAt(BendFold.Result b, float s) {
        float[] out = new float[2];
        BendFold.surfacePoint(b, s, out);
        return out[0];
    }

    private static float zAt(BendFold.Result b, float s) {
        float[] out = new float[2];
        BendFold.surfacePoint(b, s, out);
        return out[1];
    }

    private static void checkOverlapZ(BendFold.Result b, String tag) {
        float r = b.radius;
        float tt = b.tangentT;
        float phiB = tt - r * (float) Math.sin(BendFold.THETA_MAX);
        float zB = r * (1f - (float) Math.cos(BendFold.THETA_MAX));
        float cosT = (float) -Math.cos(BendFold.THETA_MAX);
        for (float f : new float[] {0.25f, 0.5f, 0.75f}) {
            float phi = phiB + f * (tt - phiB);
            float sArc = r * (float) Math.asin((tt - phi) / r);
            float zFront = zAt(b, sArc);
            float sFlat = b.bendS + (phi - phiB) / cosT;
            float zFlat = zAt(b, sFlat);
            check(tag + " 重叠区 " + Math.round(f * 100) + "% 处平铺 z 高于正面 z",
                    zFlat > zFront + 0.1f * r);
            check(tag + " 重叠区平铺 z 不低于弧末端 zB",
                    zFlat >= zB - 0.5f);
        }
    }

    private static void checkOne(BendFold.Result b, String tag) {
        float r = b.radius;
        float tt = b.tangentT;
        check(tag + " valid", b.valid);

        float phiB = phiAt(b, b.bendS);
        check(tag + " φB = tangentT − R·sin140°",
                Math.abs(phiB - (tt - r * (float) Math.sin(BendFold.THETA_MAX))) < 0.5f);

        check(tag + " 正面投影左界 = tangentT − R",
                Math.abs(phiAt(b, r * (float) (Math.PI / 2)) - (tt - r)) < 0.5f);
        check(tag + " 正面投影右界 = tangentT",
                Math.abs(phiAt(b, 0f) - tt) < 0.5f);

        float overlap = tt - phiB;
        check(tag + " 重叠宽 = 0.643R",
                Math.abs(overlap - r * (float) Math.sin(BendFold.THETA_MAX)) < 0.5f);
        check(tag + " 重叠宽 > 0（两段投影确实相交）", overlap > 0.1f * r);

        float zB = zAt(b, b.bendS);
        check(tag + " 平铺起点 z = R·(1−cos140°) ≈ 1.766R",
                Math.abs(zB - r * (1f - (float) Math.cos(BendFold.THETA_MAX))) < 0.5f);
        check(tag + " 平铺段 z 沿段升高",
                zAt(b, b.bendS + 0.5f * r) > zB + 0.1f * r);
        checkOverlapZ(b, tag);
    }

    public static void main(String[] args) {
        float w = 720f, h = 1280f;

        checkOne(compute(w, h, w, 640f, 500f, 640f), "侧拖浅");
        checkOne(compute(w, h, w, 640f, 380f, 640f), "侧拖中");
        checkOne(compute(w, h, w, 640f, 200f, 640f), "侧拖深");

        checkOne(compute(w, h, w, h, 150f, 640f), "角拖");

        checkOne(compute(w, h, 0f, 640f, 430f, 640f), "回翻");

        if (failures > 0) {
            System.out.println("FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("ALL OK");
    }
}
