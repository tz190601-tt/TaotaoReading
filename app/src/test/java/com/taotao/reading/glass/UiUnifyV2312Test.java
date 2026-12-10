package com.taotao.reading.glass;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * v2.3.12 全 App UI 统一结构性回归自测：tao 要求所有窗口/菜单栏/底栏/
 * 面板保持统一，基准是 tao 2026-12-10 已确认的阅读器菜单栏配方
 * （衬底 0x08、模糊 36dp、圆角 24dp，GlassHelper DIALOG 组常量）。
 *
 * <p>断言分三层：① 标杆常量本身未被改动（菜单栏配方禁动）；
 * ② 全仓扫描无绕过统一入口的窗口装配（系统 AlertDialog/PopupWindow/
 * PopupMenu/裸 Dialog 零命中、实色 Design.surface 整栏填充零命中）；
 * ③ 本轮统一接线在位：主页底栏 GlassTabBar 模糊对齐 36dp（BlurView
 * 与液态两条路径）、书籍详情页顶/底栏走 GlassBar.createReaderBar。</p>
 */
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
        // ① 标杆配方禁动（tao 2026-12-10 确认的阅读器菜单栏配方）
        check("标杆模糊 36dp 未动", GlassHelper.DIALOG_BLUR_RADIUS_DP == 36f);
        check("标杆圆角 24dp 未动", GlassHelper.DIALOG_CORNER_RADIUS_DP == 24f);
        check("标杆衬底 0x08 未动", GlassHelper.DIALOG_MIN_BACKING_ALPHA == 0x08);

        // ② 全仓扫描：无绕过统一入口的窗口/栏装配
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
            // 剥注释后再扫：GlassDialog 文档里提及「不再用系统 AlertDialog」等
            // 历史说明不算装配，扫的是实际代码口径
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

        // ③ 本轮统一接线
        String base = "app/src/main/java/com/taotao/reading/";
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
