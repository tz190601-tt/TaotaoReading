package com.taotao.reading.glass;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;

/**
 * v2.3.14 底栏四角阴影修复结构性回归自测：tao 真机实证四个 Tab 页共用
 * 的底部导航栏（GlassTabBar）圆角外多出四个角阴影。逐层裁决：主犯是
 * GlassTabBar 自身 elevation 10dp 投影（父容器按 outline 在栏身后绘制、
 * 不受子层裁剪约束）；帮凶是本栏未开 clipToOutline、液态层 RenderEffect
 * 模糊向四角的渗色无人兜底裁剪；BlurView（自带 clipToOutline）、
 * LiquidHighlightView（只画圆角路径）、GlassDrawable 高光 drawRect
 * （先 clipPath 圆角再画）均不属实。本测试锁住修复不被回退：
 *
 * <p>① GlassTabBar 无非零 elevation、自身 clipToOutline 已设置；
 * ② 标杆配方常量禁动（0x08 / 36dp / 24dp）；③ GlassBar / GlassPanelView
 * 源码与 v2.3.13 逐字一致（SHA-256 锁定）；④ 子层既有裁剪不被破坏
 * （BlurView clipToOutline、GlassDrawable 先裁后画）。</p>
 */
public final class TabBarCornerV2314Test {

    private static int failures = 0;

    private TabBarCornerV2314Test() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static String readRaw(String rel) {
        try {
            File f = new File(rel);
            if (!f.isFile()) return "";
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static String readStripped(String rel) {
        String raw = readRaw(rel);
        return raw.replaceAll("(?s)/\\*.*?\\*/", " ")
                .replaceAll("(?m)//.*$", " ");
    }

    private static String sha256(String rel) {
        try {
            File f = new File(rel);
            if (!f.isFile()) return "";
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(Files.readAllBytes(f.toPath()));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public static void main(String[] args) {
        String base = "app/src/main/java/com/taotao/reading/";
        String tabBar = readStripped(base + "glass/GlassTabBar.java");
        String helper = readStripped(base + "glass/GlassHelper.java");

        check("GlassTabBar 源码可读", tabBar.length() > 1000);

        // ① 本版修复在位：无非零 elevation + 自身统一裁剪
        check("底栏 elevation 已归零", tabBar.contains("setElevation(0)"));
        check("底栏无旧 10dp 投影", !tabBar.contains("setElevation(dp(10))"));
        check("底栏自身已开 clipToOutline", tabBar.contains("setClipToOutline(true)"));
        check("底栏胶囊 outline 保留（半径=高/2）",
                tabBar.contains("outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),")
                        && tabBar.contains("view.getHeight() / 2f"));

        // ② 标杆配方禁动
        check("标杆衬底 0x08 未动", GlassHelper.DIALOG_MIN_BACKING_ALPHA == 0x08);
        check("标杆模糊 36dp 未动", GlassHelper.DIALOG_BLUR_RADIUS_DP == 36f);
        check("标杆圆角 24dp 未动", GlassHelper.DIALOG_CORNER_RADIUS_DP == 24f);
        check("底栏模糊仍对齐标杆 36dp", tabBar.contains("DIALOG_BLUR_RADIUS_DP"));

        // ③ 菜单栏/弹窗面板零改动（与 v2.3.13 逐字一致，SHA-256 锁定）
        check("GlassBar 与 v2.3.13 逐字一致",
                sha256(base + "glass/GlassBar.java")
                        .equals("338faf0423f2899e169fd7e4dc6a6558896f2a5cad6347f7d0fc125e05bf12a1"));
        check("GlassPanelView 与 v2.3.13 逐字一致",
                sha256(base + "glass/GlassPanelView.java")
                        .equals("c15579137da64890ec40ca9410beea5b1416ee7e2d05f5dea322f51fa90781b4"));

        // ④ 子层既有裁剪不被破坏（逐层裁决的证据点）
        check("BlurView 仍自带 clipToOutline", tabBar.contains("blurView.setClipToOutline(true)"));
        int clipIdx = helper.indexOf("canvas.clipPath(clipPath)");
        int rectIdx = helper.indexOf("canvas.drawRect(bounds.left, bounds.top");
        check("GlassDrawable 高光 drawRect 仍先被圆角 clipPath 裁住",
                clipIdx >= 0 && rectIdx > clipIdx);

        if (failures > 0) {
            System.out.println("TabBarCornerV2314Test: " + failures + " FAIL");
            System.exit(1);
        }
        System.out.println("TabBarCornerV2314Test: ALL OK");
    }
}
