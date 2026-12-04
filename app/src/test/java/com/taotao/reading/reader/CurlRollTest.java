package com.taotao.reading.reader;

/**
 * CurlRoll 的 JVM 自测（v1.1.0 新增）：圆柱卷曲模型约束——
 * 页角跟手（φ(sMax)=depth）、弧长守恒、条带无缝、正/背判定、
 * 退化位置不发散、进度单调。全部断言通过以 0 退出；任一失败以 1 退出。
 */
public final class CurlRollTest {

    private static int failures = 0;

    private CurlRollTest() {}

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

    private static CurlRoll.Result compute(float w, float h, float cx, float cy, float px, float py) {
        CurlRoll.Result r = new CurlRoll.Result();
        CurlRoll.compute(r, w, h, cx, cy, px, py);
        return r;
    }

    private static boolean allFinite(CurlRoll.Result r) {
        if (!finite(r.mx) || !finite(r.my) || !finite(r.depth) || !finite(r.radius)
                || !finite(r.tangentT) || !finite(r.cornerS) || !finite(r.progress)) return false;
        for (int i = 0; i < r.stripCount; i++) {
            if (!finite(r.s0[i]) || !finite(r.s1[i]) || !finite(r.t0[i]) || !finite(r.t1[i])) return false;
            for (int k = 0; k < r.stripPolyCount[i]; k++) {
                if (!finite(r.stripPolyX[i][k]) || !finite(r.stripPolyY[i][k])) return false;
            }
        }
        return true;
    }

    public static void main(String[] args) {
        float w = 720f, h = 1280f;

        // 1) 退化输入：invalid，不产出 NaN
        check("P=C 时 invalid", !compute(w, h, w, h, w, h).valid);
        check("P 距 C <2px 时 invalid", !compute(w, h, w, h, w - 1f, h - 1f).valid);
        check("NaN 输入 invalid", !compute(w, h, w, h, Float.NaN, 100f).valid);
        check("Inf 输入 invalid", !compute(w, h, w, h, Float.POSITIVE_INFINITY, 100f).valid);
        check("零宽 invalid", !compute(0, h, 0, h, 100f, 100f).valid);
        check("负高 invalid", !compute(w, -5, w, h, 100f, 100f).valid);

        // 2) 页角跟手约束 φ(sMax)=depth：浅拖（二分求解区）到深拖（垂落区）
        boolean follow = true;
        float[] depths = {6f, 20f, 60f, 120f, 200f, 320f, 480f, 700f, 1000f};
        for (float dpt : depths) {
            // 从右下角沿底边左拖，depth 即水平距离一半
            CurlRoll.Result r = compute(w, h, w, h, w - 2f * dpt, h);
            if (!r.valid) { follow = false; break; }
            float proj = CurlRoll.screenT(r, r.cornerS);
            if (Math.abs(proj - r.depth) > 0.75f) follow = false;
            if (Math.abs(r.depth - dpt) > 0.01f) follow = false;
        }
        check("页角投影落回触点（浅拖至深拖）", follow);

        // 3) 弧长守恒：卷面嵌入 (φ(s), z(s)) 相邻采样弦长 <= 弧长差，
        //    且步长 0.5px 时弦长/弧长 > 0.985（趋近相等）。
        //    选未进入垂落区的拖法（cornerS <= 2πr），避开垂落接缝的折点
        {
            CurlRoll.Result r = compute(w, h, w, h, 600f, 1100f);
            check("弧长测试前提 valid 且未垂落",
                    r.valid && r.cornerS <= 2 * Math.PI * r.radius + 0.01f);
            float[] a = new float[2], b = new float[2];
            boolean cons = true;
            float step = 0.5f;
            for (float s = 0; s + step <= r.cornerS; s += step * 7f) {
                CurlRoll.surfacePoint(r, s, a);
                CurlRoll.surfacePoint(r, Math.min(s + step, r.cornerS), b);
                double chord = Math.hypot(b[0] - a[0], b[1] - a[1]);
                if (chord > step + 1e-3) cons = false;
                if (chord < step * 0.985) cons = false;
            }
            check("卷面嵌入弧长守恒（弦长≈弧长且不拉伸）", cons);
        }

        // 4) 条带无缝无重叠：弧长区间首尾相接覆盖 [0, cornerS]，
        //    投影区间共享端点；条带数在 [1, MAX_STRIPS]
        {
            boolean seam = true;
            float[][] drags = {
                    {w, h, 660f, 1200f}, {w, h, 300f, 900f}, {w, h, 40f, 700f},
                    {0, h, 500f, 1000f}, {w, 0, 200f, 300f}, {0, 0, 600f, 1100f},
            };
            for (float[] dg : drags) {
                CurlRoll.Result r = compute(w, h, dg[0], dg[1], dg[2], dg[3]);
                if (!r.valid) { seam = false; break; }
                if (r.stripCount < 1 || r.stripCount > CurlRoll.MAX_STRIPS) seam = false;
                if (Math.abs(r.s0[0]) > 1e-4f) seam = false;
                if (Math.abs(r.s1[r.stripCount - 1] - r.cornerS) > 1e-3f) seam = false;
                for (int i = 0; i < r.stripCount; i++) {
                    if (!(r.s1[i] > r.s0[i])) seam = false;
                    if (i + 1 < r.stripCount) {
                        if (Math.abs(r.s1[i] - r.s0[i + 1]) > 1e-4f) seam = false;
                        if (Math.abs(r.t1[i] - r.t0[i + 1]) > 1e-3f) seam = false;
                    }
                }
            }
            check("条带弧长无缝覆盖且投影首尾相接", seam);
        }

        // 5) 正/背判定：条带正背与逐条复算一致（back ⟺ 条带中点卷角 >= π/2），
        //    正面恒为前缀、纸背恒为后缀（至多一次切换）；首条必为正面；
        //    垂落段（cornerS > 2πr）最后一条必为纸背且内容更透
        {
            boolean faceOk = true;
            float[][] drags = {
                    {w, h, w - 60f, h}, {w, h, 300f, 900f}, {0, h, 500f, 1000f},
                    {w, 0, 200f, 300f}, {w, h, -100f, 400f},
            };
            for (float[] dg : drags) {
                CurlRoll.Result r = compute(w, h, dg[0], dg[1], dg[2], dg[3]);
                if (!r.valid || r.stripCount < 1 || r.back[0]) { faceOk = false; break; }
                boolean seenBack = false;
                for (int i = 0; i < r.stripCount; i++) {
                    float midTheta = ((r.s0[i] + r.s1[i]) / 2f) / r.radius;
                    boolean expectBack = midTheta >= Math.PI / 2.0;
                    if (r.back[i] != expectBack) faceOk = false;
                    if (r.back[i]) seenBack = true;
                    else if (seenBack) faceOk = false; // 纸背后又出现正面 = 切换两次
                    if (r.back[i] && r.contentA[i] >= 255) faceOk = false;
                    if (!r.back[i] && r.contentA[i] != 255) faceOk = false;
                }
                if (r.cornerTheta > Math.PI && !seenBack) faceOk = false;
            }
            check("条带正背判定与卷角一致且只切换一次", faceOk);

            CurlRoll.Result drape = compute(w, h, w, h, -w * 0.3f, h * 0.92f);
            boolean drapeOk = drape.valid && drape.cornerS > 2 * Math.PI * drape.radius;
            int last = drape.stripCount - 1;
            check("垂落区末条为纸背且低不透明度",
                    drapeOk && drape.back[last] && drape.contentA[last] < 255);
        }

        // 6) 四角 + 页中/边缘触点不退化：valid、finite、半径与卷角在合法范围
        {
            boolean ok = true;
            float[][] corners = {{0, 0}, {w, 0}, {0, h}, {w, h}};
            for (float[] c : corners) {
                float[][] ps = {
                        {w / 2f, h / 2f},                       // 页中
                        {c[0] + (w / 2f - c[0]) * 0.3f, c[1]},  // 沿边浅拖
                        {-w * 0.35f, c[1]}, {w * 1.35f, c[1]},   // 钳制范围边缘
                        {c[0], -h * 0.05f}, {c[0], h * 1.05f},
                        {w - c[0], h - c[1]},                   // 对角
                };
                for (float[] p : ps) {
                    CurlRoll.Result r = compute(w, h, c[0], c[1], p[0], p[1]);
                    if (!r.valid) continue; // P 与 C 太近的组合允许 invalid
                    if (!allFinite(r)) ok = false;
                    if (!(r.radius > 0) || r.radius > w * 0.055f + 0.6f) ok = false;
                    if (!(r.cornerTheta > 0)) ok = false;
                    if (r.progress < 0 || r.progress > 1) ok = false;
                    // 条带多边形顶点不出页面（容差 2px）
                    for (int i = 0; i < r.stripCount; i++) {
                        int cnt = r.stripPolyCount[i];
                        if (cnt != 0 && cnt < 3) ok = false;
                        for (int k = 0; k < cnt; k++) {
                            float vx = r.stripPolyX[i][k], vy = r.stripPolyY[i][k];
                            if (vx < -2f || vx > w + 2f || vy < -2f || vy > h + 2f) ok = false;
                        }
                    }
                }
            }
            check("四角/页中/边缘触点几何不退化", ok);
        }

        // 7) 进度端点：刚起拖进度接近 0；拖到对侧角进度接近 1
        {
            CurlRoll.Result tiny = compute(w, h, w, h, w - 4f, h - 3f);
            check("刚起拖进度 <0.02", tiny.valid && tiny.progress < 0.02f);
            // progress = 被卷材料区占比；垂落区切点固定 π·r 后平坦材料区
            // 仍有残余（会被垂落段覆盖显示），故满拖时约 0.85/0.72 而非 1
            CurlRoll.Result full = compute(w, h, w, h, 0f, h);
            check("拖到对侧角进度 >0.65", full.valid && full.progress > 0.65f);
            CurlRoll.Result diag = compute(w, h, w, h, 0f, 0f);
            check("拖到对角进度 >0.6", diag.valid && diag.progress > 0.6f);
        }

        // 8) 进度单调：P 从右下角沿对角线拖向左上，progress 单调不减；
        //    半径随深度单调不减（调度连续）
        {
            float prev = -1f, prevR = -1f;
            boolean mono = true;
            for (int i = 1; i <= 24; i++) {
                float t = i / 24f;
                CurlRoll.Result r = compute(w, h, w, h, w - t * w * 1.05f, h - t * h * 0.4f);
                if (!r.valid) { mono = false; break; }
                if (r.progress < prev - 1e-4f) mono = false;
                if (r.radius < prevR - 1e-4f) mono = false;
                prev = r.progress;
                prevR = r.radius;
            }
            check("对角拖动进度与半径单调不减", mono && prev > 0.35f);
        }

        // 9) 半径调度：r = min(0.42·depth, 0.055·w)
        {
            CurlRoll.Result r = compute(w, h, w, h, w - 200f, h);
            float expect = Math.min(100f * 0.42f, w * 0.055f);
            check("半径调度符合公式", r.valid && Math.abs(r.radius - expect) < 0.6f);
            CurlRoll.Result big = compute(w, h, w, h, -200f, 200f);
            check("深拖半径封顶 0.055w", big.valid && Math.abs(big.radius - w * 0.055f) < 0.6f);
        }

        // 10) 平坦区/材料区多边形互补：面积之和约等于整页
        {
            CurlRoll.Result r = compute(w, h, w, h, 300f, 900f);
            double ra = Math.abs(area(r.regionX, r.regionY, r.regionCount));
            double fa = Math.abs(area(r.flatX, r.flatY, r.flatCount));
            check("材料区+平坦区面积=整页",
                    r.valid && Math.abs(ra + fa - (double) w * h) < w * h * 0.01);
        }

        // 11) 纸背镜像 alpha：卷面纸背 = BACK_ALPHA，垂落段 = HANGING_ALPHA。
        //     v1.1.3 口径 128/110（区间断言 110–150）；v1.1.5 因真机反馈
        //     「纸背字发虚」改为 185/165（渲染台 A/B 选定），区间断言
        //     同步改为 170–200 / 150 起且仍保持垂落 < 卷面纸背。
        {
            check("纸背 alpha 常量在 170–200 区间",
                    CurlRoll.BACK_ALPHA >= 170 && CurlRoll.BACK_ALPHA <= 200
                            && CurlRoll.HANGING_ALPHA >= 150 && CurlRoll.HANGING_ALPHA < CurlRoll.BACK_ALPHA);
            CurlRoll.Result r = compute(w, h, w, h, 300f, 900f);
            boolean backAlphaOk = r.valid;
            boolean sawCylinderBack = false;
            float full = (float) (2 * Math.PI * r.radius);
            for (int i = 0; i < r.stripCount; i++) {
                if (!r.back[i]) continue;
                float mid = (r.s0[i] + r.s1[i]) / 2f;
                if (mid < full) {
                    sawCylinderBack = true;
                    if (r.contentA[i] != CurlRoll.BACK_ALPHA) backAlphaOk = false;
                }
            }
            check("卷面纸背条带 alpha=BACK_ALPHA", backAlphaOk && sawCylinderBack);
            CurlRoll.Result drape = compute(w, h, w, h, -w * 0.3f, h * 0.92f);
            int last = drape.stripCount - 1;
            check("垂落段 alpha=HANGING_ALPHA",
                    drape.valid && drape.back[last]
                            && drape.contentA[last] == CurlRoll.HANGING_ALPHA);
        }

        // 12) v1.1.3 卷径下限与近水平折线：底部起拖浅拖时半径不低于
        //     min(0.02w, 0.85·depth)；竖直上拖（折线近水平、切线横贯整页）
        //     时卷带投影带宽 >= 0.9·r，前缘不退化为零宽直线
        {
            CurlRoll.Result shallow = compute(w, h, w, h, w - 60f, h);
            float floor = Math.min(w * 0.02f, shallow.depth * 0.85f);
            check("浅拖半径达下限", shallow.valid && shallow.radius >= floor - 0.6f
                    && shallow.radius <= w * 0.055f + 0.6f);

            CurlRoll.Result horiz = compute(w, h, w, h, w, h - 260f);
            boolean horizOk = horiz.valid && Math.abs(horiz.dy) < 0.05f; // 折线方向近水平
            float minT = Float.MAX_VALUE;
            for (int i = 0; i < horiz.stripCount; i++) {
                minT = Math.min(minT, Math.min(horiz.t0[i], horiz.t1[i]));
            }
            float bandWidth = horiz.tangentT - minT;
            check("近水平折线卷带带宽>=0.9r", horizOk && bandWidth >= horiz.radius * 0.9f
                    && horiz.radius >= Math.min(w * 0.02f, horiz.depth * 0.85f) - 0.6f);

            // 底部起拖（下角上翻）：保底卷径同样生效且几何不退化
            CurlRoll.Result bottom = compute(w, h, w, h, w - 90f, h - 40f);
            check("下角上翻半径达下限且 finite", bottom.valid && allFinite(bottom)
                    && bottom.radius >= Math.min(w * 0.02f, bottom.depth * 0.85f) - 0.6f);
        }

        // 13) v1.1.4 条带加密与临界角切分：没有任何条带跨越 φ 的临界角
        //     （π/2、π、3π/2、2π 的弧长处），条带内 φ 单调（中点投影落
        //     在端点投影之间）；步长不超过 0.09 rad 口径；垂落段从整圈
        //     临界点起有独立条带（走条带绘制路径，不是整片铺底）
        {
            boolean critOk = true, monoOk = true, stepOk = true;
            float[][] drags = {
                    {w, h, 660f, 1200f}, {w, h, 300f, 900f}, {w, h, 40f, 700f},
                    {0, h, 500f, 1000f}, {w, 0, 200f, 300f}, {w, h, -100f, 400f},
                    {w, h, w, h - 500f},
            };
            for (float[] dg : drags) {
                CurlRoll.Result r = compute(w, h, dg[0], dg[1], dg[2], dg[3]);
                if (!r.valid) { critOk = false; break; }
                float stepMax = Math.max(r.radius * CurlRoll.STRIP_STEP_RAD, 3.0f);
                for (int i = 0; i < r.stripCount; i++) {
                    if (r.s1[i] - r.s0[i] > stepMax + 0.02f) stepOk = false;
                    for (int k = 1; k <= 4; k++) {
                        float crit = (float) (k * Math.PI / 2.0 * r.radius);
                        if (crit > r.s0[i] + 0.01f && crit < r.s1[i] - 0.01f) critOk = false;
                    }
                    float midPhi = CurlRoll.screenT(r, (r.s0[i] + r.s1[i]) / 2f);
                    float lo = Math.min(r.t0[i], r.t1[i]) - 0.02f;
                    float hi = Math.max(r.t0[i], r.t1[i]) + 0.02f;
                    if (midPhi < lo || midPhi > hi) monoOk = false;
                }
            }
            check("条带不跨越临界角（φ 极值点必为条带边界）", critOk);
            check("条带内 φ 单调（中点投影在端点之间）", monoOk);
            check("条带步长 <= 0.09 rad 口径", stepOk);

            CurlRoll.Result drape = compute(w, h, w, h, -w * 0.3f, h * 0.92f);
            float full = (float) (2 * Math.PI * drape.radius);
            boolean hangStart = false, hangDrawn = false;
            for (int i = 0; i < drape.stripCount; i++) {
                if (Math.abs(drape.s0[i] - full) < 0.02f) hangStart = true;
                float mid = (drape.s0[i] + drape.s1[i]) / 2f;
                if (mid > full && drape.back[i]
                        && drape.contentA[i] == CurlRoll.HANGING_ALPHA
                        && drape.stripPolyCount[i] >= 3) hangDrawn = true;
            }
            check("垂落段自整圈临界点起有独立条带", hangStart);
            check("垂落段条带真实绘制（纸背+HANGING_ALPHA+多边形非空）", hangDrawn);
        }

        // 14) v1.1.4 全拖动深度扫掠：多方向、多深度下条带覆盖连续
        //     （无缝、无零 alpha 条带、无退化多边形），卷带区域不存在
        //     未绘制的角度区间
        {
            boolean sweepOk = true;
            float[][] rays = {
                    {w, h, 0f, h},          // 右下角沿底边左拖
                    {w, h, w, 0f},          // 右下角竖直上拖
                    {w, h, 0f, 0f},         // 右下角对角拖
                    {0, h, w, h * 0.3f},    // 左下角斜拖
                    {w, 0, 0f, h * 0.7f},   // 右上角斜拖
            };
            for (float[] ray : rays) {
                for (int stepI = 1; stepI <= 16 && sweepOk; stepI++) {
                    float t = stepI / 16f;
                    float px = ray[0] + (ray[2] - ray[0]) * t;
                    float py = ray[1] + (ray[3] - ray[1]) * t;
                    CurlRoll.Result r = compute(w, h, ray[0], ray[1], px, py);
                    if (!r.valid) { sweepOk = false; break; }
                    if (Math.abs(r.s0[0]) > 1e-4f) sweepOk = false;
                    if (Math.abs(r.s1[r.stripCount - 1] - r.cornerS) > 1e-3f) sweepOk = false;
                    for (int i = 0; i < r.stripCount; i++) {
                        if (r.contentA[i] <= 0) sweepOk = false;
                        int cnt = r.stripPolyCount[i];
                        if (cnt == 1 || cnt == 2) sweepOk = false;
                        if (i + 1 < r.stripCount
                                && Math.abs(r.s1[i] - r.s0[i + 1]) > 1e-4f) sweepOk = false;
                    }
                }
            }
            check("全深度扫掠条带覆盖连续无未绘制区间", sweepOk);
        }

        if (failures > 0) {
            System.out.println("CurlRollTest FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("CurlRollTest PASS");
    }

    private static double area(float[] xs, float[] ys, int n) {
        double s = 0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            s += (double) xs[i] * ys[j] - (double) xs[j] * ys[i];
        }
        return s / 2.0;
    }

}
