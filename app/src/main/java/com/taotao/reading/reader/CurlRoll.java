package com.taotao.reading.reader;

/**
 * 圆柱卷曲模型（QQ 阅读式卷页）：无 Android 依赖，可 JVM 自测。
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
 *       t=tangentT。r 随拖动深度连续变化（r=min(0.42·depth, 0.055·w)）：
 *       刚起拖时卷紧贴页角，拖深后卷径变大、松弛自然。</li>
 *   <li>tangentT 由「页角材料卷完后其投影恰落回触点 P」约束确定：
 *       页角弧长 sMax=tangentT+depth，其投影 φ(sMax)=depth。
 *       sMax/r &lt;= 2π 时对 tangentT 二分求解（f(t)=t-r·sin((t+depth)/r)-depth
 *       单调不减）；更深时页角已垂落（见下），tangentT=π·r。</li>
 *   <li>弧长守恒映射：材料点距切点的弧长 s=tangentT-t。s&lt;=2π·r 时卷在
 *       圆柱上，卷角 θ=s/r，投影 φ(s)=tangentT-r·sin(θ)，高度
 *       z=r·(1-cos(θ))；θ&lt;π/2 时纸页正面朝向读者，超过后看到纸背；
 *       s&gt;2π·r 的材料已绕满一圈、垂落在卷的远侧平面上（纸背朝上），
 *       φ(s)=tangentT+(s-2π·r)。</li>
 *   <li>渲染按条带合成：把弧长 [0, sMax] 切成 stripCount 条（v1.1.4：
 *       每条卷角约 0.09 rad，且在投影 φ 的临界角 π/2、π、3π/2、2π 处
 *       强制切分，保证每条条带内 φ 单调——旧版 0.18 rad 等分时跨越
 *       临界角的条带会把整段材料压进近零宽的投影里，文字被横向压扁、
 *       纵向糊成一团），逐条给出材料区间、投影区间、正/纸背、
 *       内容不透明度；条带按 s 升序绘制（后卷的在外层）。</li>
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

    /** 条带上限（缓冲预分配尺寸）。v1.1.4 步长减半后上限同步提高。 */
    public static final int MAX_STRIPS = 256;
    /** 条带目标步长（rad）：v1.1.4 由 0.18 加密到 0.09，减轻卷曲区采样挤压。 */
    public static final float STRIP_STEP_RAD = 0.09f;
    /** 条带步长下限（px，材料弧长）：小半径时避免条带数爆炸。 */
    private static final float STRIP_MIN_STEP_PX = 3.0f;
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
        /** 条带边界弧长（stripCount+1 个，含 0 与 cornerS 及全部临界角切分点）。 */
        public final float[] stripBounds = new float[MAX_STRIPS + 1];
        /** 逐条带：材料弧长区间 [s0, s1] 与其投影区间 [t0, t1]（=φ(s0), φ(s1)）。 */
        public final float[] s0 = new float[MAX_STRIPS];
        public final float[] s1 = new float[MAX_STRIPS];
        public final float[] t0 = new float[MAX_STRIPS];
        public final float[] t1 = new float[MAX_STRIPS];
        /** 逐条带：true = 纸背（卷角过 π/2 或垂落段）。 */
        public final boolean[] back = new boolean[MAX_STRIPS];
        /** 逐条带：内容绘制不透明度 0..255（纸背只留极淡的透印）。 */
        public final int[] contentA = new int[MAX_STRIPS];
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

        // 卷径随深度连续变化：起拖紧、拖深松；上限控制在约 1/18 屏宽，
        // 避免中部拖动时卷成一条厚重圆筒。
        float radius = Math.min(depth * 0.42f, w * 0.055f);
        // v1.1.3 卷径下限：浅拖/底部起拖时公式半径只有几 px，卷带退化成
        // 一条直线灰帘、前缘笔直。下限取 min(2% 屏宽, 0.85·depth)——
        // 保证卷带始终有可辨的弧面宽度，又不破坏刚起拖的跟手约束。
        float radiusFloor = Math.min(w * 0.02f, depth * 0.85f);
        if (radius < radiusFloor) radius = radiusFloor;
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

        // 条带切分（v1.1.4）：每条卷角约 0.09 rad，并在 φ 的临界角
        // （π/2、π、3π/2、2π 的弧长处）强制切分，使每条带内 φ 单调、
        // 仿射采样不再跨越投影极值把材料压扁。条带只负责纹理采样与
        // 几何裁剪，明暗由绘制层使用同一屏幕空间渐变连续覆盖。
        int count = buildStripBounds(out, cornerS, radius);
        out.stripCount = count;
        float full = (float) (2.0 * Math.PI * radius);
        for (int i = 0; i < count; i++) {
            float a = out.stripBounds[i];
            float b = out.stripBounds[i + 1];
            out.s0[i] = a;
            out.s1[i] = b;
            out.t0[i] = screenT(out, a);
            out.t1[i] = screenT(out, b);
            float mid = (a + b) / 2f;
            float thetaMid = mid / radius;
            // 俯视时纸面在转离视线 90° 后翻到背面；若按半圈后的 π 才切
            // 纸背，整段已背离视线的正面仍会被重复绘制，形成大面积假文字。
            boolean isBack = mid >= full || thetaMid >= Math.PI / 2.0;
            out.back[i] = isBack;
            out.contentA[i] = contentAlpha(mid, isBack, full);
            // 材料条带多边形：弧长 [a,b] 对应材料 t ∈ [tangentT-b, tangentT-a]
            out.stripPolyCount[i] = clipRectByT(out, w, h, tangentT - b, tangentT - a,
                    out.stripPolyX[i], out.stripPolyY[i]);
        }
        out.valid = true;
    }

    /**
     * 生成条带边界（v1.1.4）：临界角弧长（π/2、π、3π/2、2π 对应的 s）
     * 把 [0, cornerS] 分成若干段，每段再按目标步长等分，使每条带内
     * φ 单调。写入 out.stripBounds（count+1 个），返回条带数；条数超
     * MAX_STRIPS 时放大步长重试（至多 24 次），最终兜底单条带。
     */
    private static int buildStripBounds(Result out, float cornerS, float radius) {
        float step = Math.max(radius * STRIP_STEP_RAD, STRIP_MIN_STEP_PX);
        for (int attempt = 0; attempt < 24; attempt++) {
            int n = fillStripBounds(out.stripBounds, cornerS, radius, step);
            if (n >= 1) return n;
            step *= 1.3f;
        }
        out.stripBounds[0] = 0f;
        out.stripBounds[1] = cornerS;
        return 1;
    }

    /** 按给定步长填充边界，成功返回条数，超上限返回 -1。 */
    private static int fillStripBounds(float[] bounds, float cornerS, float radius, float step) {
        float[] crit = new float[6];
        int cn = 0;
        crit[cn++] = 0f;
        for (int k = 1; k <= 4; k++) {
            float cs = (float) (k * Math.PI / 2.0 * radius);
            if (cs > 0.001f && cs < cornerS - 0.001f) crit[cn++] = cs;
        }
        crit[cn++] = cornerS;
        int n = 0;
        bounds[0] = 0f;
        for (int j = 0; j + 1 < cn; j++) {
            float a = crit[j], b = crit[j + 1];
            int sub = Math.max(1, (int) Math.ceil((b - a) / step));
            for (int i = 1; i <= sub; i++) {
                if (n + 1 > MAX_STRIPS) return -1;
                n++;
                bounds[n] = (i == sub) ? b : a + (b - a) * i / sub;
            }
        }
        return n;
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

    /**
     * 纸背镜像文字不透明度（v1.1.5）：185。v1.1.3 的 128 让笔画整体
     * 灰化、字发虚（tao 真机反馈 + 渲染台目检）；v1.1.5 改为笔画墨色
     * 保持实、「虚」只来自透印关系——alpha 提高到 185，纸背感改由
     * 镜像 + 纸背底色压灰暖（ReaderView.paperBackColor）+ 压暗罩降到
     * 0x10 来维持。渲染台 A/B 三组（170/185/200）目检选定 185：
     * 墨色深度较 128 提升约三成，且与正面仍有明确区分。
     */
    public static final int BACK_ALPHA = 185;
    /** 垂落段（绕满一圈后垂下的纸背）镜像文字不透明度，略低于卷面纸背。 */
    public static final int HANGING_ALPHA = 165;

    /**
     * 逐条带内容不透明度：正面完整显示；纸背画的是同材料镜像文字
     * （绘制层对纸背条带做镜像仿射），v1.1.1 的 alpha=5 把镜像字基本
     * 抹没、纸背成空白灰面，v1.1.3 恢复到 128，v1.1.5 提高到 185/165
     * 让笔画变实（见 BACK_ALPHA 注释）；垂落段同理。
     */
    static int contentAlpha(float mid, boolean isBack, float full) {
        if (!isBack) {
            return 255;
        }
        return mid < full ? BACK_ALPHA : HANGING_ALPHA;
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
