package com.taotao.reading.reader;

/**
 * PageCurlGeometry 的 JVM 自测（v1.0.8 新增）：卷页几何约束——
 * 进度单调、镜像正确、无自交（凸性）、边界不 NaN。
 * 全部断言通过以 0 退出；任一失败以 1 退出。
 */
public final class PageCurlGeometryTest {

    private static int failures = 0;

    private PageCurlGeometryTest() {}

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

    private static boolean allFinite(PageCurlGeometry.Result r) {
        if (!finite(r.mx) || !finite(r.my) || !finite(r.progress) || !finite(r.depth)) return false;
        for (float v : r.regionX) if (!finite(v)) return false;
        for (float v : r.regionY) if (!finite(v)) return false;
        for (float v : r.flapX) if (!finite(v)) return false;
        for (float v : r.flapY) if (!finite(v)) return false;
        return true;
    }

    /** 凸性：相邻边叉积符号一致（裁剪自凸矩形与半平面，R 必凸 => 必不自交）。 */
    private static boolean convex(float[] xs, float[] ys) {
        int n = xs.length;
        if (n < 3) return false;
        int sign = 0;
        for (int i = 0; i < n; i++) {
            float x1 = xs[i], y1 = ys[i];
            float x2 = xs[(i + 1) % n], y2 = ys[(i + 1) % n];
            float x3 = xs[(i + 2) % n], y3 = ys[(i + 2) % n];
            float cross = (x2 - x1) * (y3 - y2) - (y2 - y1) * (x3 - x2);
            if (Math.abs(cross) < 1e-4f) continue;
            int s = cross > 0 ? 1 : -1;
            if (sign == 0) sign = s;
            else if (s != sign) return false;
        }
        return true;
    }

    public static void main(String[] args) {
        float w = 720f, h = 1280f;

        // 1) P 与 C 重合 / 几乎重合：invalid，不产出 NaN
        PageCurlGeometry.Result r0 = PageCurlGeometry.compute(w, h, w, h, w, h);
        check("P=C 时 invalid", !r0.valid);
        PageCurlGeometry.Result r0b = PageCurlGeometry.compute(w, h, w, h, w - 1f, h - 1f);
        check("P 距 C <2px 时 invalid", !r0b.valid);

        // 2) NaN / Inf / 退化尺寸：invalid
        check("NaN 输入 invalid", !PageCurlGeometry.compute(w, h, w, h, Float.NaN, 100f).valid);
        check("Inf 输入 invalid", !PageCurlGeometry.compute(w, h, w, h, Float.POSITIVE_INFINITY, 100f).valid);
        check("零宽 invalid", !PageCurlGeometry.compute(0, h, 0, h, 100f, 100f).valid);
        check("负高 invalid", !PageCurlGeometry.compute(w, -5, w, h, 100f, 100f).valid);

        // 3) 进度单调：P 从右下角沿对角线向左上移动，progress 单调不减、全程 finite
        float prev = -1f;
        boolean mono = true, fin = true, conv = true;
        for (int i = 1; i <= 20; i++) {
            float t = i / 20f;
            float px = w - t * w * 1.1f;
            float py = h - t * h * 0.35f;
            PageCurlGeometry.Result r = PageCurlGeometry.compute(w, h, w, h, px, py);
            if (!r.valid) { mono = false; break; }
            if (r.progress < prev - 1e-4f) mono = false;
            prev = r.progress;
            if (!allFinite(r)) fin = false;
            if (!convex(r.regionX, r.regionY)) conv = false;
        }
        check("对角拖动 progress 单调不减", mono && prev > 0.2f);
        check("对角拖动全程 finite", fin);
        check("对角拖动 R 恒凸（不自交）", conv);

        // 4) 水平拖动进度单调（纯左拖，下角）
        prev = -1f;
        mono = true;
        for (int i = 1; i <= 10; i++) {
            float px = w - i * (w / 10f) * 0.95f;
            PageCurlGeometry.Result r = PageCurlGeometry.compute(w, h, w, h, px, h);
            if (!r.valid || r.progress < prev - 1e-4f) { mono = false; break; }
            prev = r.progress;
        }
        check("水平拖动 progress 单调不减", mono);

        // 5) 镜像锚点：C 的镜像恰为 P；flap 顶点 = region 顶点关于折痕的镜像，
        //    且与反射仿射（reflectPoint）结果一致
        PageCurlGeometry.Result r5 = PageCurlGeometry.compute(w, h, w, h, 300f, 900f);
        check("中途卷页 valid", r5.valid);
        float[] cp = PageCurlGeometry.reflectPoint(r5, w, h);
        check("C 镜像 = P", Math.abs(cp[0] - 300f) < 0.5f && Math.abs(cp[1] - 900f) < 0.5f);
        boolean flapOk = r5.flapX.length == r5.regionX.length;
        if (flapOk) {
            for (int i = 0; i < r5.regionX.length; i++) {
                float[] m = PageCurlGeometry.reflectPoint(r5, r5.regionX[i], r5.regionY[i]);
                if (Math.abs(m[0] - r5.flapX[i]) > 0.5f || Math.abs(m[1] - r5.flapY[i]) > 0.5f) {
                    flapOk = false; break;
                }
            }
        }
        check("flap 顶点与反射仿射一致", flapOk);
        // 角点 C 本人应在 R 内（R 含 C 的半平面），其镜像 P 应在 flap 内
        boolean cInRegion = false;
        for (int i = 0; i < r5.regionX.length; i++) {
            if (Math.abs(r5.regionX[i] - w) < 0.5f && Math.abs(r5.regionY[i] - h) < 0.5f) cInRegion = true;
        }
        check("R 包含角点 C", cInRegion);

        // 6) 折痕段端点落在页面矩形边界上
        boolean segOk = !r5.hasFoldSeg || (
                onBorder(r5.segX1, r5.segY1, w, h) && onBorder(r5.segX2, r5.segY2, w, h));
        check("折痕段端点在页面边界上", segOk);

        // 7) 四个角 + P 出界钳制范围内的极端位置：全程 valid/finite/凸
        float[][] corners = {{0, 0}, {w, 0}, {0, h}, {w, h}};
        boolean edge = true;
        for (float[] c : corners) {
            float[][] ps = {
                    {c[0] + (w / 2f - c[0]) * 0.5f, c[1] + (h / 2f - c[1]) * 0.5f},
                    {-w * 0.35f, c[1]}, {w * 1.35f, c[1]},
                    {c[0], -h * 0.05f}, {c[0], h * 1.05f},
                    {w - c[0], h - c[1]},
            };
            for (float[] p : ps) {
                PageCurlGeometry.Result r = PageCurlGeometry.compute(w, h, c[0], c[1], p[0], p[1]);
                if (r.valid && (!allFinite(r) || !convex(r.regionX, r.regionY))) edge = false;
            }
        }
        check("四角极端触点 finite 且凸", edge);

        // 8) P 拖到对侧之外（钳制范围内）：progress 显著过半；
        //    P 远离页面（>2 倍对角线量级）时折痕扫出整页，fullCover 成立
        PageCurlGeometry.Result r8 = PageCurlGeometry.compute(w, h, w, h, -w * 0.3f, h * 0.9f);
        check("拖过对侧 progress 过半", r8.valid && r8.progress > 0.45f);
        PageCurlGeometry.Result r8b = PageCurlGeometry.compute(w, h, w, h, w - 2400f, h - 3200f);
        check("P 极远时 fullCover", r8b.valid && r8b.fullCover && r8b.progress > 0.99f);

        // 9) depth = |P-C|/2
        PageCurlGeometry.Result r9 = PageCurlGeometry.compute(w, h, w, h, w - 200f, h);
        check("depth 为角触距离一半", r9.valid && Math.abs(r9.depth - 100f) < 0.5f);

        if (failures > 0) {
            System.out.println("PageCurlGeometryTest FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("PageCurlGeometryTest PASS");
    }

    private static boolean onBorder(float x, float y, float w, float h) {
        float eps = 2f;
        boolean inX = x >= -eps && x <= w + eps;
        boolean inY = y >= -eps && y <= h + eps;
        boolean on = Math.abs(x) <= eps || Math.abs(x - w) <= eps
                || Math.abs(y) <= eps || Math.abs(y - h) <= eps;
        return inX && inY && on;
    }
}
