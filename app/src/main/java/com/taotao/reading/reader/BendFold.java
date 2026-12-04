package com.taotao.reading.reader;

/**
 * 无筒弯页模型（v1.4.0）：无 Android 依赖，可 JVM 自测。
 *
 * <p>由来：圆柱模型（{@link CurlRoll} + 旧 {@link CurlMesh}）在侧拖中段时
 * 页角材料卷过整圈、还带一段垂落，屏幕中部出现一根笔直竖立的半透明
 * 卷筒，卷带内文字被圆柱侧视压碎、与纸背镜像字多层重叠成乱码
 * （2026-12-04 tao 真机截图反馈）。真实纸张翻页时大多保持平坦，只有
 * 一道宽而柔和的弯曲，翻过去的部分平铺回页面——本模型据此把曲面
 * 改为三段式：</p>
 *
 * <ul>
 *   <li>未翻平坦区（弧长 s&lt;=0）：恒等映射，与旧模型一致。</li>
 *   <li>弯曲区（0&lt;s&lt;=R·Θ）：单段圆弧，弯曲角 θ=s/R，Θ=140° 为
 *       上限——必须 &gt;90° 纸背才翻出、平铺段才折返压向页面；远低于
 *       180° 则结构上永不成圈、无垂落段。投影
 *       φ(s)=tangentT-R·sin(θ)，高度 z=R·(1-cos(θ))。</li>
 *   <li>已翻平铺区（s&gt;R·Θ）：与圆弧在弯曲区末端切线连续的平面段，
 *       方向角恒为 Θ，投影压缩率 -cos(Θ)≈0.77（镜像字可读），
 *       φ(s)=φ(R·Θ)+(s-R·Θ)·(-cos Θ)，z 同步线性增长。</li>
 * </ul>
 *
 * <p>其余口径与旧模型严格一致（控制变量，只换曲面构成）：</p>
 *
 * <ul>
 *   <li>基准系沿用 {@link CurlRoll#compute}：折线 = 卷起角 C 与触点 P
 *       的垂直平分线，M/n/d/depth/卷径 r 全部透传不改写。</li>
 *   <li>弯曲半径 R=2.5·r（r 为现行卷径公式值，随 depth 连续变化）：
 *       实验口径（离线渲染台 720 宽下 r=39.6 → R=99），大半径使弯曲
 *       柔和、弯带内投影压缩显著低于整圈卷绕。</li>
 *   <li>弧长守恒：嵌入 (φ(s), z(s)) 沿 s 单位速率参数化（圆弧段与
 *       平铺段皆然），材料不拉伸。</li>
 *   <li>跟手约束：tangentT 仍由「页角投影 φ(cornerS)=depth」确定，
 *       cornerS=tangentT+depth；φ 对 tangentT 分段单调不减（平坦段
 *       导数 1、圆弧段 1-cosθ&gt;=0、平铺段 1-cosΘ&gt;0），二分求解。</li>
 *   <li>正/背判定：θ&gt;=π/2 为纸背（圆弧后段与平铺段），与旧口径一致；
 *       平铺段恒为纸背。</li>
 * </ul>
 *
 * <p>不变量（自测覆盖）：弯曲角恒 &lt;=Θ&lt;180°；嵌入弧长守恒；弯曲区
 * 与平铺区在 s=R·Θ 处位置与切线双连续；φ(cornerS)=depth；tangentT
 * 随 depth 单调不减；C 角部斜向与 D 回翻两路端点行为与旧模型同构。</p>
 *
 * <p>Result 为可复用结构：{@link #compute} 填充调用方持有的实例，
 * 绘制热路径不产生分配（多边形裁剪草稿随 Result 复用）。</p>
 */
public final class BendFold {

    /** 弯曲角上限（rad）：140°。 */
    public static final double THETA_MAX = Math.toRadians(140.0);
    /** 弯曲半径相对现行卷径（CurlRoll.radius）的倍数。 */
    public static final float RADIUS_FACTOR = 2.5f;

    /** 多边形顶点上限（矩形经两次半平面裁剪至多 6 点，留余量；与 CurlRoll 同口径）。 */
    private static final int MAX_POLY = 7;

    public static final class Result {
        public boolean valid;
        /** 弯曲半径 R = RADIUS_FACTOR × CurlRoll.radius。 */
        public float radius;
        /** 弯曲区弧长上限 R·Θ：arcS 超过此值的顶点属已翻平铺区。 */
        public float bendS;
        /** 切点线材料坐标（纸面在此离开平面进入弯曲区）。 */
        public float tangentT;
        /** 页角材料的弧长（= tangentT + depth）。 */
        public float cornerS;
        /** 页角弯曲角 = min(cornerS / R, Θ)，恒 &lt;= Θ。 */
        public float cornerTheta;
        /** 卷轮廓线材料坐标（tangentT - R，θ=π/2 处投影最小）：此线之外（角侧）是底层页让出区。 */
        public float silhouetteT;
        /** 卷起进度 0..1：被卷材料区（t &lt; tangentT）面积 / 整页面积。 */
        public float progress;
        /** 被卷材料区多边形（页面 ∩ {t &lt; tangentT}）。 */
        public int regionCount;
        public final float[] regionX = new float[MAX_POLY];
        public final float[] regionY = new float[MAX_POLY];
        /** 未卷平坦区多边形（页面 ∩ {t &gt;= tangentT}），可为 0（整页已卷）。 */
        public int flatCount;
        public final float[] flatX = new float[MAX_POLY];
        public final float[] flatY = new float[MAX_POLY];

        // 基准系（自 CurlRoll.Result 透传，裁剪用）
        private float mx, my, nx, ny;
        // compute 内部裁剪草稿（随 Result 复用，避免热路径分配）
        private final float[] clipX = new float[MAX_POLY + 1];
        private final float[] clipY = new float[MAX_POLY + 1];
        private final float[] clipX2 = new float[MAX_POLY + 1];
        private final float[] clipY2 = new float[MAX_POLY + 1];
    }

    private BendFold() {}

    /**
     * 在 CurlRoll 基准系之上计算无筒弯页几何并填充 out。
     *
     * @param base 已 compute 过的 CurlRoll 结果（提供基准系、depth 与卷径）
     * @param w 页面宽 px，h 页面高 px（多边形裁剪与进度用）
     */
    public static void compute(Result out, CurlRoll.Result base, float w, float h) {
        out.valid = false;
        out.regionCount = 0;
        out.flatCount = 0;
        if (base == null || !base.valid) return;
        if (!(w > 0) || !(h > 0)) return;
        float depth = base.depth;
        float R = RADIUS_FACTOR * base.radius;
        if (!(R > 0f) || Float.isNaN(R)) return;
        out.radius = R;
        out.bendS = R * (float) THETA_MAX;
        out.mx = base.mx; out.my = base.my;
        out.nx = base.nx; out.ny = base.ny;

        // tangentT 二分：f(T) = φ_T(T + depth) - depth，单调不减
        // （区间两端取实验口径 [-depth, 3·depth + bendS + R]，60 次迭代收敛到 float 精度）
        float lo = -depth;
        float hi = 3f * depth + out.bendS + R;
        for (int i = 0; i < 60; i++) {
            float mid = (lo + hi) / 2f;
            if (surfacePhi(mid, R, out.bendS, mid + depth) > depth) hi = mid;
            else lo = mid;
        }
        out.tangentT = (lo + hi) / 2f;
        out.cornerS = out.tangentT + depth;
        out.cornerTheta = (float) Math.min(out.cornerS / R, THETA_MAX);
        out.silhouetteT = out.tangentT - R;

        out.regionCount = clipRectByT(out, w, h, Float.NEGATIVE_INFINITY, out.tangentT,
                out.regionX, out.regionY);
        out.flatCount = clipRectByT(out, w, h, out.tangentT, Float.POSITIVE_INFINITY,
                out.flatX, out.flatY);
        double pageArea = (double) w * h;
        out.progress = (float) Math.max(0.0, Math.min(1.0,
                Math.abs(polygonArea(out.regionX, out.regionY, out.regionCount)) / pageArea));
        out.valid = true;
    }

    /** 嵌入投影 φ：给定 tangentT 与弧长 s 的投影材料坐标（弧长守恒见 surfacePoint）。 */
    private static float surfacePhi(float tangentT, float R, float bendS, float s) {
        if (s <= bendS) {
            return tangentT - R * (float) Math.sin(s / R);
        }
        float phiB = tangentT - R * (float) Math.sin(THETA_MAX);
        return phiB + (s - bendS) * (float) (-Math.cos(THETA_MAX));
    }

    /**
     * 材料弧长 s 处的曲面嵌入点（投影坐标 t, 高度 z）写入 out2：
     * s&lt;=0 为平坦区（φ=tangentT+s 即恒等、z=0）；弯曲区为圆弧；
     * 平铺区与圆弧切线连续。三段在分界处位置与一阶导数均连续，
     * 且 (φ,z) 沿 s 的弧长微元恒为 1（弧长守恒，自测覆盖）。
     */
    public static void surfacePoint(Result r, float s, float[] out2) {
        if (s <= 0f) {
            // 平坦区恒等映射：投影即材料坐标 t = tangentT - s
            out2[0] = r.tangentT - s;
            out2[1] = 0f;
            return;
        }
        if (s <= r.bendS) {
            double th = s / r.radius;
            out2[0] = r.tangentT - r.radius * (float) Math.sin(th);
            out2[1] = r.radius * (1f - (float) Math.cos(th));
            return;
        }
        float phiB = r.tangentT - r.radius * (float) Math.sin(THETA_MAX);
        float zB = r.radius * (1f - (float) Math.cos(THETA_MAX));
        float rest = s - r.bendS;
        out2[0] = phiB + rest * (float) (-Math.cos(THETA_MAX));
        out2[1] = zB + rest * (float) Math.sin(THETA_MAX);
    }

    /** 顶点弯曲角 θ = min(s/R, Θ)：恒 &lt;= Θ &lt; π，结构上永不成圈。 */
    public static float thetaAt(Result r, float s) {
        if (s <= 0f) return 0f;
        return (float) Math.min(s / r.radius, THETA_MAX);
    }

    /** 是否已翻平铺区顶点（s 超过弯曲区弧长）。 */
    public static boolean isFlat(Result r, float s) {
        return s > r.bendS;
    }

    /**
     * 卷面明暗（逐顶点连续，与旧网格模型同函数族、同取值口径）：
     * 正面在切点处为 1、转到侧面（θ=π/2）降到 0.86；纸背整体略暗，
     * 顶面（θ=π）是纸背最亮处 0.90、两侧 0.80；平铺段恒 0.88
     * （平铺的纸背，比正面平铺略暗，与弯曲区末端 θ=Θ 处约 0.877
     * 衔接连续，避免平铺段亮度跳变显得浮空）。
     */
    static float brightness(float theta, boolean back, boolean flat) {
        if (flat) return 0.88f;
        if (!back) {
            return (float) (0.86 + 0.14 * Math.cos(theta));
        }
        return (float) (0.80 - 0.10 * Math.cos(theta));
    }

    // ---- 页面矩形 ∩ 半平面裁剪（与 CurlRoll 同算法、同容差口径） ----

    private static int clipRectByT(Result r, float w, float h, float tMin, float tMax,
                                   float[] outX, float[] outY) {
        float[] cx = r.clipX, cy = r.clipY;
        cx[0] = 0; cy[0] = 0;
        cx[1] = w; cy[1] = 0;
        cx[2] = w; cy[2] = h;
        cx[3] = 0; cy[3] = h;
        int n = clipSide(r, cx, cy, 4, tMin, true);
        if (n < 3) return 0;
        System.arraycopy(r.clipX2, 0, cx, 0, n);
        System.arraycopy(r.clipY2, 0, cy, 0, n);
        n = clipSide(r, cx, cy, n, tMax, false);
        if (n < 3) return 0;
        System.arraycopy(r.clipX2, 0, outX, 0, n);
        System.arraycopy(r.clipY2, 0, outY, 0, n);
        return n;
    }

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
}
