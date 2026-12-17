package com.taotao.wanxiang.glass;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

public final class UiUnifyV2312Test {

    private static int failures = 0;

    private UiUnifyV2312Test() {}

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

    private static int countOccurrences(String hay, String needle) {
        int n = 0, i = 0;
        while ((i = hay.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }

    public static void main(String[] args) throws Exception {

        check("标杆模糊 36dp 未动", GlassHelper.DIALOG_BLUR_RADIUS_DP == 36f);
        check("标杆圆角 24dp 未动", GlassHelper.DIALOG_CORNER_RADIUS_DP == 24f);
        check("标杆衬底 0x08 未动", GlassHelper.DIALOG_MIN_BACKING_ALPHA == 0x08);

        Path root = new File("app/src/main/java").toPath();
        List<Path> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(p -> p.toString().endsWith(".java")).forEach(files::add);
        }
        check("扫描到主源码文件", files.size() > 100);
        StringBuilder all = new StringBuilder();
        boolean anyAlert = false, anyPopupWindow = false, anyPopupMenu = false;
        boolean anyRawDialog = false, anySolidSurfaceBar = false;
        for (Path p : files) {
            String raw = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);

            String src = raw.replaceAll("(?s)/\\*.*?\\*/", " ")
                    .replaceAll("(?m)//.*$", " ");
            all.append(src).append('\n');
            if (src.contains("AlertDialog")) anyAlert = true;
            if (src.contains("PopupWindow")) anyPopupWindow = true;
            if (src.contains("PopupMenu")) anyPopupMenu = true;
            if (src.contains("new Dialog(") || src.contains("android.app.Dialog")) anyRawDialog = true;
            if (src.contains("setBackgroundColor(Design.surface)")) anySolidSurfaceBar = true;
        }
        check("全仓无 AlertDialog（弹窗统一走 GlassDialog）", !anyAlert);
        check("全仓无 PopupWindow", !anyPopupWindow);
        check("全仓无 PopupMenu", !anyPopupMenu);
        check("全仓无裸 Dialog 装配", !anyRawDialog);
        check("全仓无 Design.surface 实色整栏填充", !anySolidSurfaceBar);
        check("GlassDialog 为弹窗统一入口（多页调用在位）",
                countOccurrences(all.toString(), "GlassDialog.") >= 30);

        String base = "app/src/main/java/com/taotao/wanxiang/";
        String tabBar = read(base + "glass/GlassTabBar.java");
        check("主页底栏 BlurView 模糊对齐标杆 36dp",
                tabBar.contains("facade.setBlurRadius(GlassHelper.DIALOG_BLUR_RADIUS_DP)"));
        check("主页底栏液态层模糊对齐标杆 36dp",
                tabBar.contains("liquidView.setBlurRadiusPx(GlassHelper.DIALOG_BLUR_RADIUS_DP"));
        String detail = read(base + "ui/BookDetailActivity.java");
        check("详情页顶/底栏均走 createReaderBar 统一入口",
                countOccurrences(detail, "GlassBar.createReaderBar") >= 2);
        check("详情页内容层包 BlurTarget 供玻璃栏采样",
                detail.contains("new BlurTarget(this)"));
        String bar = read(base + "glass/GlassBar.java");
        check("阅读器菜单栏标杆入口未被改动（dialogRecipe 在位）",
                bar.contains("dialogRecipe = true"));

        if (failures > 0) {
            System.out.println("UiUnifyV2312Test: " + failures + " FAIL");
            System.exit(1);
        }
        System.out.println("UiUnifyV2312Test: all ok");
    }
}
