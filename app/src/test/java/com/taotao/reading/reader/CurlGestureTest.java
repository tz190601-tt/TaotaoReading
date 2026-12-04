package com.taotao.reading.reader;

/**
 * 要求 D 的 JVM 自测（v1.0.9 新增）：CurlGesture 分发判定（横向拖动 /
 * 点按 / 方向 / 卷角选择）+ PageCurlGeometry 对任意起拖点（屏幕中部、
 * 左右边缘、四角）的进度单调与合法性。
 * 全部断言通过以 0 退出；任一失败以 1 退出。
 */
public final class CurlGestureTest {

    private static int failures = 0;

    private CurlGestureTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static boolean finite(float v) {
        return !Float.isNaN(v) && !Float.isInfinite(v);
    }

    /** P 自角点附近沿 +x/-x 水平拖过页面：progress 单调不减且全程 finite。 */
    private static boolean sweepMono(float w, float h, float cx, float cy, float toX) {
        float prev = -1f;
        int steps = 24;
        for (int i = 1; i <= steps; i++) {
            float t = i / (float) steps;
            float px = cx + (toX - cx) * t;
            float py = cy + (h / 2f - cy) * t * 0.5f; // 略带纵向漂移，模拟真实手指
            PageCurlGeometry.Result r = PageCurlGeometry.compute(w, h, cx, cy, px, py);
            if (!r.valid) return false;
            if (!finite(r.progress) || !finite(r.mx) || !finite(r.my)) return false;
            if (r.progress < prev - 1e-4f) return false;
            prev = r.progress;
        }
        return prev > 0.2f;
    }

    public static void main(String[] args) {
        float slop = 20f; // dp(10) @ density 2

        // ---- 分发判定 ----
        check("中部横向拖动判为拖动", CurlGesture.isHorizontalDrag(60f, 8f, slop));
        check("左边缘横向拖动判为拖动", CurlGesture.isHorizontalDrag(-60f, 3f, slop));
        check("竖向滑动不触发翻页", !CurlGesture.isHorizontalDrag(8f, 90f, slop));
        check("竖向占优的斜滑不触发", !CurlGesture.isHorizontalDrag(30f, 44f, slop));
        check("阈值内不算拖动", !CurlGesture.isHorizontalDrag(19f, 2f, slop));
        check("阈值内松手仍是点按", CurlGesture.isTap(12f, -9f, slop));
        check("超阈值不是点按", !CurlGesture.isTap(21f, 0f, slop));
        check("竖滑超阈值不是点按（不误触分区）", !CurlGesture.isTap(2f, 60f, slop));
        check("左拖 = 下一页", CurlGesture.dirForDx(-3f) == -1);
        check("右拖 = 上一页", CurlGesture.dirForDx(3f) == 1);

        // ---- GL 翻页提交改写（v1.5.2）：拖满 1/4 屏宽改写 UP 的 x ----
        // vx=0 时速度判据不触发，以下仍是纯距离判据口径（v1.5.3 签名）。
        float gw = 720f;
        float flingV = CurlGesture.FLING_COMMIT_PX_PER_SEC; // 800 px/s
        float minFling = 48f; // 24dp @ density 2
        check("左拖 30% 屏宽 -> 改写到 0.40w",
                Math.abs(CurlGesture.commitRewriteX(-0.30f * gw, 0f, gw, flingV, minFling) - 0.40f * gw) < 1e-3f);
        check("右拖 30% 屏宽 -> 改写到 0.60w",
                Math.abs(CurlGesture.commitRewriteX(0.30f * gw, 0f, gw, flingV, minFling) - 0.60f * gw) < 1e-3f);
        check("左拖恰满 25% 屏宽 -> 改写（边界含等号）",
                Math.abs(CurlGesture.commitRewriteX(-0.25f * gw, 0f, gw, flingV, minFling) - 0.40f * gw) < 1e-3f);
        check("左拖 20% 屏宽 -> 不改写（NaN）",
                Float.isNaN(CurlGesture.commitRewriteX(-0.20f * gw, 0f, gw, flingV, minFling)));
        check("右拖 20% 屏宽 -> 不改写（NaN）",
                Float.isNaN(CurlGesture.commitRewriteX(0.20f * gw, 0f, gw, flingV, minFling)));
        check("无位移 -> 不改写（NaN）",
                Float.isNaN(CurlGesture.commitRewriteX(0f, 0f, gw, flingV, minFling)));
        check("宽度为 0 -> 不改写（NaN）",
                Float.isNaN(CurlGesture.commitRewriteX(-0.30f * gw, 0f, 0f, flingV, minFling)));
        check("宽度为负 -> 不改写（NaN）",
                Float.isNaN(CurlGesture.commitRewriteX(-0.30f * gw, 0f, -gw, flingV, minFling)));

        // ---- GL 翻页速度判据（v1.5.3）：快划短距同样改写 ----
        check("快划短距（左划 8% 屏宽、-1500px/s）-> 改写到 0.40w",
                Math.abs(CurlGesture.commitRewriteX(-0.08f * gw, -1500f, gw, flingV, minFling) - 0.40f * gw) < 1e-3f);
        check("快划短距（右划 8% 屏宽、+1500px/s）-> 改写到 0.60w",
                Math.abs(CurlGesture.commitRewriteX(0.08f * gw, 1500f, gw, flingV, minFling) - 0.60f * gw) < 1e-3f);
        check("慢速短距（左划 8% 屏宽、-300px/s）-> 不改写（NaN）",
                Float.isNaN(CurlGesture.commitRewriteX(-0.08f * gw, -300f, gw, flingV, minFling)));
        check("速度与位移反向（左划位移、+1500px/s）-> 不改写（NaN）",
                Float.isNaN(CurlGesture.commitRewriteX(-0.08f * gw, 1500f, gw, flingV, minFling)));
        check("位移过小（-10px、-2000px/s）-> 不改写（NaN）",
                Float.isNaN(CurlGesture.commitRewriteX(-10f, -2000f, gw, flingV, minFling)));
        check("速度恰达阈值（-800px/s、短距）-> 改写（边界含等号）",
                Math.abs(CurlGesture.commitRewriteX(-0.08f * gw, -800f, gw, flingV, minFling) - 0.40f * gw) < 1e-3f);
        check("高速但宽度非正 -> 不改写（NaN）",
                Float.isNaN(CurlGesture.commitRewriteX(-0.08f * gw, -1500f, 0f, flingV, minFling)));

        // ---- 未转发态快划判定（v1.5.3）：isFlingTurn ----
        check("快划（左划短距、横向主导、高速度）-> fling 翻页",
                CurlGesture.isFlingTurn(-0.08f * gw, 10f, -1500f, minFling));
        check("快划（右划短距、横向主导、高速度）-> fling 翻页",
                CurlGesture.isFlingTurn(0.08f * gw, -10f, 1500f, minFling));
        check("快划但竖向占优 -> 不是 fling 翻页",
                !CurlGesture.isFlingTurn(-0.08f * gw, 90f, -1500f, minFling));
        check("快划但位移不足最小距离 -> 不是 fling 翻页",
                !CurlGesture.isFlingTurn(-30f, 5f, -1500f, minFling));
        check("慢速短划 -> 不是 fling 翻页",
                !CurlGesture.isFlingTurn(-0.08f * gw, 10f, -300f, minFling));

        // ---- 卷轴锚点：方向定左右边，纵向跟随起拖点并轻微收束 ----
        float w = 720f, h = 1280f;
        float[] c1 = CurlGesture.cornerFor(-1, h * 0.75f, w, h);
        check("左拖+下半起拖 -> 右边轻微收束",
                c1[0] == w && c1[1] > h * 0.75f && c1[1] < h * 0.77f);
        float[] c2 = CurlGesture.cornerFor(-1, h * 0.25f, w, h);
        check("左拖+上半起拖 -> 右边轻微收束",
                c2[0] == w && c2[1] < h * 0.25f && c2[1] > h * 0.23f);
        float[] c3 = CurlGesture.cornerFor(1, h * 0.75f, w, h);
        check("右拖+下半起拖 -> 左边轻微收束",
                c3[0] == 0f && c3[1] > h * 0.75f && c3[1] < h * 0.77f);
        float[] c4 = CurlGesture.cornerFor(1, h * 0.1f, w, h);
        check("右拖+上半起拖 -> 左边收束封顶",
                c4[0] == 0f && c4[1] > 0f && c4[1] < h * 0.1f);
        float[] c5 = CurlGesture.cornerFor(-1, h / 2f, w, h);
        check("中线起拖 -> 右侧同高",
                c5[0] == w && Math.abs(c5[1] - h / 2f) < 1e-4f);

        // ---- 几何：四角出发、拖向对侧，进度单调合法 ----
        check("右下角拖向左：单调", sweepMono(w, h, w, h, -w * 0.3f));
        check("右上角拖向左：单调", sweepMono(w, h, w, 0, -w * 0.3f));
        check("左下角拖向右：单调", sweepMono(w, h, 0, h, w * 1.3f));
        check("左上角拖向右：单调", sweepMono(w, h, 0, 0, w * 1.3f));

        // ---- 任意起拖点：P 在屏幕中部 / 边缘中点时几何合法 ----
        PageCurlGeometry.Result mid = PageCurlGeometry.compute(w, h, w, h, w / 2f, h / 2f);
        check("P 在屏幕正中：valid 且进度居中", mid.valid
                && mid.progress > 0.05f && mid.progress < 0.95f);
        PageCurlGeometry.Result edge = PageCurlGeometry.compute(w, h, w, 0, w - 4f, h / 2f);
        check("P 贴右边缘中点：valid", edge.valid && finite(edge.progress));
        PageCurlGeometry.Result leftEdge = PageCurlGeometry.compute(w, h, 0, h, 4f, h / 2f);
        check("P 贴左边缘中点：valid", leftEdge.valid && finite(leftEdge.progress));
        // 中部起拖的小位移：进度小但为正（卷起跟手、不跳变）
        PageCurlGeometry.Result small = PageCurlGeometry.compute(w, h, w, h, w - 60f, h - 40f);
        check("中部小拖动：小而正的进度", small.valid
                && small.progress > 0f && small.progress < 0.2f);

        // ---- v1.1.4 角部起拖斜向修正：角部带判定 + 触点旋转 ----
        check("下边缘带内 = 角部起拖", CurlGesture.isCornerAnchorBand(h * 0.9f, h));
        check("上边缘带内 = 角部起拖", CurlGesture.isCornerAnchorBand(h * 0.1f, h));
        check("页中起拖 != 角部起拖", !CurlGesture.isCornerAnchorBand(h * 0.5f, h));
        check("带边界 0.16h = 角部起拖", CurlGesture.isCornerAnchorBand(h * 0.16f, h));
        check("带边界 0.84h = 角部起拖", CurlGesture.isCornerAnchorBand(h * 0.84f, h));

        float[] out = new float[2];
        // 右下角竖直上拖 500px：修正后保持距离、横向分量达下限、仍向上
        CurlGesture.effectiveTouch(true, w, h, w, h - 500f, w, h, out);
        double len = Math.hypot(out[0] - w, out[1] - h);
        check("角部竖直拖：修正保持拖动距离", Math.abs(len - 500f) < 0.5f);
        check("角部竖直拖：修正后横向分量达下限",
                Math.abs(out[0] - w) / len >= CurlGesture.MIN_OBLIQUE_X - 1e-3);
        check("角部竖直拖：修正后仍向上且向页内", out[1] < h && out[0] < w);
        // 修正后的触点喂给 CurlRoll：折线方向明显斜向（|d.y| = |nx| >= 下限），
        // 不再是整页宽水平折线
        CurlRoll.Result rr = new CurlRoll.Result();
        CurlRoll.compute(rr, w, h, w, h, out[0], out[1]);
        check("角部竖直拖：折线斜向（|dy|>=0.44）", rr.valid && Math.abs(rr.dy) >= 0.44f);
        // 垂落段投影宽度收束：折线斜向后材料区多边形沿折线方向的跨度
        // 小于整页对角跨度（平板不再横贯整页）
        if (rr.valid && rr.regionCount >= 3) {
            float bMin = Float.MAX_VALUE, bMax = -Float.MAX_VALUE;
            for (int i = 0; i < rr.regionCount; i++) {
                float beta = (rr.regionX[i] - rr.mx) * rr.dx + (rr.regionY[i] - rr.my) * rr.dy;
                bMin = Math.min(bMin, beta);
                bMax = Math.max(bMax, beta);
            }
            double fullBeta = Math.abs(w * rr.dx) + Math.abs(h * rr.dy);
            check("角部竖直拖：材料区沿折线跨度收束", (bMax - bMin) < fullBeta * 0.98);
        } else {
            check("角部竖直拖：材料区沿折线跨度收束", false);
        }
        // 非角部起拖：原样返回
        CurlGesture.effectiveTouch(false, w, h, w, h - 500f, w, h, out);
        check("非角部起拖：触点不修正", out[0] == w && out[1] == h - 500f);
        // 角部起拖但方向已够斜（横向占优）：原样返回
        CurlGesture.effectiveTouch(true, w, h, w - 500f, h - 100f, w, h, out);
        check("角部斜拖已够斜：触点不修正", out[0] == w - 500f && out[1] == h - 100f);
        // 左上角对称：竖直下拖同样修正且方向保持
        CurlGesture.effectiveTouch(true, 0, 0, 0, 500f, w, h, out);
        double len2 = Math.hypot(out[0], out[1]);
        check("左上角竖直拖：修正保持距离且向页内",
                Math.abs(len2 - 500f) < 0.5f && out[0] > 0 && out[1] > 0
                        && out[0] / len2 >= CurlGesture.MIN_OBLIQUE_X - 1e-3);

        if (failures > 0) {
            System.out.println("CurlGestureTest FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("CurlGestureTest PASS");
    }
}
