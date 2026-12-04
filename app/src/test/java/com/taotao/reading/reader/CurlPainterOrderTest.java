package com.taotao.reading.reader;

/**
 * 画家序回归测试（v1.4.1 新增）：钉死已翻平铺段与正面弯曲段在
 * 投影上重叠的几何事实——这个事实决定了生产画家序必须是
 * 「正面弯曲段 → 纸背弯曲段 → 已翻平铺段最后」。
 *
 * <p>根因（2026-12-04 真机录屏）：v1.4.0 把平铺遍画在最前、正面遍
 * （白底不透明）后画盖住它，同一竖带内正向字＋镜像字＋目标页
 * 三层叠印。平铺段投影起点 φB=tangentT−R·sinΘ（Θ=140°）落在
 * 正面弯曲段投影 [tangentT−R, tangentT] 内部 0.357R 处，两段在
 * [φB, tangentT]（宽 0.643R）重叠；平铺段 z 自 R·(1−cosΘ)≈1.766R
 * 起沿 40° 斜面继续升高，在重叠区恒高于正面段，因此平铺段 z
 * 最高、必须最后画。生产 ReaderView.drawCurlMesh 的顺序与本测
 * 试钉死的几何事实一致时，录屏的三层叠印即消失；若有人把平铺
 * 遍移回正面遍之前，本测试的断言仍通过（它是纯几何事实），但
 * 必须先看懂这里的注释——顺序错了就是 v1.4.0 的 bug 重现。
 * 全部断言通过以 0 退出；任一失败以 1 退出。</p>
 */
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

    /**
     * 在给定投影 φ 处分别取弯曲弧上与平铺段上的 z：弧上 s=R·asin((tangentT−φ)/R)，
     * 平铺段上 s=bendS+(φ−φB)/(−cosΘ)。重叠区内平铺段必须严格高于正面段。
     */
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
        // 平铺投影起点：φ(bendS) = tangentT − R·sinΘ
        float phiB = phiAt(b, b.bendS);
        check(tag + " φB = tangentT − R·sin140°",
                Math.abs(phiB - (tt - r * (float) Math.sin(BendFold.THETA_MAX))) < 0.5f);
        // 正面弯曲投影跨度 [tangentT−R, tangentT]
        check(tag + " 正面投影左界 = tangentT − R",
                Math.abs(phiAt(b, r * (float) (Math.PI / 2)) - (tt - r)) < 0.5f);
        check(tag + " 正面投影右界 = tangentT",
                Math.abs(phiAt(b, 0f) - tt) < 0.5f);
        // 重叠宽 = tangentT − φB = R·sin140° ≈ 0.643R
        float overlap = tt - phiB;
        check(tag + " 重叠宽 = 0.643R",
                Math.abs(overlap - r * (float) Math.sin(BendFold.THETA_MAX)) < 0.5f);
        check(tag + " 重叠宽 > 0（两段投影确实相交）", overlap > 0.1f * r);
        // 平铺段 z：弧末端 zB = R·(1−cos140°) ≈ 1.766R，且沿平铺段继续升高
        float zB = zAt(b, b.bendS);
        check(tag + " 平铺起点 z = R·(1−cos140°) ≈ 1.766R",
                Math.abs(zB - r * (1f - (float) Math.cos(BendFold.THETA_MAX))) < 0.5f);
        check(tag + " 平铺段 z 沿段升高",
                zAt(b, b.bendS + 0.5f * r) > zB + 0.1f * r);
        checkOverlapZ(b, tag);
    }

    public static void main(String[] args) {
        float w = 720f, h = 1280f;
        // 侧拖三档深度（与渲染台 A/B 帧同口径：右侧中部起拖向左）
        checkOne(compute(w, h, w, 640f, 500f, 640f), "侧拖浅");
        checkOne(compute(w, h, w, 640f, 380f, 640f), "侧拖中");
        checkOne(compute(w, h, w, 640f, 200f, 640f), "侧拖深");
        // 角拖（与渲染台 C 帧同口径：右下角起拖斜向左上）
        checkOne(compute(w, h, w, h, 150f, 640f), "角拖");
        // 回翻（与渲染台 D 帧同口径：左角起拖）
        checkOne(compute(w, h, 0f, 640f, 430f, 640f), "回翻");

        if (failures > 0) {
            System.out.println("FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("ALL OK");
    }
}
