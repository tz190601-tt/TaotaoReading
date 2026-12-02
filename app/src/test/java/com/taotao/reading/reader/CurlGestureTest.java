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

        if (failures > 0) {
            System.out.println("CurlGestureTest FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("CurlGestureTest PASS");
    }
}
