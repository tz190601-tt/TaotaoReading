package com.taotao.reading.reader;

/**
 * 仿真卷页的纯几何计算（v1.0.8 重做）：无 Android 依赖，可 JVM 自测。
 *
 * <p>模型：卷起角 C 与触点 P 的垂直平分线为折痕。当前页被折起的区域
 * R = 页面矩形 ∩ 含 C 的半平面（Sutherland–Hodgman 裁剪，输入矩形凸、
 * 半平面凸，故 R 恒为凸多边形、不会自交）；flap = R 关于折痕的镜像，
 * C 的镜像恰为 P。绘制层用 {@link Result#reflect} 的仿射系数把当前页
 * 内容反射到 flap 内，即纸背（镜像文字）；再叠圆柱卷轴渐变与投影，
 * 得到 QQ 阅读式的卷页观感。</p>
 *
 * <p>不变量（自测覆盖）：P 自 C 向对侧移动时 R 面积单调不减；flap 每个
 * 顶点都是对应 R 顶点关于折痕的镜像；P≈C、P 在页外、含 NaN/Inf 的输入
 * 一律返回 invalid 而不是产出 NaN 几何。</p>
 */
public final class PageCurlGeometry {

    public static final class Result {
        public boolean valid;
        /** R 覆盖整页（折痕已扫出页面）：绘制层直接整页切目标页。 */
        public boolean fullCover;
        /** 折痕上一点（C、P 中点）。 */
        public float mx, my;
        /** 折痕法线单位向量（C -&gt; P 方向）。 */
        public float nx, ny;
        /** 折痕方向单位向量。 */
        public float dx, dy;
        /** C 到折痕的距离 = |P-C|/2，即卷起深度。 */
        public float depth;
        /** 卷起进度 0..1：R 面积 / 整页面积，随 P 远离 C 单调不减。 */
        public float progress;
        /** R 多边形顶点（与 regionY 同长，&gt;=3）。 */
        public float[] regionX, regionY;
        /** flap 多边形顶点：region 各点关于折痕的镜像，同序。 */
        public float[] flapX, flapY;
        /** 关于折痕的反射仿射：x' = a*x + b*y + c；y' = b*x + e*y + f。 */
        public float ra, rb, rc, re, rf;
        /** 折痕与页面矩形的交段端点；hasFoldSeg 为 false 时无意义。 */
        public boolean hasFoldSeg;
        public float segX1, segY1, segX2, segY2;
    }

    private PageCurlGeometry() {}

    /**
     * @param w 页面宽 px，h 页面高 px
     * @param cx 卷起角 x，cy 卷起角 y（页面四角之一）
     * @param px 触点 x，py 触点 y（角点的镜像位置，可略出页面）
     */
    public static Result compute(float w, float h, float cx, float cy, float px, float py) {
        Result r = new Result();
        if (!(w > 0) || !(h > 0)) return r;
        if (!isFinite(cx) || !isFinite(cy) || !isFinite(px) || !isFinite(py)) return r;
        float vx = px - cx, vy = py - cy;
        float len2 = vx * vx + vy * vy;
        if (!isFinite(len2) || len2 < 4f) return r; // P 与 C 几乎重合，还没卷起来
        float mx = (cx + px) / 2f, my = (cy + py) / 2f;
        float len = (float) Math.sqrt(len2);
        float nx = vx / len, ny = vy / len;
        float dx = -ny, dy = nx;

        // R = 矩形 ∩ {(X-M)·n <= 0}
        float[] rx = {0, w, w, 0};
        float[] ry = {0, 0, h, h};
        float[][] clipped = clipHalfPlane(rx, ry, mx, my, nx, ny);
        if (clipped == null || clipped[0].length < 3) return r;
        float[] regionX = clipped[0], regionY = clipped[1];

        double area = Math.abs(polygonArea(regionX, regionY));
        double pageArea = (double) w * h;

        r.mx = mx; r.my = my;
        r.nx = nx; r.ny = ny;
        r.dx = dx; r.dy = dy;
        r.depth = len / 2f;
        r.regionX = regionX; r.regionY = regionY;
        r.progress = (float) Math.max(0.0, Math.min(1.0, area / pageArea));
        r.fullCover = area >= pageArea * 0.999;

        // 反射仿射系数（折痕方向单位向量 d、法线 n，过点 M）：
        // reflect(X) = M + (d·(X-M)) d - (n·(X-M)) n
        float a = dx * dx - nx * nx;
        float b = dx * dy - nx * ny;
        float e = dy * dy - ny * ny;
        r.ra = a; r.rb = b; r.re = e;
        r.rc = mx - (a * mx + b * my);
        r.rf = my - (b * mx + e * my);

        // flap = R 各顶点镜像（C 的镜像恰为 P，可作自测锚点）
        int n = regionX.length;
        r.flapX = new float[n];
        r.flapY = new float[n];
        for (int i = 0; i < n; i++) {
            float d = (regionX[i] - mx) * nx + (regionY[i] - my) * ny;
            r.flapX[i] = regionX[i] - 2f * d * nx;
            r.flapY[i] = regionY[i] - 2f * d * ny;
        }

        // 折痕段端点：R 顶点中落在折痕上（法向距离 ~0）的点，取两个不同点
        int found = 0;
        for (int i = 0; i < n; i++) {
            float d = (regionX[i] - mx) * nx + (regionY[i] - my) * ny;
            if (Math.abs(d) <= 1.5f) {
                if (found == 0) {
                    r.segX1 = regionX[i]; r.segY1 = regionY[i]; found = 1;
                } else if (Math.abs(regionX[i] - r.segX1) > 1f || Math.abs(regionY[i] - r.segY1) > 1f) {
                    r.segX2 = regionX[i]; r.segY2 = regionY[i]; found = 2; break;
                }
            }
        }
        r.hasFoldSeg = found == 2;
        r.valid = true;
        return r;
    }

    /** 反射一点（与 flap 计算同公式，供绘制层与自测共用）。 */
    public static float[] reflectPoint(Result r, float x, float y) {
        return new float[]{r.ra * x + r.rb * y + r.rc, r.rb * x + r.re * y + r.rf};
    }

    private static boolean isFinite(float v) {
        return !Float.isNaN(v) && !Float.isInfinite(v);
    }

    /** 半平面裁剪：保留 (X-M)·n &lt;= 0 一侧。返回 {xs, ys}，退化时返回 null。 */
    private static float[][] clipHalfPlane(float[] xs, float[] ys, float mx, float my, float nx, float ny) {
        int n = xs.length;
        float[] ox = new float[n + 1];
        float[] oy = new float[n + 1];
        int m = 0;
        for (int i = 0; i < n; i++) {
            float curx = xs[i], cury = ys[i];
            float nxtx = xs[(i + 1) % n], nxty = ys[(i + 1) % n];
            float dc = (curx - mx) * nx + (cury - my) * ny;
            float dn = (nxtx - mx) * nx + (nxty - my) * ny;
            boolean curIn = dc <= 0.01f, nxtIn = dn <= 0.01f;
            if (curIn) { ox[m] = curx; oy[m] = cury; m++; }
            if (curIn != nxtIn) {
                float t = dc / (dc - dn);
                ox[m] = curx + (nxtx - curx) * t;
                oy[m] = cury + (nxty - cury) * t;
                m++;
            }
        }
        if (m < 3) return null;
        float[] fx = new float[m], fy = new float[m];
        System.arraycopy(ox, 0, fx, 0, m);
        System.arraycopy(oy, 0, fy, 0, m);
        return new float[][]{fx, fy};
    }

    private static double polygonArea(float[] xs, float[] ys) {
        double s = 0;
        for (int i = 0; i < xs.length; i++) {
            int j = (i + 1) % xs.length;
            s += (double) xs[i] * ys[j] - (double) xs[j] * ys[i];
        }
        return s / 2.0;
    }
}
