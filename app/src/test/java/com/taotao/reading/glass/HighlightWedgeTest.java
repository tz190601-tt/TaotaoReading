package com.taotao.reading.glass;

/**
 * 高光着色器「角部黑楔」回归自测（v2.2.4）：
 *
 * <p>真机实证（深色模式）：弹窗右上/左下角、底栏两端盖出现以圆角弧心
 * 为尖点的黑色三角楔。根因是 Kyant DefaultHighlight 原版强度模型
 * {@code pow(abs(dot(grad, 45°光向)), falloff)}：圆角带内的 SDF 梯度沿
 * 弧心射线恒定，梯度与光向垂直的那条射线（右上 -45°、左下 135°）上
 * 强度整段塌为 0，低强度锥面被读成离散黑楔；深色下高光（白、alpha
 * 0.5）是玻璃面的主要可见填充，塌陷处直接露出近黑背景。</p>
 *
 * <p>修法：强度改 wrap lighting {@code 0.5 + 0.5 * pow(abs(d), falloff)}，
 * 强度恒 ∈ [0.5, 1]。本测在 JVM 里按 AGSL 同一数学复算强度场断言：
 * 旧模型确有 ≈0 塌陷（复现根因）、新模型处处 ≥0.5 且相邻像素无离散
 * 跳变；同时断言出货的 AGSL 字符串确实带 wrap 项，防止回滚。</p>
 */
public final class HighlightWedgeTest {

    private static int failures = 0;

    private HighlightWedgeTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    // ---- 与 GlassShaders.ROUNDED_RECT_SDF 同数学（含 v2.2.3 零向量兜底） ----
    private static double[] gradSdRoundedRect(double x, double y, double hw, double hh, double radius) {
        double cx = Math.abs(x) - (hw - radius);
        double cy = Math.abs(y) - (hh - radius);
        if (cx >= 0 || cy >= 0) {
            double mx = Math.max(cx, 0), my = Math.max(cy, 0);
            double len = Math.hypot(mx, my);
            if (len > 0) {
                return new double[]{Math.signum(x) * mx / len, Math.signum(y) * my / len};
            }
            return new double[]{0, 1};
        }
        double gradX = (cy <= cx) ? 1 : 0;
        return new double[]{Math.signum(x) * gradX, Math.signum(y) * (1 - gradX)};
    }

    private static double intensity(double x, double y, double w, double h, double radius, boolean wrapped) {
        double hw = w / 2, hh = h / 2;
        double gradRadius = Math.min(radius * 1.5, Math.min(hw, hh));
        double[] g = gradSdRoundedRect(x, y, hw, hh, gradRadius);
        double n = Math.cos(Math.PI / 4), m = Math.sin(Math.PI / 4);
        double d = g[0] * n + g[1] * m;
        double base = Math.pow(Math.abs(d), 1.0);
        return wrapped ? 0.5 + 0.5 * base : base;
    }

    /** 是否落在某个梯度角心（gradRadius 圆心）的 excl 邻域内：弧心是 SDF
     *  梯度的方向奇点，1~2px 内方向转速极快，属固有点、不计入跳变断言
     *  （真实渲染中只是弧心处几像素的柔和明暗结，不是跨整个角带的楔）。 */
    private static boolean nearCornerCenter(double x, double y, double w, double h,
                                            double radius, double excl) {
        double hw = w / 2, hh = h / 2;
        double gradRadius = Math.min(radius * 1.5, Math.min(hw, hh));
        double ccx = hw - gradRadius, ccy = hh - gradRadius;
        for (double sx : new double[]{-1, 1}) {
            for (double sy : new double[]{-1, 1}) {
                if (Math.hypot(x - sx * ccx, y - sy * ccy) < excl) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 扫描整个圆角面（1px 步进），返回 {min, 相邻最大跳变（排除弧心 9px 邻域）}。 */
    private static double[] scan(double w, double h, double radius, boolean wrapped) {
        double min = Double.MAX_VALUE, maxStep = 0;
        int iw = (int) w, ih = (int) h;
        double[][] field = new double[ih][iw];
        for (int py = 0; py < ih; py++) {
            for (int px = 0; px < iw; px++) {
                double x = px - w / 2 + 0.5, y = py - h / 2 + 0.5;
                double v = intensity(x, y, w, h, radius, wrapped);
                field[py][px] = v;
                if (v < min) min = v;
                if (nearCornerCenter(x, y, w, h, radius, 9)) continue;
                if (px > 0 && !nearCornerCenter(x - 1, y, w, h, radius, 9)) {
                    maxStep = Math.max(maxStep, Math.abs(v - field[py][px - 1]));
                }
                if (py > 0 && !nearCornerCenter(x, y - 1, w, h, radius, 9)) {
                    maxStep = Math.max(maxStep, Math.abs(v - field[py - 1][px]));
                }
            }
        }
        return new double[]{min, maxStep};
    }

    /** 沿右上对角射线（旧模型的零塌陷射线）采样：{min, 最大步进}。 */
    private static double[] scanTrRay(double w, double h, double radius, boolean wrapped) {
        double hw = w / 2, hh = h / 2;
        double gradRadius = Math.min(radius * 1.5, Math.min(hw, hh));
        double ccx = hw - gradRadius, ccy = hh - gradRadius;
        double min = Double.MAX_VALUE, maxStep = 0, prev = -1;
        for (double t = 2; t < gradRadius + radius; t += 0.5) {
            double x = ccx + t * Math.cos(-Math.PI / 4);
            double y = -ccy + t * Math.sin(-Math.PI / 4);
            if (Math.abs(x) > hw || Math.abs(y) > hh) break;
            double v = intensity(x, y, w, h, radius, wrapped);
            min = Math.min(min, v);
            if (prev >= 0) maxStep = Math.max(maxStep, Math.abs(v - prev));
            prev = v;
        }
        return new double[]{min, maxStep};
    }

    public static void main(String[] args) {
        // 1) 出货 AGSL 带 wrap 项（防回滚到原版零塌陷模型）
        check("AGSL 含 wrap 强度项",
                GlassShaders.HIGHLIGHT_AGSL.contains("0.5 + 0.5 * pow(abs(d), falloff)"));
        check("AGSL 无原版裸强度项",
                !GlassShaders.HIGHLIGHT_AGSL.contains("float intensity = pow(abs(d), falloff);"));

        // 2) 弹窗面板尺寸（约 760x540px、圆角 28dp≈81px @2.9x）：旧模型复现塌陷
        double[] oldPanel = scan(760, 540, 81, false);
        check("旧模型面板存在 ≈0 塌陷（根因复现）", oldPanel[0] < 0.02);
        // 3) 新模型：处处有下限、无离散跳变
        double[] newPanel = scan(760, 540, 81, true);
        check("新模型面板强度下限 ≥0.5", newPanel[0] >= 0.5 - 1e-9);
        check("新模型面板相邻跳变 <0.05（无离散楔边）", newPanel[1] < 0.05);

        // 4) 底栏胶囊（约 760x176px、半径=半高）：同上
        double[] oldBar = scan(760, 176, 88, false);
        check("旧模型胶囊存在 ≈0 塌陷（根因复现）", oldBar[0] < 0.02);
        double[] newBar = scan(760, 176, 88, true);
        check("新模型胶囊强度下限 ≥0.5", newBar[0] >= 0.5 - 1e-9);
        check("新模型胶囊相邻跳变 <0.05（无离散楔边）", newBar[1] < 0.05);

        // 5) 旧零塌陷射线本身：旧模型整段 ≈0、新模型恒 0.5 且全程平坦
        double[] oldRay = scanTrRay(760, 540, 81, false);
        check("旧模型右上对角射线整段塌陷", oldRay[0] < 0.02);
        double[] newRay = scanTrRay(760, 540, 81, true);
        check("新模型右上对角射线恒 ≥0.5", newRay[0] >= 0.5 - 1e-9);
        check("新模型右上对角射线无跳变", newRay[1] < 0.01);

        if (failures > 0) {
            System.out.println("HighlightWedgeTest FAILED: " + failures);
            System.exit(1);
        }
        System.out.println("HighlightWedgeTest ALL PASS");
    }
}
