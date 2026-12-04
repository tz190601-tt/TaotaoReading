package com.taotao.reading.reader;

/**
 * CurlMesh 的 JVM 自测（v1.2.0 新增，v1.4.0 随无筒弯页改写相关断言）：
 * 网格曲面模型约束——弧长守恒、相邻顶点连续无撕裂、正反分界单调、
 * 回翻铺平区随进度增长、角部斜向折线无整页宽平板区、多手势扫掠
 * 不发散。v1.4.0 曲面换成 BendFold 三段式后，原「垂落段」断言改为
 * 「已翻平铺段」口径（s&gt;bendS、恒纸背、z&gt;0、弯曲角封顶 140°），
 * 原「与 CurlRoll 切点一致」断言改为 BendFold 跟手约束——改写理由
 * 见各断言处注释。全部断言通过以 0 退出；任一失败以 1 退出。
 */
public final class CurlMeshTest {

    private static int failures = 0;

    private CurlMeshTest() {}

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

    private static CurlMesh.Result compute(float w, float h, float cx, float cy, float px, float py) {
        CurlMesh.Result m = new CurlMesh.Result();
        CurlMesh.compute(m, w, h, cx, cy, px, py);
        return m;
    }

    private static int idx(int i, int j) {
        return j * (CurlMesh.COLS + 1) + i;
    }

    public static void main(String[] args) {
        float w = 720f, h = 1280f;

        // 1) 退化输入：invalid
        check("P=C 时 invalid", !compute(w, h, w, h, w, h).valid);
        check("NaN 输入 invalid", !compute(w, h, w, h, Float.NaN, 100f).valid);
        check("零宽 invalid", !compute(0, h, 0, h, 100f, 100f).valid);

        // 2) 纸背参数口径（v1.1.5 A/B 定版在网格模型沿用）
        check("纸背 alpha 落在 170–200", CurlMesh.BACK_ALPHA >= 170 && CurlMesh.BACK_ALPHA <= 200);
        check("平铺段 alpha 落在 150–185", CurlMesh.FLAT_ALPHA >= 150 && CurlMesh.FLAT_ALPHA <= 185);
        check("纸背压暗罩极薄（<=0x18）", CurlMesh.BACK_TINT_ALPHA <= 0x18);
        check("纸背灰化比例适中", CurlMesh.BACK_GRAY_RATIO > 0f && CurlMesh.BACK_GRAY_RATIO <= 0.25f);

        // 3) 侧拖浅：全顶点有限、平坦区恒等、明暗/正反取值合法
        CurlMesh.Result a = compute(w, h, w, 640f, 380f, 640f);
        check("侧拖浅 valid", a.valid);
        boolean finiteOk = a.valid, flatOk = a.valid, rangeOk = a.valid;
        for (int j = 0; j <= CurlMesh.ROWS; j++) {
            for (int i = 0; i <= CurlMesh.COLS; i++) {
                int id = idx(i, j);
                float sx = a.verts[id * 2], sy = a.verts[id * 2 + 1];
                if (!finite(sx) || !finite(sy) || !finite(a.vertsZ[id])) finiteOk = false;
                if (a.shade[id] < 0f || a.shade[id] > 1f) rangeOk = false;
                if (a.facing[id] != CurlMesh.FACE_FRONT && a.facing[id] != CurlMesh.FACE_BACK) rangeOk = false;
                if (a.arcS[id] <= 0f) {
                    float bx = w * i / CurlMesh.COLS, by = h * j / CurlMesh.ROWS;
                    if (Math.abs(sx - bx) > 0.01f || Math.abs(sy - by) > 0.01f) flatOk = false;
                    if (a.facing[id] != CurlMesh.FACE_FRONT) flatOk = false;
                }
            }
        }
        check("侧拖浅全顶点有限", finiteOk);
        check("平坦区顶点恒等映射且为正面", flatOk);
        check("shade/facing 取值合法", rangeOk);

        // 4) 弧长守恒：中行（by=640）累加三维弦长 ≈ 采样到的弧长跨度
        //    （弦长 <= 弧长，网格足够细时比值应 >0.97；采样跨度应覆盖
        //    cornerS 至多差一个单元）
        {
            int j = CurlMesh.ROWS / 2;
            double chord = 0;
            int prev = -1;
            float minS = Float.MAX_VALUE, maxS = -Float.MAX_VALUE;
            for (int i = 0; i <= CurlMesh.COLS; i++) {
                int id = idx(i, j);
                if (a.arcS[id] <= 0f) continue;
                minS = Math.min(minS, a.arcS[id]);
                maxS = Math.max(maxS, a.arcS[id]);
                if (prev >= 0) {
                    double dx = a.verts[id * 2] - a.verts[prev * 2];
                    double dy = a.verts[id * 2 + 1] - a.verts[prev * 2 + 1];
                    double dz = a.vertsZ[id] - a.vertsZ[prev];
                    chord += Math.sqrt(dx * dx + dy * dy + dz * dz);
                }
                prev = id;
            }
            double ratio = chord / (maxS - minS);
            check("弧长守恒（弦长和/采样弧长=" + String.format("%.3f", ratio) + "）",
                    ratio > 0.97 && ratio <= 1.001);
            check("中行采样覆盖至页角弧长（差<1 单元）",
                    maxS >= a.cornerS - (w / CurlMesh.COLS) - 0.01f);
        }

        // 5) 相邻顶点无撕裂：屏幕（含 z）距离 <= 材料距离（等距映射的弦长界）
        boolean lipOk = true;
        float cellW = w / CurlMesh.COLS, cellH = h / CurlMesh.ROWS;
        for (int j = 0; j <= CurlMesh.ROWS && lipOk; j++) {
            for (int i = 0; i <= CurlMesh.COLS && lipOk; i++) {
                int id = idx(i, j);
                if (i < CurlMesh.COLS && !chordLe(a, id, idx(i + 1, j), cellW)) lipOk = false;
                if (j < CurlMesh.ROWS && !chordLe(a, id, idx(i, j + 1), cellH)) lipOk = false;
            }
        }
        check("相邻顶点弦长 <= 材料距离（无撕裂）", lipOk);

        // 6) 正反分界单调：中行沿 s 递增（C 在右时 i 递增即 s 递增），
        //    facing 至多一次 正面->纸背
        {
            int j = CurlMesh.ROWS / 2;
            int transitions = 0;
            int prevFace = -1;
            for (int i = 0; i <= CurlMesh.COLS; i++) {
                int id = idx(i, j);
                if (a.arcS[id] <= 0f) continue;
                int f = a.facing[id];
                if (prevFace == CurlMesh.FACE_FRONT && f == CurlMesh.FACE_BACK) transitions++;
                if (prevFace == CurlMesh.FACE_BACK && f == CurlMesh.FACE_FRONT) transitions += 100;
                prevFace = f;
            }
            check("正反分界单调（仅一次正面->纸背）", transitions == 1);
        }

        // 7) 侧拖深：已翻平铺段存在（s>bendS、恒纸背、z>0 且 shade 恒定档），
        //    且全网格弯曲角封顶 Θ（无整圈卷绕、无垂落段）。
        //    v1.4.0 改写：圆柱模型的垂落段（s>2πr、z=0）在无筒模型中
        //    结构上不存在，对应物是切线连续的平铺段（z 随弧长继续升高）。
        CurlMesh.Result b = compute(w, h, w, 640f, -39f, 640f);
        boolean segFlatOk = false, segPropOk = true, thetaCapOk = b.valid;
        for (int id = 0; id < CurlMesh.VERTS; id++) {
            if (BendFold.thetaAt(b.bend, Math.max(b.arcS[id], 0f))
                    > (float) BendFold.THETA_MAX + 1e-4f) thetaCapOk = false;
            if (b.arcS[id] > b.bendS) {
                segFlatOk = true;
                if (b.facing[id] != CurlMesh.FACE_BACK) segPropOk = false;
                if (b.vertsZ[id] <= 0.01f) segPropOk = false;
                if (Math.abs(b.shade[id] - 0.88f) > 0.001f) segPropOk = false;
            }
        }
        check("侧拖深出现已翻平铺段", b.valid && segFlatOk);
        check("平铺段恒纸背、z>0、shade 恒定 0.88", segPropOk);
        check("全网格弯曲角 <= 140°（无整圈卷绕）", thetaCapOk);

        // 8) 回翻铺平区：C 在左角、P 右移，轮廓线（底层让出区左界）
        //    随拖动单调右移——上一页平铺展开的面积随进度增长
        {
            float prevSil = -1f;
            boolean growOk = true;
            float[] ps = {120f, 260f, 420f, 580f};
            for (float px : ps) {
                CurlMesh.Result m = compute(w, h, 0f, 640f, px, 640f);
                if (!m.valid) { growOk = false; break; }
                float silX = m.mx + m.silhouetteT * m.nx;
                if (silX <= prevSil) growOk = false;
                prevSil = silX;
            }
            check("回翻轮廓线随拖动单调右移（铺平区增长）", growOk && prevSil > w * 0.5f);
        }

        // 9) 回翻时被卷材料（当前页）在左侧、平坦区在右侧：
        //    中行最左顶点已被卷起（s>0），最右顶点仍平坦（s<=0）
        {
            CurlMesh.Result m = compute(w, h, 0f, 640f, 300f, 640f);
            int j = CurlMesh.ROWS / 2;
            check("回翻左端材料卷起、右端平坦",
                    m.arcS[idx(0, j)] > 0f && m.arcS[idx(CurlMesh.COLS, j)] <= 0f);
        }

        // 10) 角部上翻：折线斜向（|d.x|<0.95）、每行被弯顶点不占满整行
        //     （无整页宽平板边界）、平铺区投影不横贯全页。
        //     v1.4.0 改写：原判据的「垂落段」换成同位置的「已翻平铺段」
        //     （s>bendS），判据目的不变——防角部拖动退化成整页宽平板。
        {
            float[] corner = CurlGesture.cornerFor(-1, 1230f, w, h);
            float[] eff = new float[2];
            CurlGesture.effectiveTouch(true, corner[0], corner[1], 300f, 700f, w, h, eff);
            CurlMesh.Result m = compute(w, h, corner[0], corner[1], eff[0], eff[1]);
            check("角部拖动 valid", m.valid);
            check("角部折线斜向", Math.abs(m.dx) < 0.95f);
            // 「整块平板」的判据是平铺段成整页宽平铺：任何一行不得全是平铺顶点
            boolean rowOk = true;
            for (int j = 0; j <= CurlMesh.ROWS; j++) {
                int flat = 0;
                for (int i = 0; i <= CurlMesh.COLS; i++) {
                    if (m.arcS[idx(i, j)] > m.bendS) flat++;
                }
                if (flat == CurlMesh.COLS + 1) rowOk = false;
            }
            check("角部无整行全平铺（无整页宽平板区）", rowOk);
            float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
            boolean hasFlat = false;
            for (int id = 0; id < CurlMesh.VERTS; id++) {
                if (m.arcS[id] > m.bendS) {
                    hasFlat = true;
                    minX = Math.min(minX, m.verts[id * 2]);
                    maxX = Math.max(maxX, m.verts[id * 2]);
                }
            }
            check("角部深拖出现平铺段", hasFlat);
            check("角部平铺段投影不横贯全页", hasFlat && (maxX - minX) < w * 0.995f);
        }

        // 11) 多手势扫掠：四角/中部、两方向、浅到深，全程有限且 valid
        boolean sweepOk = true;
        float[][] gestures = {
                {w, 640f}, {w, 100f}, {w, 1180f}, {0f, 640f}, {0f, 100f}, {0f, 1180f},
        };
        for (float[] c : gestures) {
            for (float f = 0.08f; f <= 1.15f; f += 0.09f) {
                float px = c[0] + (w / 2f - c[0]) * f + (c[0] < w / 2f ? w * f * 0.6f : -w * f * 0.6f);
                float py = c[1] + (640f - c[1]) * f * 0.5f;
                CurlMesh.Result m = compute(w, h, c[0], c[1], px, py);
                if (!m.valid) continue; // P≈C 的极浅拖允许 invalid
                for (int id = 0; id < CurlMesh.VERTS; id++) {
                    if (!finite(m.verts[id * 2]) || !finite(m.verts[id * 2 + 1])
                            || !finite(m.vertsZ[id]) || !finite(m.shade[id])) {
                        sweepOk = false;
                        break;
                    }
                }
            }
        }
        check("多手势扫掠无 NaN/Inf", sweepOk);

        // 12) 基准系透传与新切点口径：基准系/卷径仍与 CurlRoll 逐项一致；
        //     切点与进度自 v1.4.0 起由 BendFold 按无筒曲面重新求解（不再
        //     与圆柱切点一致），改为验 BendFold 跟手约束与进度定义域。
        {
            CurlRoll.Result r = new CurlRoll.Result();
            CurlRoll.compute(r, w, h, w, 640f, 380f, 640f);
            check("基准系/卷径与 CurlRoll 一致",
                    Math.abs(a.radius - r.radius) < 0.001f
                            && Math.abs(a.mx - r.mx) < 0.001f
                            && Math.abs(a.nx - r.nx) < 0.001f
                            && Math.abs(a.depth - r.depth) < 0.001f);
            float[] sp = new float[2];
            BendFold.surfacePoint(a.bend, a.cornerS, sp);
            check("切点满足 BendFold 跟手约束 φ(cornerS)=depth",
                    Math.abs(sp[0] - a.depth) < 0.5f);
            check("进度 = BendFold 进度且在 (0,1)",
                    Math.abs(a.progress - a.bend.progress) < 0.001f
                            && a.progress > 0f && a.progress < 1f);
            check("弯曲半径 = 2.5 × 卷径",
                    Math.abs(a.bendRadius - BendFold.RADIUS_FACTOR * a.radius) < 0.01f);
        }

        if (failures > 0) {
            System.out.println("FAIL: " + failures + " 个断言失败");
            System.exit(1);
        }
        System.out.println("PASS");
    }

    /** 相邻顶点三维弦长 <= 材料距离（带数值宽容）。 */
    private static boolean chordLe(CurlMesh.Result m, int a, int b, float matDist) {
        double dx = m.verts[a * 2] - m.verts[b * 2];
        double dy = m.verts[a * 2 + 1] - m.verts[b * 2 + 1];
        double dz = m.vertsZ[a] - m.vertsZ[b];
        return Math.sqrt(dx * dx + dy * dy + dz * dz) <= matDist * 1.02 + 0.5;
    }
}
