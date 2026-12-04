package com.taotao.reading.reader;

/**
 * 网格曲面卷页模型：无 Android 依赖，可 JVM 自测。
 *
 * <p>v1.2.0 起把整页位图铺成规则网格、逐顶点嵌入曲面再投影回屏幕，
 * 取代 v1.1.x 的条带合成。v1.4.0 曲面构成由圆柱整圈卷绕换成
 * {@link BendFold} 无筒弯页（三段式：未翻平坦 → 单段圆弧弯曲
 * Θ&lt;=140° → 已翻平铺），本类职责不变：仍是在 {@link CurlRoll}
 * 基准系之上做网格采样，只是曲面嵌入函数与切点改由 BendFold 提供：</p>
 *
 * <ul>
 *   <li>基准系、卷径沿用 {@link CurlRoll#compute}（折线 = 卷起角 C 与
 *       触点 P 的垂直平分线）；切点 tangentT、页角弧长 cornerS、进度
 *       与平坦/被卷多边形由 {@link BendFold#compute} 按无筒曲面重新
 *       求解（跟手约束 φ(cornerS)=depth 不变）。</li>
 *   <li>顶点 (bx,by) 的材料坐标 t=(X-M)·n、β=(X-M)·d，弧长
 *       s=tangentT-t。s&lt;=0 是未翻平坦区（恒等映射）；s&gt;0 按
 *       {@link BendFold#surfacePoint} 嵌入：弯曲区为单段圆弧，
 *       s&gt;R·Θ 后为与圆弧切线连续的已翻平铺区（纸背朝上、投影
 *       压缩率约 0.77）。曲面沿折线方向（β）保持、沿法线弯曲，
 *       折线任意斜向时角部呈二维弯曲。</li>
 *   <li>正反面逐顶点判定（沿用已在真机验证的口径）：θ=s/R（封顶 Θ）
 *       &lt; π/2 为正面，其后（含平铺区）均为纸背。绘制层以同一网格
 *       分别绘制正面/纸背（纸背的镜像文字由曲面折返的几何自然
 *       产生，不再手工交换条带端点）。</li>
 *   <li>回翻（上一页方向）由绘制层换材料分工实现：被卷材料恒为当前
 *       页（从左角剥离），上一页是底层——随拖动进度，当前页弯起后
 *       让出的区域里上一页以平铺形态展开（铺平区随进度增长）。</li>
 *   <li>遮挡分工（绘制层据此分遍，顺序不可换）：无整圈卷绕后不再
 *       有垂落段与恒被遮挡的回落段；三段画家序为「正面弯曲段 →
 *       纸背弯曲段 → 已翻平铺段」（v1.4.1 定版）。平铺段起点在弧
 *       末端 θ=Θ 处，投影 φB=tangentT−R·sinΘ 落在正面弯曲段投影
 *       [tangentT−R, tangentT] 内部，两段在宽 0.643R 的区间重叠
 *       （并非仅在轮廓线相接——v1.4.0 的旧注释口径已被真机录屏与
 *       审计探针证伪：旧版把平铺段画在最前，正面遍后画盖住它，
 *       同一竖带三层叠印）；平铺段 z 自 R·(1−cosΘ)≈1.766R 起继续
 *       升高、重叠区内恒高于正面段，故 z 最高、必须最后画。纸背
 *       弯曲段居中。ReaderView.drawCurlMesh 的方法注释有完整推导，
 *       CurlPainterOrderTest 钉死重叠区几何事实。</li>
 * </ul>
 *
 * <p>不变量（自测覆盖）：曲面映射局部等距（相邻顶点屏幕弦长 &lt;=
 * 材料距离）；沿弧长方向 facing 呈「正面…正面 纸背…纸背」单调分界；
 * 弯曲角恒 &lt;=140°、无垂落段；浅拖到深拖扫掠下网格无 NaN、无顶点
 * 丢失；角部斜向折线时被卷区不出现整页宽的水平边界。</p>
 *
 * <p>Result 为可复用结构：{@link #compute} 填充调用方持有的实例，
 * 绘制热路径不产生分配。</p>
 */
public final class CurlMesh {

    /**
     * 网格列数（沿页面宽）：单元约 3.75px。沿革：v1.2.0 由 48 加密到
     * 128（卷面分界误差与刻面压到亚像素级、页缘台阶约 6px），v1.3.0
     * 再加密到 192（台阶约 3~4px，drawBitmapMesh 规则网格的固有下限；
     * 顶点总数 43,425 仍在 65,536 上限内）。v1.4.0 保持不变。
     */
    public static final int COLS = 192;
    /** 网格行数（沿页面高）：单元约 5.7px，斜向折线时弧长向分辨率由行列共同决定。 */
    public static final int ROWS = 224;
    public static final int VERTS = (COLS + 1) * (ROWS + 1);

    /** 纸背弯曲段内容不透明度（v1.1.5 A/B 定版 185 沿用至今：笔画保深墨色、虚只来自透印）。 */
    public static final int BACK_ALPHA = 185;
    /** 已翻平铺段内容不透明度（165：大面积平铺段略低，与弯曲段拉开层次；v1.4.0 前为垂落段同值，定版沿用）。 */
    public static final int FLAT_ALPHA = 165;
    /** 纸背压暗罩 alpha（v1.1.5 定版 0x10，极薄）。 */
    public static final int BACK_TINT_ALPHA = 0x10;
    /** 纸背底色向纸影色（暖灰）灰化比例（v1.1.5 定版 0.16）。 */
    public static final float BACK_GRAY_RATIO = 0.16f;

    public static final byte FACE_FRONT = 0;
    public static final byte FACE_BACK = 1;

    public static final class Result {
        public boolean valid;
        /** 基准几何（CurlRoll 结果：基准系与卷径，本类在其上采样曲面）。 */
        public final CurlRoll.Result roll = new CurlRoll.Result();
        /** 无筒弯页几何（切点、弯曲半径、平坦/被卷多边形、进度）。 */
        public final BendFold.Result bend = new BendFold.Result();
        public float mx, my, nx, ny, dx, dy;
        public float depth, radius, tangentT, cornerS, cornerTheta, progress;
        /** 弯曲半径 R = 2.5 × radius（radius 为 CurlRoll 卷径）。 */
        public float bendRadius;
        /** 弯曲区弧长上限 R·Θ：arcS 超过此值的顶点属已翻平铺区。 */
        public float bendS;
        /** 卷轮廓线材料坐标（tangentT - bendRadius）：此线之外（角侧）是底层页让出区。 */
        public float silhouetteT;
        /** 未卷平坦区多边形（页面 ∩ {t >= tangentT}，BendFold 口径），可为 0。 */
        public int flatCount;
        public final float[] flatX = new float[7];
        public final float[] flatY = new float[7];
        /** 逐顶点屏幕坐标（行主序：index = j*(COLS+1)+i，i 沿页宽、j 沿页高）。 */
        public final float[] verts = new float[VERTS * 2];
        /** 逐顶点曲面高度 z。 */
        public final float[] vertsZ = new float[VERTS];
        /** 逐顶点弧长 s（&lt;=0 表示未翻平坦区）。 */
        public final float[] arcS = new float[VERTS];
        /** 逐顶点正反：FACE_FRONT / FACE_BACK。 */
        public final byte[] facing = new byte[VERTS];
        /** 逐顶点明暗系数 0..1（1 = 无衰减）：弯曲区按弯曲角连续变化，纸背略暗于正面，平铺段恒 0.88。 */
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
        BendFold.compute(out.bend, out.roll, w, h);
        if (!out.bend.valid) return;
        CurlRoll.Result r = out.roll;
        BendFold.Result b = out.bend;
        out.mx = r.mx; out.my = r.my;
        out.nx = r.nx; out.ny = r.ny;
        out.dx = r.dx; out.dy = r.dy;
        out.depth = r.depth;
        out.radius = r.radius;
        out.tangentT = b.tangentT;
        out.cornerS = b.cornerS;
        out.cornerTheta = b.cornerTheta;
        out.progress = b.progress;
        out.bendRadius = b.radius;
        out.bendS = b.bendS;
        out.silhouetteT = b.silhouetteT;
        out.flatCount = b.flatCount;
        System.arraycopy(b.flatX, 0, out.flatX, 0, b.flatX.length);
        System.arraycopy(b.flatY, 0, out.flatY, 0, b.flatY.length);

        int idx = 0;
        for (int j = 0; j <= ROWS; j++) {
            float by = h * j / ROWS;
            for (int i = 0; i <= COLS; i++, idx++) {
                float bx = w * i / COLS;
                float relx = bx - r.mx, rely = by - r.my;
                float t = relx * r.nx + rely * r.ny;
                float beta = relx * r.dx + rely * r.dy;
                float s = b.tangentT - t;
                out.arcS[idx] = s;
                if (s <= 0f) {
                    out.verts[idx * 2] = bx;
                    out.verts[idx * 2 + 1] = by;
                    out.vertsZ[idx] = 0f;
                    out.facing[idx] = FACE_FRONT;
                    out.shade[idx] = 1f;
                    continue;
                }
                BendFold.surfacePoint(b, s, out.surf);
                float phi = out.surf[0];
                out.verts[idx * 2] = r.mx + phi * r.nx + beta * r.dx;
                out.verts[idx * 2 + 1] = r.my + phi * r.ny + beta * r.dy;
                out.vertsZ[idx] = out.surf[1];
                boolean flat = BendFold.isFlat(b, s);
                float theta = BendFold.thetaAt(b, s);
                boolean back = flat || theta >= (float) (Math.PI / 2.0);
                out.facing[idx] = back ? FACE_BACK : FACE_FRONT;
                out.shade[idx] = BendFold.brightness(theta, back, flat);
            }
        }
        out.valid = true;
    }
}
