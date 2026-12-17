package com.taotao.wanxiang.glass;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class DialogCaptureFallbackV2313Test {

    private static int failures = 0;

    private DialogCaptureFallbackV2313Test() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static String readStripped(String rel) {
        try {
            File f = new File(rel);
            if (!f.isFile()) return "";
            String raw = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            return raw.replaceAll("(?s)/\\*.*?\\*/", " ")
                    .replaceAll("(?m)//.*$", " ");
        } catch (Exception e) {
            return "";
        }
    }

    public static void main(String[] args) {

        check("标杆衬底 0x08 未动", GlassHelper.DIALOG_MIN_BACKING_ALPHA == 0x08);
        check("标杆模糊 36dp 未动", GlassHelper.DIALOG_BLUR_RADIUS_DP == 36f);
        check("标杆圆角 24dp 未动", GlassHelper.DIALOG_CORNER_RADIUS_DP == 24f);

        String base = "app/src/main/java/com/taotao/wanxiang/";
        String panel = readStripped(base + "glass/GlassPanelView.java");
        String dialog = readStripped(base + "ui/GlassDialog.java");
        String liquid = readStripped(base + "glass/LiquidGlassView.java");
        String bar = readStripped(base + "glass/GlassBar.java");

        check("GlassPanelView 源码可读", panel.length() > 1000);
        check("GlassDialog 源码可读", dialog.length() > 1000);

        check("面板有整窗快照请求", panel.contains("requestWindowSnapshot"));
        check("面板走 PixelCopy", panel.contains("PixelCopy.request"));
        check("面板有快照像素健康检查", panel.contains("bitmapHasContent"));
        check("面板有兜底衬底层", panel.contains("backingView") && panel.contains("backingDrawable"));
        check("面板有兜底色入口", panel.contains("setFallbackBacking"));
        check("面板捕获证实后撤兜底", panel.contains("captureProven ? 0x00000000 : fallbackBackingColor"));
        check("面板叠加高光描边", panel.contains("glassBorderOverlay"));
        check("面板有 elevation 投影", panel.contains("setElevation"));
        check("面板把快照交给捕获层", panel.contains("setBackdropBitmap"));
        check("面板低版本捕获层也有位图模式", panel.contains("backdropBitmap"));

        check("弹窗 tint 仍走标杆衬底常量", dialog.contains("DIALOG_MIN_BACKING_ALPHA"));
        check("弹窗传入兜底衬底色", dialog.contains("setFallbackBacking"));
        int snapIdx = dialog.indexOf("requestWindowSnapshot");
        int addScrimIdx = dialog.indexOf("addView(scrim");
        check("快照请求在浮层加入 DecorView 之前", snapIdx >= 0 && addScrimIdx > snapIdx);

        check("液态层有位图模式", liquid.contains("setBackdropBitmap") && liquid.contains("isBitmapMode"));
        check("菜单栏未接位图模式（零改动）", !bar.contains("setBackdropBitmap"));
        check("菜单栏仍走 createReaderBar 标杆入口", bar.contains("createReaderBar"));

        if (failures > 0) {
            System.out.println("DialogCaptureFallbackV2313Test: " + failures + " FAIL");
            System.exit(1);
        }
        System.out.println("DialogCaptureFallbackV2313Test: ALL PASS");
    }
}
