package com.taotao.wanxiang.glass;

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
        String base = "app/src/main/java/com/taotao/wanxiang/";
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

        String bar = readStripped(base + "glass/GlassBar.java");
        String panel = readStripped(base + "glass/GlassPanelView.java");
        check("GlassBar 保留统一标杆与圆角裁剪",
                bar.contains("setClipToOutline(true)")
                        && bar.contains("DIALOG_BLUR_RADIUS_DP")
                        && bar.contains("setOutlineProvider"));
        check("GlassPanelView 保留统一标杆与圆角裁剪",
                panel.contains("setClipToOutline(true)")
                        && panel.contains("DIALOG_BLUR_RADIUS_DP")
                        && panel.contains("setOutlineProvider"));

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
