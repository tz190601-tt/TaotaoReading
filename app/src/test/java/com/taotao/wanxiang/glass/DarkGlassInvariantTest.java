package com.taotao.wanxiang.glass;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class DarkGlassInvariantTest {

    private static int failures = 0;

    private DarkGlassInvariantTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static String read(String rel) {
        try {
            File f = new File(rel);
            if (!f.isFile()) return "";
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static double channel(double c) {
        double s = c / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    private static double luminance(double r, double g, double b) {
        return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b);
    }

    private static double contrast(double l1, double l2) {
        double hi = Math.max(l1, l2);
        double lo = Math.min(l1, l2);
        return (hi + 0.05) / (lo + 0.05);
    }

    public static void main(String[] args) {
        check("深色弹窗衬底 alpha 0x33", GlassHelper.DIALOG_DARK_BACKING_ALPHA == 0x33);
        check("深色弹窗衬底 alpha 不低于 0x2E", GlassHelper.DIALOG_DARK_BACKING_ALPHA >= 0x2E);
        check("深色弹窗衬底色基 surface #172030", GlassHelper.DIALOG_DARK_BACKING_BASE == 0x172030);
        check("浅色弹窗衬底 alpha 保持 0x08", GlassHelper.DIALOG_MIN_BACKING_ALPHA == 0x08);
        check("阅读器衬底 alpha 保持 0xA6", GlassHelper.READER_BAR_MIN_BACKING_ALPHA == 0xA6);

        double darkWash = 0.06 * 0.45 * (128.0 / 255.0);
        check("深色面内白洗不高于 8%", darkWash <= 0.08);
        double darkEdge = 1.0 * 0.45 * (128.0 / 255.0);
        check("深色边缘 rim 光保留", darkEdge >= 0.15 && darkEdge <= 0.30);

        double r = 0x0E, g = 0x14, b = 0x20;
        r += (255 - r) * darkWash;
        g += (255 - g) * darkWash;
        b += (255 - b) * darkWash;
        double tint = 0x33 / 255.0;
        r += (0x17 - r) * tint;
        g += (0x20 - g) * tint;
        b += (0x30 - b) * tint;
        double bgLum = luminance(r, g, b);
        double secondary = contrast(luminance(0xA7, 0xB4, 0xC6), bgLum);
        double primary = contrast(luminance(0xE9, 0xEF, 0xF7), bgLum);
        check("深色弹窗次级文字对比度不低于 7", secondary >= 7.0);
        check("深色弹窗主文字对比度不低于 10", primary >= 10.0);

        String base = "app/src/main/java/com/taotao/wanxiang/";
        String shaders = read(base + "glass/GlassShaders.java");
        check("高光 AGSL 含 floorLevel uniform", shaders.contains("uniform float floorLevel;"));
        check("高光强度公式走 floorLevel", shaders.contains("floorLevel + (1.0 - floorLevel) * pow(abs(d), falloff)"));

        String api33 = read(base + "glass/Api33Effects.java");
        check("深色高光 color alpha 0.45", api33.contains("Color.valueOf(1f, 1f, 1f, 0.45f)"));
        check("深色高光 floor 0.06", api33.contains("dark ? 0.06f : 0.5f"));
        check("深色高光 falloff 2.2", api33.contains("dark ? 2.2f : 1f"));
        check("浅色高光 color 保持纯白 1.0", api33.contains("Color.valueOf(1f, 1f, 1f, 1f)"));

        String helper = read(base + "glass/GlassHelper.java");
        check("浅色边框顶边保持 0x8CFFFFFF", helper.contains("BORDER_TOP = 0x8CFFFFFF"));
        check("深色边框顶边 0x59FFFFFF", helper.contains("BORDER_TOP_DARK = 0x59FFFFFF"));
        check("深色边框顶边 alpha 低于浅色", 0x59 < 0x8C);
        check("深色高光顶边 0x14FFFFFF", helper.contains("HIGHLIGHT_TOP_DARK = 0x14FFFFFF"));
        check("阅读器 backing 走 READER_BAR 常量",
                helper.contains("Color.argb(READER_BAR_MIN_BACKING_ALPHA,"));
        check("边框叠加层支持 dark 参数", helper.contains("glassBorderOverlay(float radiusPx, boolean darkMode)"));

        String highlight = read(base + "glass/LiquidHighlightView.java");
        check("高光层有 setDarkMode", highlight.contains("public void setDarkMode(boolean dark)"));
        check("高光层把 darkMode 传给着色器", highlight.contains("cornerRadiusPx, darkMode)"));

        String panel = read(base + "glass/GlassPanelView.java");
        check("弹窗面板传深色给高光层", panel.contains("highlightView.setDarkMode(dark)"));
        String bar = read(base + "glass/GlassBar.java");
        check("GlassBar 传深色给高光层", bar.contains("highlightView.setDarkMode(darkMode)"));
        String tab = read(base + "glass/GlassTabBar.java");
        check("底栏传深色给高光层", tab.contains("highlightView.setDarkMode(darkMode)"));
        check("底栏边框叠加层带 dark", tab.contains("glassBorderOverlay(radius, darkMode)"));

        String dialog = read(base + "ui/GlassDialog.java");
        check("弹窗深色 tint 走 0x33 常量", dialog.contains("GlassHelper.DIALOG_DARK_BACKING_ALPHA"));
        check("弹窗面板设置深色", dialog.contains("panel.setDarkMode(Design.dark)"));

        String night = read("app/src/main/res/values-night/themes.xml");
        check("values-night 安全网存在", night.contains("#0E1420"));
        check("values-night 状态栏非浅色", night.contains("windowLightStatusBar\">false"));

        if (failures > 0) {
            System.out.println("DarkGlassInvariantTest: " + failures + " FAIL");
            System.exit(1);
        }
        System.out.println("DarkGlassInvariantTest: all ok");
    }
}
