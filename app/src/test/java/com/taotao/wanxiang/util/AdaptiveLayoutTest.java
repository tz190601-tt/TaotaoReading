package com.taotao.wanxiang.util;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class AdaptiveLayoutTest {

    private static int failures = 0;

    private AdaptiveLayoutTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(new File(path).toPath()),
                StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        check("书架手机 360dp 3 列",
                AdaptiveLayout.autoFitColumns(360 - 36, 96, 18) == 3);
        check("书架平板竖 800dp 6 列",
                AdaptiveLayout.autoFitColumns(800 - 36, 96, 18) == 6);
        check("书架平板横 1280dp 11 列",
                AdaptiveLayout.autoFitColumns(1280 - 36, 96, 18) == 11);
        check("影视手机 360dp 3 列",
                AdaptiveLayout.autoFitColumns(360 - 36, 96, 12) == 3);
        check("影视平板竖 800dp 7 列",
                AdaptiveLayout.autoFitColumns(800 - 36, 96, 12) == 7);
        check("影视平板横 1280dp 11 列",
                AdaptiveLayout.autoFitColumns(1280 - 36, 96, 12) == 11);
        check("折叠展开 673dp 书架 5 列",
                AdaptiveLayout.autoFitColumns(673 - 36, 96, 18) == 5);
        check("选集手机 360dp 4 列",
                AdaptiveLayout.autoFitColumns(324, 72, 8) == 4);
        check("选集平板 800dp 9 列",
                AdaptiveLayout.autoFitColumns(764, 72, 8) == 9);
        check("极窄至少 1 列", AdaptiveLayout.autoFitColumns(50, 96, 18) == 1);
        check("零宽至少 1 列", AdaptiveLayout.autoFitColumns(0, 96, 18) == 1);

        check("阅读手机不限宽",
                AdaptiveLayout.readerContentWidthPx(360, 20, 640) == 320);
        check("阅读平板竖限宽 640",
                AdaptiveLayout.readerContentWidthPx(800, 20, 640) == 640);
        check("阅读平板横限宽 640",
                AdaptiveLayout.readerContentWidthPx(1280, 20, 640) == 640);
        check("阅读横竖正文宽一致",
                AdaptiveLayout.readerContentWidthPx(800, 20, 640)
                        == AdaptiveLayout.readerContentWidthPx(1280, 20, 640));
        check("阅读正文居中左距",
                AdaptiveLayout.readerContentLeftPx(1280, 640) == 320
                        && AdaptiveLayout.readerContentLeftPx(360, 320) == 20);

        check("底部弹窗手机全宽",
                AdaptiveLayout.sheetWidthPx(360, 560) == 360);
        check("底部弹窗平板限宽 560",
                AdaptiveLayout.sheetWidthPx(1280, 560) == 560);
        check("我的页平板限宽 640",
                AdaptiveLayout.sheetWidthPx(1280, 640) == 640);

        String shelf = read(
                "app/src/main/java/com/taotao/wanxiang/ui/BookshelfPage.java");
        check("书架 AUTO_FIT", shelf.contains("GridView.AUTO_FIT")
                && shelf.contains("AdaptiveLayout.COVER_CELL_DP")
                && !shelf.contains("setNumColumns(3)"));
        String home = read(
                "app/src/main/java/com/taotao/wanxiang/video/VideoHomePage.java");
        check("影视 AUTO_FIT", home.contains("GridView.AUTO_FIT")
                && home.contains("AdaptiveLayout.COVER_CELL_DP")
                && !home.contains("setNumColumns(3)"));
        String episode = read(
                "app/src/main/java/com/taotao/wanxiang/video/EpisodeGridView.java");
        check("选集 AUTO_FIT", episode.contains("GridView.AUTO_FIT")
                && episode.contains("AdaptiveLayout.EPISODE_CELL_DP"));
        String reader = read(
                "app/src/main/java/com/taotao/wanxiang/reader/ReaderView.java");
        check("阅读器限宽三处一致",
                reader.split("READER_MAX_CONTENT_DP").length - 1 >= 3);
        String dialog = read(
                "app/src/main/java/com/taotao/wanxiang/ui/GlassDialog.java");
        check("底部弹窗限宽居中", dialog.contains("SHEET_MAX_WIDTH_DP")
                && dialog.contains("Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL"));
        String manifest = read("app/src/main/AndroidManifest.xml");
        check("MainActivity 转屏不重建", manifest.contains(
                "orientation|screenSize|keyboardHidden|screenLayout|smallestScreenSize"));
        check("TTS queries 声明",
                manifest.contains("android.intent.action.TTS_SERVICE"));
        String readerActivity = read(
                "app/src/main/java/com/taotao/wanxiang/reader/ReaderActivity.java");
        check("GL 表面在模糊录制树外跟随尺寸",
                readerActivity.contains("root.addView(glView")
                        && !readerActivity.contains("blurTarget.addView(glView")
                        && !readerActivity.contains("recreateGlView"));

        if (failures > 0) {
            System.out.println("AdaptiveLayoutTest: " + failures + " failed");
            System.exit(1);
        }
        System.out.println("AdaptiveLayoutTest: all passed");
    }
}
