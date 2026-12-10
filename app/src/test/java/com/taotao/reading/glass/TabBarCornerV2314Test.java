package com.taotao.reading.glass;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;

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

        check("底栏 elevation 已归零", tabBar.contains("setElevation(0)"));
        check("底栏无旧 10dp 投影", !tabBar.contains("setElevation(dp(10))"));
        check("底栏自身已开 clipToOutline", tabBar.contains("setClipToOutline(true)"));
        check("底栏胶囊 outline 保留（半径=高/2）",
                tabBar.contains("outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),")
                        && tabBar.contains("view.getHeight() / 2f"));

        check("标杆衬底 0x08 未动", GlassHelper.DIALOG_MIN_BACKING_ALPHA == 0x08);
        check("标杆模糊 36dp 未动", GlassHelper.DIALOG_BLUR_RADIUS_DP == 36f);
        check("标杆圆角 24dp 未动", GlassHelper.DIALOG_CORNER_RADIUS_DP == 24f);
        check("底栏模糊仍对齐标杆 36dp", tabBar.contains("DIALOG_BLUR_RADIUS_DP"));

        check("GlassBar 代码与 v2.3.13 一致（v2.3.20 撤注释后基线）",
                sha256(base + "glass/GlassBar.java")
                        .equals("b7487458253304e06ac4b314b01d5c9b91f57a17d4fec13298bc14cfc63a69c1"));
        check("GlassPanelView 代码与 v2.3.13 一致（v2.3.20 撤注释后基线）",
                sha256(base + "glass/GlassPanelView.java")
                        .equals("9303c7856fafa91f9891eb04c00d8b01c4a236d08d3e892ffa415bcc43f89c92"));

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
