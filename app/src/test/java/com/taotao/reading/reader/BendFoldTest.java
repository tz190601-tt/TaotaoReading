package com.taotao.reading.reader;

/**
 * BendFold 无筒弯页模型的 JVM 自测（v1.4.0 新增）：弧长守恒、弯曲角
 * 恒 &lt;=140° 且 &lt;180°、切线连续、跟手约束、单调性、C 角部与
 * D 回翻两路端点行为。全部断言通过以 0 退出；任一失败以 1 退出。
 */
public final class BendFoldTest {

    private static int failures = 0;

    private BendFoldTest() {}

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

    private static BendFold.Result compute(float w, float h, float cx, float cy, float px, float py) {
        CurlRoll.Result roll = new CurlRoll.Result();
        CurlRoll.compute(roll, w, h, cx, cy, px, py);
        BendFold.Result b = new BendFold.Result();
        BendFold.compute(b, roll, w, h);
        return b;
    }

    private static float phiAt(BendFold.Result b, float s) {
        float[] out = new float[2];
        BendFold.surfacePoint(b, s, out);
        return out[0];
    }

    private static float zAt(BendFold.Result b, float s) {
        float[] out = new float[2];
        BendFold.surfacePoint(b, s, out);
        return out[1];
    }

    public static void main(String[] args) {
        float w = 720f, h = 1280f;
        double thetaMaxDeg = Math.toDegrees(BendFold.THETA_MAX);

        // 1) 参数定版：Θ=140°、R 倍率 2.5
        check("弯曲角上限 Θ=140°", Math.abs(thetaMaxDeg - 140.0) < 0.01);
        check("Θ 恒 <180°（结构上永不成圈）", BendFold.THETA_MAX < Math.PI);
        check("弯曲半径倍率=2.5", Math.abs(BendFold.RADIUS_FACTOR - 2.5f) < 1e-6f);

        // 2) 退化输入：invalid
        check("P=C 时 invalid", !compute(w, h, w, h, w, h).valid);
        check("NaN 输入 invalid", !compute(w, h, w, h, Float.NaN, 100f).valid);
        check("base 为 null 时 invalid", new BendFold.Result() != null
                && !computeNullBase());
        check("零宽 invalid", !compute(0, h, 0, h, 100f, 100f).valid);

        // 3) 侧拖中：R/bendS 口径、跟手约束 φ(cornerS)=depth
        CurlRoll.Result roll = new CurlRoll.Result();
        CurlRoll.compute(roll, w, h, w, 640f, 380f, 640f);
        BendFold.Result b = new BendFold.Result();
        BendFold.compute(b, roll, w, h);
        check("侧拖 valid", b.valid);
        check("R = 2.5 × 现行卷径", Math.abs(b.radius - 2.5f * roll.radius) < 0.01f);
        check("bendS = R·Θ", Math.abs(b.bendS - b.radius * (float) BendFold.THETA_MAX) < 0.05f);
        check("跟手约束 φ(cornerS)=depth（误差<0.5px）",
                Math.abs(phiAt(b, b.cornerS) - roll.depth) < 0.5f);
        check("cornerS = tangentT + depth",
                Math.abs(b.cornerS - (b.tangentT + roll.depth)) < 0.01f);
        check("silhouetteT = tangentT - R",
                Math.abs(b.silhouetteT - (b.tangentT - b.radius)) < 0.01f);
        check("轮廓线投影 φ(silhouette 对应 s=R·π/2)=tangentT-R",
                Math.abs(phiAt(b, b.radius * (float) (Math.PI / 2)) - b.silhouetteT) < 0.5f);

        // 4) 弯曲角恒 <=Θ：全弧长扫掠 thetaAt 封顶，且页角弯曲角不越界
        boolean thetaOk = true;
        for (float s = 0f; s <= b.cornerS + 50f; s += 3.7f) {
            if (BendFold.thetaAt(b, s) > (float) BendFold.THETA_MAX + 1e-4f) thetaOk = false;
        }
        check("thetaAt 全程 <= Θ", thetaOk);
        check("页角弯曲角 <= Θ", b.cornerTheta <= (float) BendFold.THETA_MAX + 1e-4f);

        // 5) 弧长守恒：沿 (φ,z) 以细步长累加弦长 ≈ cornerS（弦<=弧，比值 >0.995）
        {
            double chord = 0;
            float prevPhi = phiAt(b, 0f), prevZ = zAt(b, 0f);
            boolean stepOk = true;
            int n = 4000;
            for (int i = 1; i <= n; i++) {
                float s = b.cornerS * i / n;
                float p = phiAt(b, s), z = zAt(b, s);
                double d = Math.hypot(p - prevPhi, z - prevZ);
                if (d > (b.cornerS / n) * 1.001 + 1e-3) stepOk = false;
                chord += d;
                prevPhi = p; prevZ = z;
            }
            double ratio = chord / b.cornerS;
            check("弧长守恒（弦长和/弧长=" + String.format("%.4f", ratio) + "）",
                    ratio > 0.995 && ratio <= 1.0001);
            check("每步弦长 <= 步长（不拉伸）", stepOk);
        }

        // 6) 切线连续：s=bendS 两侧方向向量夹角≈0（位置连续由构造保证）
        {
            float d = 0.5f;
            float p0 = phiAt(b, b.bendS - d), z0 = zAt(b, b.bendS - d);
            float p1 = phiAt(b, b.bendS), z1 = zAt(b, b.bendS);
            float p2 = phiAt(b, b.bendS + d), z2 = zAt(b, b.bendS + d);
            double v1x = p1 - p0, v1z = z1 - z0, v2x = p2 - p1, v2z = z2 - z1;
            double cross = v1x * v2z - v1z * v2x;
            double dot = v1x * v2x + v1z * v2z;
            check("弯曲/平铺分界切线连续（叉积≈0、同向）",
                    Math.abs(cross) < 0.02 && dot > 0);
            // 切点处同样连续（平坦->弯曲）
            float q0 = phiAt(b, -d), w0 = zAt(b, -d);
            float q1 = phiAt(b, 0f), w1 = zAt(b, 0f);
            float q2 = phiAt(b, d), w2 = zAt(b, d);
            double c1x = q1 - q0, c1z = w1 - w0, c2x = q2 - q1, c2z = w2 - w1;
            check("切点切线连续", Math.abs(c1x * c2z - c1z * c2x) < 0.02 && c1x * c2x + c1z * c2z > 0);
        }

        // 7) 平铺段投影压缩率 = -cos(Θ) ≈ 0.766（镜像字可读口径）
        {
            BendFold.Result deep = compute(w, h, w, 640f, -39f, 640f);
            check("深拖 valid 且页角进入平铺段", deep.valid && deep.cornerS > deep.bendS);
            float s1 = deep.bendS + 40f, s2 = deep.bendS + 140f;
            float rate = (phiAt(deep, s2) - phiAt(deep, s1)) / (s2 - s1);
            double expect = -Math.cos(BendFold.THETA_MAX);
            check("平铺段投影压缩率≈-cosΘ（" + String.format("%.3f", rate) + "）",
                    Math.abs(rate - expect) < 0.01);
            // z 随 s 单调不减（纸面只升不降，无回落）
            boolean zOk = true;
            float prevZ = -1f;
            for (float s = 0f; s <= deep.cornerS; s += 5.3f) {
                float z = zAt(deep, s);
                if (z < prevZ - 1e-3f) zOk = false;
                prevZ = z;
            }
            check("z 沿弧长单调不减（无回落段）", zOk);
        }

        // 8) 单调性：侧拖加深时 tangentT 单调不减、progress 单调不减
        {
            boolean monoT = true, monoP = true;
            float prevT = -Float.MAX_VALUE, prevP = -1f;
            for (float px = 640f; px >= -60f; px -= 35f) {
                BendFold.Result m = compute(w, h, w, 640f, px, 640f);
                if (!m.valid) continue;
                if (m.tangentT < prevT - 0.01f) monoT = false;
                if (m.progress < prevP - 0.001f) monoP = false;
                prevT = m.tangentT; prevP = m.progress;
            }
            check("tangentT 随深度单调不减", monoT);
            check("progress 随深度单调不减", monoP && prevP > 0.5f);
        }

        // 9) C 路（下角上翻）：有效、跟手、页角进平铺段、平坦区多边形在切线另一侧
        {
            float[] corner = CurlGesture.cornerFor(-1, 1230f, w, h);
            float[] eff = new float[2];
            CurlGesture.effectiveTouch(true, corner[0], corner[1], 300f, 700f, w, h, eff);
            CurlRoll.Result cr = new CurlRoll.Result();
            CurlRoll.compute(cr, w, h, corner[0], corner[1], eff[0], eff[1]);
            BendFold.Result cb = new BendFold.Result();
            BendFold.compute(cb, cr, w, h);
            check("C 角部 valid", cb.valid);
            check("C 跟手约束 φ(cornerS)=depth", Math.abs(phiAt(cb, cb.cornerS) - cr.depth) < 0.5f);
            check("C 页角弯曲角 <= Θ", cb.cornerTheta <= (float) BendFold.THETA_MAX + 1e-4f);
            check("C 平坦区多边形非空", cb.flatCount >= 3);
            boolean allFinite = true;
            for (float s = 0f; s <= cb.cornerS; s += 7.1f) {
                if (!finite(phiAt(cb, s)) || !finite(zAt(cb, s))) allFinite = false;
            }
            check("C 全程嵌入有限", allFinite);
        }

        // 10) D 路（回翻，C 在左角）：有效、跟手、平坦区在右侧（多边形 x 跨度靠右）
        {
            CurlRoll.Result dr = new CurlRoll.Result();
            CurlRoll.compute(dr, w, h, 0f, 640f, 300f, 640f);
            BendFold.Result db = new BendFold.Result();
            BendFold.compute(db, dr, w, h);
            check("D 回翻 valid", db.valid);
            check("D 跟手约束 φ(cornerS)=depth", Math.abs(phiAt(db, db.cornerS) - dr.depth) < 0.5f);
            float maxFlatX = -1f;
            for (int i = 0; i < db.flatCount; i++) maxFlatX = Math.max(maxFlatX, db.flatX[i]);
            check("D 平坦区延伸到页面右缘", db.flatCount >= 3 && maxFlatX > w - 1f);
            check("D 进度在 (0,1)", db.progress > 0f && db.progress < 1f);
        }

        // 11) 浅拖（depth=20）：页角仍在弯曲区内（cornerS<bendS），无平铺段。
        //     注：更深的「浅拖」（如 depth=80）因 tangentT 本身已达百余 px，
        //     页角弧长会越过 bendS 进入平铺段——那是跟手约束的必然结果，
        //     不是退化；本断言取真正浅拖验证「弯曲区可独立成立」。
        {
            BendFold.Result sh = compute(w, h, w, 640f, 680f, 640f);
            check("浅拖 valid", sh.valid);
            check("浅拖页角在弯曲区内", sh.valid && sh.cornerS < sh.bendS);
            check("浅拖页角未进平铺段", sh.valid && !BendFold.isFlat(sh, sh.cornerS));
            check("浅拖跟手约束 φ(cornerS)=depth",
                    sh.valid && Math.abs(phiAt(sh, sh.cornerS) - 20f) < 0.5f);
        }

        if (failures > 0) {
            System.out.println("FAIL: " + failures + " 个断言失败");
            System.exit(1);
        }
        System.out.println("PASS");
    }

    private static boolean computeNullBase() {
        BendFold.Result b = new BendFold.Result();
        BendFold.compute(b, null, 720f, 1280f);
        return b.valid;
    }
}
