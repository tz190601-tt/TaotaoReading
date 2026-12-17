package com.taotao.wanxiang.reader;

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

        check("P=C 时 invalid", !compute(w, h, w, h, w, h).valid);
        check("NaN 输入 invalid", !compute(w, h, w, h, Float.NaN, 100f).valid);
        check("零宽 invalid", !compute(0, h, 0, h, 100f, 100f).valid);

        check("纸背 alpha 落在 170–200", CurlMesh.BACK_ALPHA >= 170 && CurlMesh.BACK_ALPHA <= 200);
        check("平铺段 alpha 落在 150–185", CurlMesh.FLAT_ALPHA >= 150 && CurlMesh.FLAT_ALPHA <= 185);
        check("纸背压暗罩极薄（<=0x18）", CurlMesh.BACK_TINT_ALPHA <= 0x18);
        check("纸背灰化比例适中", CurlMesh.BACK_GRAY_RATIO > 0f && CurlMesh.BACK_GRAY_RATIO <= 0.25f);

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

        {
            CurlMesh.Result m = compute(w, h, 0f, 640f, 300f, 640f);
            int j = CurlMesh.ROWS / 2;
            check("回翻左端材料卷起、右端平坦",
                    m.arcS[idx(0, j)] > 0f && m.arcS[idx(CurlMesh.COLS, j)] <= 0f);
        }

        {
            float[] corner = CurlGesture.cornerFor(-1, 1230f, w, h);
            float[] eff = new float[2];
            CurlGesture.effectiveTouch(true, corner[0], corner[1], 300f, 700f, w, h, eff);
            CurlMesh.Result m = compute(w, h, corner[0], corner[1], eff[0], eff[1]);
            check("角部拖动 valid", m.valid);
            check("角部折线斜向", Math.abs(m.dx) < 0.95f);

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

        boolean sweepOk = true;
        float[][] gestures = {
                {w, 640f}, {w, 100f}, {w, 1180f}, {0f, 640f}, {0f, 100f}, {0f, 1180f},
        };
        for (float[] c : gestures) {
            for (float f = 0.08f; f <= 1.15f; f += 0.09f) {
                float px = c[0] + (w / 2f - c[0]) * f + (c[0] < w / 2f ? w * f * 0.6f : -w * f * 0.6f);
                float py = c[1] + (640f - c[1]) * f * 0.5f;
                CurlMesh.Result m = compute(w, h, c[0], c[1], px, py);
                if (!m.valid) continue;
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

    private static boolean chordLe(CurlMesh.Result m, int a, int b, float matDist) {
        double dx = m.verts[a * 2] - m.verts[b * 2];
        double dy = m.verts[a * 2 + 1] - m.verts[b * 2 + 1];
        double dz = m.vertsZ[a] - m.vertsZ[b];
        return Math.sqrt(dx * dx + dy * dy + dz * dz) <= matDist * 1.02 + 0.5;
    }
}
