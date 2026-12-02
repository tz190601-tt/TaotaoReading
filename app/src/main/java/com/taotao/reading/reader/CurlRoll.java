package com.taotao.reading.reader;

/**
 * 圆柱卷曲模型（v1.1.0，QQ 阅读式卷页）：无 Android 依赖，可 JVM 自测。
 *
 * <p>取代 v1.0.8 的平面折叠（{@link PageCurlGeometry}，保留作 OOM 回落）：
 * 平面折叠的 flap 是刚性平板、无卷曲弧度，折线附近正反两层文字叠印。
 * 本模型把翻起的纸真正「卷」到一个圆柱卷轴上：</p>
 *
 * <ul>
 *   <li>基准系沿用旧模型：折线 = 卷起角 C 与触点 P 的垂直平分线，M 为中点，
 *       n 为 C-&gt;P 单位法线，d 为折线方向。材料坐标 t(X)=(X-M)·n：
 *       C 在 t=-depth、折线在 0、P 在 +depth（depth=|P-C|/2）。</li>
 *   <li>卷轴：轴线平行于 d、半径 r 的圆柱，底面切于纸面，切点线在
 *       t=tangentT。r 随拖动深度连续变化（r=min(0.45·depth, 0.11·w)）：
 *       刚起拖时卷紧贴页角，拖深后卷径变大、松弛自然。</li>
 *   <li>tangentT 由「页角材料卷完后其投影恰落回触点 P」约束确定：
 *       页角弧长 sMax=tangentT+depth，其投影 φ(sMax)=depth。
 *       sMax/r &lt;= 2π 时对 tangentT 二分求解（f(t)=t-r·sin((t+depth)/r)-depth
 *       单调不减）；更深时页角已垂落（见下），tangentT=π·r。</li>
 *   <li>弧长守恒映射：材料点距切点的弧长 s=tangentT-t。s&lt;=2π·r 时卷在
 *       圆柱上，卷角 θ=s/r，投影 φ(s)=tangentT-r·sin(θ)，高度
 *       z=r·(1-cos(θ))；θ&lt;π 为前半圈（正面），θ&gt;π 为后半圈（纸背）；
 *       s&gt;2π·r 的材料已绕满一圈、垂落在卷的远侧平面上（纸背朝上），
 *       φ(s)=tangentT+(s-2π·r)。</li>
 *   <li>渲染按条带合成：把弧长 [0, sMax] 切成 stripCount 条（自适应，
 *       每条卷角约 0.1 rad），逐条给出材料区间、投影区间、正/纸背、
 *       内容不透明度与明暗叠加量；条带按 s 升序绘制（后卷的在外层）。</li>
 * </ul>
 *
 * <p>不变量（自测覆盖）：φ(sMax)=depth（页角跟手）；表面点嵌入
 * (φ(s), z(s)) 的弧长守恒；条带在 s 上无缝无重叠、投影区间首尾相接；
 * 四角/边缘/中心触点不退化；进度随拖动单调不减。</p>
 *
 * <p>Result 为可复用结构：{@link #compute} 填充调用方持有的实例，
 * 绘制热路径不产生分配。</p>
 */
public final class CurlRoll {

    /** 条带上限（缓冲预分配尺寸）。 */
    public static final int MAX_STRIPS = 96;
    /** 多边形顶点上限（矩形经两次半平面裁剪至多 6 点，留余量）。 */
    private static final int MAX_POLY = 7;

    public static final class Result {
        public boolean valid;
        /** 折线中点与基准系：n 为 C-&gt;P 法线，d 为折线方向。 */
        public float mx, my, nx, ny, dx, dy;
        /** 卷起深度 |P-C|/2。 */
        public float depth;
        /** 卷轴半径。 */
        public float radius;
        /** 切点线材料坐标（=切点的投影坐标，纸面在此离开平面卷上卷轴）。 */
        public float tangentT;
        /** 页角材料的弧长（= tangentT + depth，全卷最大弧长）。 */
        public float cornerS;
        /** 页角卷角 = cornerS / radius（可 &gt; 2π，表示页角已垂落）。 */
        public float cornerTheta;
        /** 卷起进度 0..1：被卷材料区面积 / 整页面积，随拖动单调不减。 */
        public float progress;
        /** 被卷材料区多边形（页面 ∩ {t &lt; tangentT}）。 */
        public int regionCount;
        public final float[] regionX = new float[MAX_POLY];
        public final float[] regionY = new float[MAX_POLY];
        /** 未卷平坦区多边形（页面 ∩ {t &gt;= tangentT}），可为 0（整页已卷）。 */
        public int flatCount;
        public final float[] flatX = new float[MAX_POLY];
        public final float[] flatY = new float[MAX_POLY];

        public int stripCount;
        /** 逐条带：材料弧长区间 [s0, s1] 与其投影区间 [t0, t1]（=φ(s0), φ(s1)）。 */
        public final float[] s0 = new float[MAX_STRIPS];
        public final float[] s1 = new float[MAX_STRIPS];
        public final float[] t0 = new float[MAX_STRIPS];
        public final float[] t1 = new float[MAX_STRIPS];
        /** 逐条带：true = 纸背（卷角过 π 或垂落段）。 */
        public final boolean[] back = new boolean[MAX_STRIPS];
        /** 逐条带：内容绘制不透明度 0..255（纸背透印感靠它压低）。 */
        public final int[] contentA = new int[MAX_STRIPS];
        /** 逐条带：白色高光叠加 alpha 0..255。 */
        public final int[] lightA = new int[MAX_STRIPS];
        /** 逐条带：黑色压暗叠加 alpha 0..255。 */
        public final int[] darkA = new int[MAX_STRIPS];
        /** 逐条带：材料条带 ∩ 页面 的多边形（材料坐标系，绘制层再映射到投影）。 */
        public final int[] stripPolyCount = new int[MAX_STRIPS];
        public final float[][] stripPolyX = new float[MAX_STRIPS][MAX_POLY];
        public final float[][] stripPolyY = new float[MAX_STRIPS][MAX_POLY];

        // compute 内部裁剪草稿（随 Result 复用，避免热路径分配）
        private final float[] clipX = new float[MAX_POLY + 1];
        private final float[] clipY = new float[MAX_POLY + 1];
        private final float[] clipX2 = new float[MAX_POLY + 1];
        private final float[] clipY2 = new float[MAX_POLY + 1];
    }

    private CurlRoll() {}

    /**
     * 计算卷曲几何并填充 out（复用其缓冲）。
     *
     * @param w 页面宽 px，h 页面高 px
     * @param cx 卷起角 x，cy 卷起角 y（页面四角之一）
     * @param px 触点 x，py 触点 y（可略出页面，调用方钳制）
     */
    public static void compute(Result out, float w, float h,
                               float cx, float cy, float px, float py) {
        out.valid = false;
        out.stripCount = 0;
        out.regionCount = 0;
        out.flatCount = 0;
        if (!(w > 0) || !(h > 0)) return;
        if (!isFinite(cx) || !isFinite(cy) || !isFinite(px) || !isFinite(py)) return;
        float vx = px - cx, vy = py - cy;
        float len2 = vx * vx + vy * vy;
        if (!isFinite(len2) || len2 < 4f) return; // P 与 C 几乎重合，还没卷起来
        float len = (float) Math.sqrt(len2);
        float depth = len / 2f;
        float mx = (cx + px) / 2f, my = (cy + py) / 2f;
        float nx = vx / len, ny = vy / len;
        float dx = -ny, dy = nx;

        // 卷径随深度连续变化：起拖紧、拖深松；上限约 1/9 屏宽（QQ 阅读量级）
        float radius = Math.min(depth * 0.45f, w * 0.11f);
        if (!(radius > 0.25f)) radius = 0.25f;

        // 切点 tangentT：页角投影约束 φ(sMax)=depth
        float tangentT;
        double piR = Math.PI * radius;
        if (depth >= piR) {
            // 页角弧长超过整圈：页角段垂落，tangentT 固定为 π·r（与下分支
            // 在 depth=π·r 处连续）
            tangentT = (float) piR;
        } else {
            // 二分求解 t - r·sin((t+depth)/r) = depth，区间 [-depth, 2πr-depth]
            // （两端 f 分别为 -2·depth 与 2πr-2·depth>0，f 单调不减）
            float lo = -depth, hi = (float) (2.0 * piR) - depth;
            for (int i = 0; i < 28; i++) {
                float mid = (lo + hi) / 2f;
                float f = mid - radius * (float) Math.sin((mid + depth) / radius) - depth;
                if (f > 0) hi = mid; else lo = mid;
            }
            tangentT = (lo + hi) / 2f;
        }
        float cornerS = tangentT + depth;
        float cornerTheta = cornerS / radius;

        out.mx = mx; out.my = my;
        out.nx = nx; out.ny = ny;
        out.dx = dx; out.dy = dy;
        out.depth = depth;
        out.radius = radius;
        out.tangentT = tangentT;
        out.cornerS = cornerS;
        out.cornerTheta = cornerTheta;

        // 被卷材料区（t < tangentT）与平坦区（t >= tangentT）
        out.regionCount = clipRectByT(out, w, h, Float.NEGATIVE_INFINITY, tangentT,
                out.regionX, out.regionY);
        out.flatCount = clipRectByT(out, w, h, tangentT, Float.POSITIVE_INFINITY,
                out.flatX, out.flatY);
        double pageArea = (double) w * h;
        out.progress = (float) Math.max(0.0, Math.min(1.0,
                Math.abs(polygonArea(out.regionX, out.regionY, out.regionCount)) / pageArea));

        // 条带切分：每条卷角约 0.1 rad，弧长步长随之自适应
        float step = Math.max(radius * 0.10f, 3f);
        int count = (int) Math.ceil(cornerS / step);
        if (count < 1) count = 1;
        if (count > MAX_STRIPS) count = MAX_STRIPS;
        out.stripCount = count;
        float full = (float) (2.0 * Math.PI * radius);
        for (int i = 0; i < count; i++) {
            float a = cornerS * i / count;
            float b = cornerS * (i + 1) / count;
            out.s0[i] = a;
            out.s1[i] = b;
            out.t0[i] = screenT(out, a);
            out.t1[i] = screenT(out, b);
            float mid = (a + b) / 2f;
            float thetaMid = mid / radius;
            boolean isBack = mid >= full || thetaMid >= Math.PI;
            out.back[i] = isBack;
            shadeFor(out, mid, thetaMid, isBack, full, i);
            // 材料条带多边形：弧长 [a,b] 对应材料 t ∈ [tangentT-b, tangentT-a]
            out.stripPolyCount[i] = clipRectByT(out, w, h, tangentT - b, tangentT - a,
                    out.stripPolyX[i], out.stripPolyY[i]);
        }
        out.valid = true;
    }

    /** 材料弧长 s 处的投影坐标 φ(s)：卷上圆柱段与垂落段。 */
    public static float screenT(Result r, float s) {
        float full = (float) (2.0 * Math.PI * r.radius);
        if (s <= full) {
            return r.tangentT - r.radius * (float) Math.sin(s / r.radius);
        }
        return r.tangentT + (s - full);
    }

    /**
     * 材料弧长 s 处的卷面嵌入点（投影坐标 t, 高度 z），弧长守恒：
     * 相邻两点的弦长 &lt;= 弧长差且在步长趋零时趋近相等（自测用）。
     */
    public static void surfacePoint(Result r, float s, float[] out2) {
        float full = (float) (2.0 * Math.PI * r.radius);
        if (s <= full) {
            double theta = s / r.radius;
            out2[0] = r.tangentT - r.radius * (float) Math.sin(theta);
            out2[1] = r.radius * (1f - (float) Math.cos(theta));
        } else {
            out2[0] = r.tangentT + (s - full);
            out2[1] = 0f;
        }
    }

    /** 逐条带明暗：正面根部压暗+中段高光；纸背整体压暗；垂落段近卷处更暗。 */
    private static void shadeFor(Result r, float mid, float thetaMid,
                                 boolean isBack, float full, int i) {
        if (!isBack) {
            double dark = 64.0 * Math.pow(1.0 - Math.sin(thetaMid / 2.0), 1.4);
            double light = 50.0 * Math.pow(Math.sin(thetaMid), 1.2);
            r.darkA[i] = clampAlpha(dark);
            r.lightA[i] = clampAlpha(light);
            r.contentA[i] = 255;
        } else if (mid < full) {
            double u = thetaMid - Math.PI;
            r.darkA[i] = clampAlpha(54.0 + 24.0 * Math.sin(u));
            r.lightA[i] = clampAlpha(12.0 * Math.sin(u));
            r.contentA[i] = 165;
        } else {
            double over = mid - full;
            r.darkA[i] = clampAlpha(44.0 + 26.0 * r.radius / (r.radius + over));
            r.lightA[i] = 0;
            r.contentA[i] = 150;
        }
    }

    private static int clampAlpha(double v) {
        if (v < 0) return 0;
        if (v > 255) return 255;
        return (int) (v + 0.5);
    }

    /**
     * 页面矩形 ∩ {tMin &lt;= t &lt;= tMax}（t 为相对折线中点沿法线的坐标），
     * 结果写入 outX/outY（容量 &gt;= MAX_POLY），返回顶点数（&lt;3 表示退化）。
     * 用 Result 的草稿缓冲，两次半平面 Sutherland–Hodgman。
     */
    private static int clipRectByT(Result r, float w, float h, float tMin, float tMax,
                                   float[] outX, float[] outY) {
        float[] cx = r.clipX, cy = r.clipY;
        cx[0] = 0; cy[0] = 0;
        cx[1] = w; cy[1] = 0;
        cx[2] = w; cy[2] = h;
        cx[3] = 0; cy[3] = h;
        int n = clipSide(r, cx, cy, 4, tMin, true);
        if (n < 3) return 0;
        // 第一遍结果在 clipX2/clipY2（clipSide 内部交替缓冲），搬回再裁另一侧
        System.arraycopy(r.clipX2, 0, cx, 0, n);
        System.arraycopy(r.clipY2, 0, cy, 0, n);
        n = clipSide(r, cx, cy, n, tMax, false);
        if (n < 3) return 0;
        System.arraycopy(r.clipX2, 0, outX, 0, n);
        System.arraycopy(r.clipY2, 0, outY, 0, n);
        return n;
    }

    /**
     * 半平面裁剪一遍：keepAbove=true 保留 t &gt;= bound 一侧，否则保留
     * t &lt;= bound 一侧。输入在 (xs, ys)，输出写入 Result 的 clipX2/clipY2。
     */
    private static int clipSide(Result r, float[] xs, float[] ys, int n,
                                float bound, boolean keepAbove) {
        if (Float.isInfinite(bound)) {
            System.arraycopy(xs, 0, r.clipX2, 0, n);
            System.arraycopy(ys, 0, r.clipY2, 0, n);
            return n;
        }
        float[] ox = r.clipX2, oy = r.clipY2;
        int m = 0;
        for (int i = 0; i < n; i++) {
            float curx = xs[i], cury = ys[i];
            float nxtx = xs[(i + 1) % n], nxty = ys[(i + 1) % n];
            float dc = (curx - r.mx) * r.nx + (cury - r.my) * r.ny;
            float dn = (nxtx - r.mx) * r.nx + (nxty - r.my) * r.ny;
            boolean curIn = keepAbove ? dc >= bound - 0.01f : dc <= bound + 0.01f;
            boolean nxtIn = keepAbove ? dn >= bound - 0.01f : dn <= bound + 0.01f;
            if (curIn) { ox[m] = curx; oy[m] = cury; m++; }
            if (curIn != nxtIn) {
                float t = (bound - dc) / (dn - dc);
                ox[m] = curx + (nxtx - curx) * t;
                oy[m] = cury + (nxty - cury) * t;
                m++;
            }
        }
        return m;
    }

    private static double polygonArea(float[] xs, float[] ys, int n) {
        double s = 0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            s += (double) xs[i] * ys[j] - (double) xs[j] * ys[i];
        }
        return s / 2.0;
    }

    private static boolean isFinite(float v) {
        return !Float.isNaN(v) && !Float.isInfinite(v);
    }
}
