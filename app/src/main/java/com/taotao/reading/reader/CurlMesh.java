package com.taotao.reading.reader;

/**
 * 网格曲面卷页模型（v1.2.0）：无 Android 依赖，可 JVM 自测。
 *
 * <p>取代 v1.1.x 的条带合成（{@link CurlRoll} 的 strip 路径）：条带法把
 * 曲面切成一维条带逐条仿射，固有缺陷是侧视段材料被压成细丝、条带边界
 * 折返压扁、回翻时上一页没有铺平区。本模型把整页位图铺成规则网格，
 * 每个顶点按同一卷曲曲面嵌入三维再投影回屏幕：</p>
 *
 * <ul>
 *   <li>基准系、卷径、切点全部沿用 {@link CurlRoll#compute}（折线 =
 *       卷起角 C 与触点 P 的垂直平分线，弧长守恒、切点二分、页角跟手
 *       约束不变），本类在其结果之上做曲面采样，不另立几何。</li>
 *   <li>顶点 (bx,by) 的材料坐标 t=(X-M)·n、β=(X-M)·d，弧长
 *       s=tangentT-t。s&lt;=0 是未卷平坦区（恒等映射）；s&gt;0 按
 *       {@link CurlRoll#surfacePoint} 嵌入：圆柱段 (φ(s), z(s))，
 *       s&gt;2πr 后为垂落段（z=0、纸背朝上）。曲面沿折线方向（β）
 *       保持、沿法线弯曲，折线任意斜向时角部呈二维弯曲，不再有
 *       条带法「整块平板旋转」的退化。</li>
 *   <li>正反面逐顶点判定（沿用条带模型已在真机验证的口径）：
 *       θ=s/r &lt; π/2 为正面，其后（含绕满一圈前的回落段）与垂落段
 *       均为纸背。绘制层以同一网格分别绘制正面/纸背（纸背的
 *       镜像文字由曲面折返的几何自然产生，不再手工交换条带端点）。</li>
 *   <li>回翻（上一页方向）由绘制层换材料分工实现：被卷材料恒为当前
 *       页（从左角剥离），上一页是底层——随拖动进度，当前页卷起后
 *       让出的区域里上一页以平铺形态展开（铺平区随进度增长），
 *       不再像条带模型那样把上一页材料全塞进一条窄卷带。</li>
 *   <li>遮挡分工（绘制层据此分遍，顺序不可换）：θ∈(3π/2, 2π] 的
 *       回落段与 θ∈[π, 3π/2] 段投影同域、高度恒低（z 由 r 降到 0，
 *       对方由 2r 降到 r），只要它存在对方必然存在——回落段恒被
 *       遮挡，任何一遍都不收它；垂落段在页面平面上（z=0）、会被
 *       卷体压住，必须先于正面/纸背卷面画；纸背卷面（θ∈[π/2,
 *       3π/2]）高度最高、压住同投影域的正面段与垂落段开头，最后画。</li>
 * </ul>
 *
 * <p>不变量（自测覆盖）：曲面映射局部等距（相邻顶点屏幕弦长 &lt;=
 * 材料距离）；沿弧长方向 facing 呈「正面…正面 纸背…纸背」单调分界；
 * 浅拖到深拖扫掠下网格无 NaN、无顶点丢失；角部斜向折线时被卷区不
 * 出现整页宽的水平边界。</p>
 *
 * <p>Result 为可复用结构：{@link #compute} 填充调用方持有的实例，
 * 绘制热路径不产生分配。</p>
 */
public final class CurlMesh {

    /**
     * 网格列数（沿页面宽）：单元约 3.75px。v1.2.0 收尾由 48 两次加密：
     * 卷径下限只有约 40px，48 列时整个卷面投影带仅约 5 列、正/背分界
     * 三角形相对卷面过大，逐片归类在分界处交错且明暗呈明显刻面；
     * 128 列后卷面一周可分到 40+ 个单元，分界误差与刻面都压到亚像素级，
     * 页缘投影边界的台阶降到约 6px。v1.3.0 审查再加密到 192 列：
     * 台阶进一步降到约 3~4px（drawBitmapMesh 规则网格的固有下限，
     * 无法根除，见 AUDIT.md 渲染核查节）；顶点总数 43,425 仍在
     * drawBitmapMesh 的 65,536 上限内，绘制数组全部预分配、无帧内分配。
     */
    public static final int COLS = 192;
    /** 网格行数（沿页面高）：单元约 5.7px，斜向折线时弧长向分辨率由行列共同决定。 */
    public static final int ROWS = 224;
    public static final int VERTS = (COLS + 1) * (ROWS + 1);

    /** 纸背卷面内容不透明度（v1.2.0 沿用 v1.1.5 A/B 定版：185，笔画保深墨色、虚只来自透印）。 */
    public static final int BACK_ALPHA = 185;
    /** 垂落段内容不透明度（v1.1.5 定版 165：大面积平铺段略低，与卷面拉开层次）。 */
    public static final int HANGING_ALPHA = 165;
    /** 纸背压暗罩 alpha（v1.1.5 定版 0x10，极薄）。 */
    public static final int BACK_TINT_ALPHA = 0x10;
    /** 纸背底色向纸影色（暖灰）灰化比例（v1.1.5 定版 0.16）。 */
    public static final float BACK_GRAY_RATIO = 0.16f;

    public static final byte FACE_FRONT = 0;
    public static final byte FACE_BACK = 1;

    public static final class Result {
        public boolean valid;
        /** 基准几何（CurlRoll 结果，本类在其上采样曲面）。 */
        public final CurlRoll.Result roll = new CurlRoll.Result();
        public float mx, my, nx, ny, dx, dy;
        public float depth, radius, tangentT, cornerS, cornerTheta, progress;
        /** 卷轮廓线材料坐标（tangentT - radius）：此线之外（角侧）是底层页让出区。 */
        public float silhouetteT;
        /** 整圈弧长 2π·radius：arcS 超过此值的顶点属垂落段。 */
        public float fullTurnS;
        /** 逐顶点屏幕坐标（行主序：index = j*(COLS+1)+i，i 沿页宽、j 沿页高）。 */
        public final float[] verts = new float[VERTS * 2];
        /** 逐顶点曲面高度 z。 */
        public final float[] vertsZ = new float[VERTS];
        /** 逐顶点弧长 s（&lt;=0 表示未卷平坦区）。 */
        public final float[] arcS = new float[VERTS];
        /** 逐顶点正反：FACE_FRONT / FACE_BACK。 */
        public final byte[] facing = new byte[VERTS];
        /** 逐顶点明暗系数 0..1（1 = 无衰减）：卷面按卷角连续变化，纸背略暗于正面。 */
        public final float[] shade = new float[VERTS];

        private final float[] surf = new float[2];
    }

    private CurlMesh() {}

    /**
     * 计算网格曲面并填充 out（复用其缓冲）。
     * 参数同 {@link CurlRoll#compute}：页面宽高、卷起角、触点。
     */
    public static void compute(Result out, float w, float h,
                               float cx, float cy, float px, float py) {
        out.valid = false;
        CurlRoll.compute(out.roll, w, h, cx, cy, px, py);
        if (!out.roll.valid) return;
        CurlRoll.Result r = out.roll;
        out.mx = r.mx; out.my = r.my;
        out.nx = r.nx; out.ny = r.ny;
        out.dx = r.dx; out.dy = r.dy;
        out.depth = r.depth;
        out.radius = r.radius;
        out.tangentT = r.tangentT;
        out.cornerS = r.cornerS;
        out.cornerTheta = r.cornerTheta;
        out.progress = r.progress;
        out.silhouetteT = r.tangentT - r.radius;
        out.fullTurnS = (float) (2.0 * Math.PI * r.radius);

        float full = out.fullTurnS;
        int idx = 0;
        for (int j = 0; j <= ROWS; j++) {
            float by = h * j / ROWS;
            for (int i = 0; i <= COLS; i++, idx++) {
                float bx = w * i / COLS;
                float relx = bx - r.mx, rely = by - r.my;
                float t = relx * r.nx + rely * r.ny;
                float beta = relx * r.dx + rely * r.dy;
                float s = r.tangentT - t;
                out.arcS[idx] = s;
                if (s <= 0f) {
                    out.verts[idx * 2] = bx;
                    out.verts[idx * 2 + 1] = by;
                    out.vertsZ[idx] = 0f;
                    out.facing[idx] = FACE_FRONT;
                    out.shade[idx] = 1f;
                    continue;
                }
                CurlRoll.surfacePoint(r, s, out.surf);
                float phi = out.surf[0];
                out.verts[idx * 2] = r.mx + phi * r.nx + beta * r.dx;
                out.verts[idx * 2 + 1] = r.my + phi * r.ny + beta * r.dy;
                out.vertsZ[idx] = out.surf[1];
                boolean hanging = s > full;
                double theta = s / r.radius;
                // 与条带模型同一口径（CurlRoll.contentAlpha 的正/背分界）：
                // θ>=π/2 后整段（含回落段与垂落段）都是纸背朝上
                boolean back = hanging || theta >= Math.PI / 2.0;
                out.facing[idx] = back ? FACE_BACK : FACE_FRONT;
                out.shade[idx] = brightness(theta, back, hanging);
            }
        }
        out.valid = true;
    }

    /**
     * 卷面明暗（逐顶点连续，无条带时代的逐带跳变）：
     * 正面在切点处为 1、转到侧面（θ=π/2）降到 0.86；纸背整体略暗，
     * 顶面（θ=π）是纸背最亮处 0.90、两侧 0.80、回落段（θ→2π）
     * 沉入卷影降到 0.70；垂落段恒 0.88（平铺的纸背，比正面平铺略暗）。
     */
    static float brightness(double theta, boolean back, boolean hanging) {
        if (hanging) return 0.88f;
        if (!back) {
            return (float) (0.86 + 0.14 * Math.cos(theta));
        }
        return (float) (0.80 - 0.10 * Math.cos(theta));
    }
}
