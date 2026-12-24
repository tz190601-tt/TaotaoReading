package com.taotao.wanxiang.ui;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class EmptyStateV2367Test {

    private static int failures = 0;

    private EmptyStateV2367Test() {}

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
        String widgets = read("app/src/main/java/com/taotao/wanxiang/ui/Widgets.java");
        String home = read("app/src/main/java/com/taotao/wanxiang/ui/HomePage.java");
        String shelf = read("app/src/main/java/com/taotao/wanxiang/ui/BookshelfPage.java");
        String video = read("app/src/main/java/com/taotao/wanxiang/video/VideoHomePage.java");
        String music = read("app/src/main/java/com/taotao/wanxiang/music/MusicPage.java");
        String copy = read("app/src/main/java/com/taotao/wanxiang/util/UiCopy.java");
        String gradle = read("app/build.gradle");
        String manifest = read("app/src/main/AndroidManifest.xml");
        check("empty badge fixed 84", widgets.contains("int badgeSize = Dimen.dp(ctx, 84)")
                && widgets.contains("badgeLp.gravity = Gravity.CENTER_HORIZONTAL"));
        check("empty text no match-parent collapse",
                widgets.contains("m.setMaxWidth(Dimen.dp(ctx, 320))")
                && !widgets.substring(widgets.indexOf("public static LinearLayout emptyState"),
                        widgets.indexOf("public static void toast"))
                        .contains("MATCH_PARENT"));
        check("empty action overload", widgets.contains("String actionLabel, View.OnClickListener action")
                && widgets.contains("blp.topMargin = Dimen.dp(ctx, 22)"));
        check("home empty professional", home.contains("\"暂无内容\"")
                && home.contains("这里会汇总你的最近使用")
                && !home.contains("还空着"));
        check("shelf empty professional", shelf.contains("\"书架暂无书籍\"")
                && shelf.contains("或通过书源搜索添加")
                && !shelf.contains("还是空的"));
        check("video empty full width", video.contains("\"暂无可用影视站点\"")
                && video.contains("\"导入影视源后即可浏览与播放\", \"导入影视源\"")
                && video.contains("FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT"));
        check("music empty professional", music.contains("\"暂无音乐\"")
                && music.contains("或导入音乐源后开始聆听")
                && !music.contains("还没有音乐"));
        check("uicopy empty professional", copy.contains("\"暂无\" + (noun"));
        check("versionCode 128", gradle.contains("versionCode = 128"));
        check("versionName 2.3.72", gradle.contains("versionName = \"2.3.72\""));
        check("manifest 128 2.3.72", manifest.contains("android:versionCode=\"128\"")
                && manifest.contains("android:versionName=\"2.3.72\""));
        if (failures > 0) {
            System.out.println("EmptyStateV2367Test failed=" + failures);
            System.exit(1);
        }
        System.out.println("EmptyStateV2367Test failed=0");
    }
}
