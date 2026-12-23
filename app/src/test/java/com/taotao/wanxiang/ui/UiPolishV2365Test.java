package com.taotao.wanxiang.ui;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class UiPolishV2365Test {

    private static int failures = 0;

    private UiPolishV2365Test() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static String read(String rel) {
        for (String prefix : new String[]{"", "app/", "../", "../../"}) {
            try {
                File f = new File(prefix + rel);
                if (f.isFile()) {
                    return new String(Files.readAllBytes(f.toPath()),
                            StandardCharsets.UTF_8);
                }
            } catch (Exception ignored) {
            }
        }
        return "";
    }

    public static void main(String[] args) {
        String design = read("app/src/main/java/com/taotao/wanxiang/ui/Design.java");
        String widgets = read("app/src/main/java/com/taotao/wanxiang/ui/Widgets.java");
        String home = read("app/src/main/java/com/taotao/wanxiang/ui/HomePage.java");
        String shelf = read("app/src/main/java/com/taotao/wanxiang/ui/BookshelfPage.java");
        String ring = read("app/src/main/java/com/taotao/wanxiang/ui/ProgressRingView.java");
        String cover = read("app/src/main/java/com/taotao/wanxiang/ui/CoverView.java");
        String video = read("app/src/main/java/com/taotao/wanxiang/video/VideoHomePage.java");
        String music = read("app/src/main/java/com/taotao/wanxiang/music/MusicPage.java");
        String mine = read("app/src/main/java/com/taotao/wanxiang/ui/MinePage.java");
        String gradle = read("app/build.gradle");
        String manifest = read("app/src/main/AndroidManifest.xml");
        String readme = read("README.md");
        String changelog = read("CHANGELOG.md");
        check("design tokens", design.contains("CHIP_MIN_HEIGHT = 36")
                && design.contains("BOTTOM_CLEARANCE = 20")
                && design.contains("0.55f, dark ? 0.40f : 0.52f"));
        check("chip unified height", widgets.contains("Design.CHIP_MIN_HEIGHT")
                && shelf.contains("chip.setMinHeight(Dimen.dp(ctx, Design.CHIP_MIN_HEIGHT))"));
        check("home cover ratios", home.contains("coverH * 3 / 4")
                && home.contains("coverH * 2 / 3")
                && home.contains("Design.accentSoft, 44, 24"));
        check("ring visible track", ring.contains("0x55 : 0x40")
                && ring.contains("canvas.drawCircle"));
        check("comic badge only", shelf.contains("badge.setVisibility(comic ? VISIBLE : GONE)")
                && !shelf.contains("badge.setText(comic ?"));
        check("cover placeholder contrast", cover.contains("setShadowLayer"));
        check("video title hierarchy", video.contains("Design.textPrimary, true)")
                && video.contains("setLineSpacing(0f, 1.15f)"));
        check("music header and empty", music.contains("Widgets.headerAction(ctx, Icons.PLUS, \"添加音乐\")")
                && widgets.contains("int badgeSize = Dimen.dp(ctx, 84)"));
        check("mine icon colors", mine.contains("0xFFE07B39")
                && mine.contains("0xFF8B5CF6")
                && mine.contains("Design.ICON_TILE"));
        check("bottom clearance all pages", home.contains("Design.BOTTOM_CLEARANCE")
                && music.contains("Design.BOTTOM_CLEARANCE")
                && video.contains("Design.BOTTOM_CLEARANCE")
                && mine.contains("Design.BOTTOM_CLEARANCE"));
        check("header actions unified", widgets.contains("public static android.widget.ImageView headerAction")
                && home.contains("Widgets.headerAction(ctx, Icons.EDIT")
                && shelf.contains("Widgets.headerAction(ctx, Icons.IMPORT_FILE")
                && video.contains("Widgets.headerAction(ctx, Icons.SEARCH")
                && music.contains("Widgets.headerAction(ctx, Icons.LIST")
                && mine.contains("Design.HEADER_ACTION")
                && design.contains("HEADER_ACTION = 44"));
        check("versionCode 124", gradle.contains("versionCode = 124"));
        check("versionName 2.3.68", gradle.contains("versionName = \"2.3.68\""));
        check("manifest 124 2.3.68", manifest.contains("android:versionCode=\"124\"")
                && manifest.contains("android:versionName=\"2.3.68\""));
        check("readme version", readme.contains("`2.3.68`（versionCode 124）"));
        check("readme recent three", readme.contains("- v2.3.68：")
                && readme.contains("- v2.3.67：")
                && readme.contains("- v2.3.66：")
                && !readme.contains("- v2.3.65："));
        check("changelog version", changelog.contains("## v2.3.67（versionCode 123）"));
        if (failures > 0) {
            System.out.println("UiPolishV2365Test failed=" + failures);
            System.exit(1);
        }
        System.out.println("UiPolishV2365Test failed=0");
    }
}
