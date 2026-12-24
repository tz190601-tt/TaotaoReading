package com.taotao.wanxiang.util;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class TwoPaneV2362Test {

    private static int failures = 0;

    private TwoPaneV2362Test() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static String read(String path) throws Exception {
        String[] prefixes = {"", "app/", "../", "../../"};
        for (String prefix : prefixes) {
            File f = new File(prefix + path);
            if (f.isFile()) {
                return new String(Files.readAllBytes(f.toPath()),
                        StandardCharsets.UTF_8);
            }
        }
        throw new IllegalStateException("missing " + path);
    }

    public static void main(String[] args) throws Exception {
        check("手机竖屏紧凑", AdaptiveLayout.windowClass(360) == 0);
        check("折叠外屏紧凑", AdaptiveLayout.windowClass(412) == 0);
        check("折叠展开中档", AdaptiveLayout.windowClass(673) == 1);
        check("平板竖屏中档", AdaptiveLayout.windowClass(800) == 1);
        check("平板横屏扩展", AdaptiveLayout.windowClass(1280) == 2);
        check("839 不双栏", !AdaptiveLayout.isTwoPane(839));
        check("840 双栏", AdaptiveLayout.isTwoPane(840));
        check("折叠展开不双栏", !AdaptiveLayout.isTwoPane(673));
        check("窄屏详情宽 0", AdaptiveLayout.detailPaneWidthDp(800) == 0);
        check("840 详情宽 320", AdaptiveLayout.detailPaneWidthDp(840) == 320);
        check("1024 详情宽 389",
                AdaptiveLayout.detailPaneWidthDp(1024) == 389);
        check("1280 详情宽封顶 420",
                AdaptiveLayout.detailPaneWidthDp(1280) == 420);
        check("1920 详情宽封顶 420",
                AdaptiveLayout.detailPaneWidthDp(1920) == 420);
        boolean sums = true;
        boolean masterMin = true;
        for (int w = 840; w <= 1920; w += 40) {
            sums &= AdaptiveLayout.detailPaneWidthDp(w)
                    + AdaptiveLayout.masterPaneWidthDp(w) == w;
            masterMin &= AdaptiveLayout.masterPaneWidthDp(w)
                    >= AdaptiveLayout.MASTER_PANE_MIN_DP;
        }
        check("双栏宽度和等于窗口", sums);
        check("主栏不低于下限", masterMin);
        check("px 转 dp", AdaptiveLayout.widthDpFromPx(2520, 2f) == 1260
                && AdaptiveLayout.widthDpFromPx(0, 2f) == 0
                && AdaptiveLayout.widthDpFromPx(100, 0f) == 0);
        check("底栏手机边距", AdaptiveLayout.chromeSideMarginPx(
                360, 640, 18) == 18);
        check("底栏平板居中", AdaptiveLayout.chromeSideMarginPx(
                1280, 640, 18) == 320);
        check("底栏零宽兜底", AdaptiveLayout.chromeSideMarginPx(
                0, 640, 18) == 18);
        check("选择恢复命中", AdaptiveLayout.restoredIndex(
                7L, new long[]{3L, 7L, 9L}) == 1);
        check("选择恢复缺失", AdaptiveLayout.restoredIndex(
                8L, new long[]{3L, 7L}) == -1);
        check("选择恢复空", AdaptiveLayout.restoredIndex(0L, null) == -1);

        String pane = read(
                "src/main/java/com/taotao/wanxiang/ui/PaneLayout.java");
        check("窗格按窗口宽切换", pane.contains("applyWindowWidthPx")
                && pane.contains("AdaptiveLayout.isTwoPane")
                && pane.contains("setOnTwoPaneChanged"));
        String shelf = read(
                "src/main/java/com/taotao/wanxiang/ui/BookshelfPage.java");
        check("书架双栏选中详情", shelf.contains("new PaneLayout")
                && shelf.contains("paneLayout.isTwoPane()")
                && shelf.contains("shelf_pane_book")
                && shelf.contains("restorePaneSelection"));
        String video = read(
                "src/main/java/com/taotao/wanxiang/video/VideoHomePage.java");
        check("影视双栏选中详情", video.contains("new PaneLayout")
                && video.contains("selectVideo")
                && video.contains("video_pane_id")
                && video.contains("loadPaneDetail"));
        String music = read(
                "src/main/java/com/taotao/wanxiang/music/MusicPage.java");
        check("音乐双栏播放窗格", music.contains("new PaneLayout")
                && music.contains("refreshPlayerPane")
                && music.contains("MusicPlayer.toggle"));
        String main = read("src/main/java/com/taotao/wanxiang/MainActivity.java");
        check("主界面大屏底栏限宽", main.contains("applyChromeWidth")
                && main.contains("CHROME_MAX_WIDTH_DP")
                && main.contains("onConfigurationChanged"));
        String manifest = read("src/main/AndroidManifest.xml");
        int foldCount = manifest.split("smallestScreenSize").length - 1;
        check("全部页面折叠不重建", foldCount >= 15
                && manifest.contains("android:resizeableActivity=\"true\""));
        String wide = read(
                "src/main/java/com/taotao/wanxiang/ui/WideContent.java");
        check("详情页大屏限宽", wide.contains("chromeSideMarginPx"));
        String bookDetail = read(
                "src/main/java/com/taotao/wanxiang/ui/BookDetailActivity.java");
        String videoDetail = read(
                "src/main/java/com/taotao/wanxiang/video/VideoDetailActivity.java");
        String player = read(
                "src/main/java/com/taotao/wanxiang/music/MusicPlayerActivity.java");
        check("三详情播放页接限宽", bookDetail.contains("WideContent")
                && videoDetail.contains("WideContent")
                && player.contains("WideContent"));
        String gradle = read("app/build.gradle");
        check("versionCode 128", gradle.contains("versionCode = 128"));
        check("versionName 2.3.72",
                gradle.contains("versionName = \"2.3.72\""));
        check("manifest 128 2.3.72",
                manifest.contains("android:versionCode=\"128\"")
                        && manifest.contains(
                                "android:versionName=\"2.3.72\""));
        String readme = read("../README.md");
        check("readme version",
                readme.contains("`2.3.72`（versionCode 128）"));
        check("readme recent three", readme.contains("- v2.3.72：")
                && readme.contains("- v2.3.71：")
                && readme.contains("- v2.3.70：")
                && !readme.contains("- v2.3.69："));
        String changelog = read("../CHANGELOG.md");
        check("changelog head",
                changelog.contains("## v2.3.67（versionCode 123）"));

        System.out.println("TwoPaneV2362Test failures=" + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }
}
