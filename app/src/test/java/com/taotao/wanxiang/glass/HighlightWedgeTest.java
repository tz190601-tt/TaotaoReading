package com.taotao.wanxiang.glass;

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

        check("AGSL 含 wrap 强度项",
                GlassShaders.HIGHLIGHT_AGSL.contains("floorLevel + (1.0 - floorLevel) * pow(abs(d), falloff)"));
        check("AGSL 无原版裸强度项",
                !GlassShaders.HIGHLIGHT_AGSL.contains("float intensity = pow(abs(d), falloff);"));

        double[] oldPanel = scan(760, 540, 81, false);
        check("旧模型面板存在 ≈0 塌陷（根因复现）", oldPanel[0] < 0.02);

        double[] newPanel = scan(760, 540, 81, true);
        check("新模型面板强度下限 ≥0.5", newPanel[0] >= 0.5 - 1e-9);
        check("新模型面板相邻跳变 <0.05（无离散楔边）", newPanel[1] < 0.05);

        double[] oldBar = scan(760, 176, 88, false);
        check("旧模型胶囊存在 ≈0 塌陷（根因复现）", oldBar[0] < 0.02);
        double[] newBar = scan(760, 176, 88, true);
        check("新模型胶囊强度下限 ≥0.5", newBar[0] >= 0.5 - 1e-9);
        check("新模型胶囊相邻跳变 <0.05（无离散楔边）", newBar[1] < 0.05);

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
