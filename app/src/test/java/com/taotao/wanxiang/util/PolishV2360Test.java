package com.taotao.wanxiang.util;

import java.io.File;
import java.io.FileNotFoundException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class PolishV2360Test {

    private static int failures = 0;

    private PolishV2360Test() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static String read(String path) {
        String[] prefixes = {"", "app/", "../", "../../"};
        for (String prefix : prefixes) {
            File f = new File(prefix + path);
            if (f.isFile()) {
                try {
                    return new String(Files.readAllBytes(f.toPath()),
                            StandardCharsets.UTF_8);
                } catch (Exception ignored) {
                }
            }
        }
        return "";
    }

    public static void main(String[] args) {
        check("fail action detail", UiCopy.fail("导入", "文件过大")
                .equals("导入失败：文件过大"));
        check("fail null detail", UiCopy.fail("导入", (String) null)
                .equals("导入失败，请稍后重试"));
        check("fail unknown detail", UiCopy.fail("导出", "未知错误")
                .equals("导出失败，请稍后重试"));
        check("fail no double head", UiCopy.fail("导入", "导入失败：文件过大")
                .equals("导入失败：文件过大"));
        check("fail generic remap", UiCopy.fail("刷新", "操作失败，请稍后重试")
                .equals("刷新失败，请稍后重试"));
        check("fail junk exception cleaned",
                !UiCopy.fail("导入", new RuntimeException(
                        "java.lang.IllegalStateException: boom at x.y.Z(a.java:1)"))
                        .contains("Exception"));
        check("fail file not found", UiCopy.fail("导入",
                new FileNotFoundException("/sdcard/x.json (No such file)"))
                .equals("导入失败：文件不存在或已被移动"));
        check("fail no space", FriendlyError.of(
                new java.io.IOException("write failed: ENOSPC (No space left)"))
                .contains("存储空间不足"));
        check("fail permission", FriendlyError.of(
                new SecurityException("Permission denied"))
                .equals("没有访问权限"));
        check("empty copy", UiCopy.empty("书签").equals("暂无书签"));
        check("no result keyword", UiCopy.noResult(" 活着 ")
                .equals("没有找到「活着」，换个关键词试试"));
        check("no result blank", UiCopy.noResult("  ")
                .equals("没有找到相关内容"));
        check("no result truncates",
                UiCopy.noResult("1234567890123456789012345").contains("…"));

        String[] noRaw = {
            "src/main/java/com/taotao/wanxiang/ui/BookshelfPage.java",
            "src/main/java/com/taotao/wanxiang/ui/MinePage.java",
            "src/main/java/com/taotao/wanxiang/ui/SourcesPage.java",
            "src/main/java/com/taotao/wanxiang/ui/ReplaceRulesActivity.java",
            "src/main/java/com/taotao/wanxiang/video/VideoDetailActivity.java",
            "src/main/java/com/taotao/wanxiang/video/VideoPlayerActivity.java",
            "src/main/java/com/taotao/wanxiang/video/VideoSourcesActivity.java",
            "src/main/java/com/taotao/wanxiang/video/VideoHomePage.java",
            "src/main/java/com/taotao/wanxiang/music/MusicSourcesActivity.java",
            "src/main/java/com/taotao/wanxiang/music/MusicPlaybackService.java",
        };
        for (String path : noRaw) {
            String src = read(path);
            check("no raw getMessage " + path,
                    !src.isEmpty() && !src.contains("e.getMessage()"));
            check("uses UiCopy " + path, src.contains("UiCopy.fail("));
        }
        String videoHome = read(noRaw[7]);
        check("video empty unified", videoHome.contains("暂无可用影视站点")
                && !videoHome.contains("暂无可用站点")
                && videoHome.contains("showEmpty(\"暂无内容\""));
        String home = read("src/main/java/com/taotao/wanxiang/ui/HomePage.java");
        check("home no result keyword", home.contains("UiCopy.noResult(q)"));
        String music = read("src/main/java/com/taotao/wanxiang/music/MusicPage.java");
        check("music no result keyword", music.contains("UiCopy.noResult(query())"));

        String gradle = read("app/build.gradle");
        check("versionCode 124", gradle.contains("versionCode = 124"));
        check("versionName 2.3.68", gradle.contains("versionName = \"2.3.68\""));
        String manifest = read("src/main/AndroidManifest.xml");
        check("manifest 124 2.3.68",
                manifest.contains("android:versionCode=\"124\"")
                        && manifest.contains("android:versionName=\"2.3.68\""));
        String readme = read("../README.md");
        check("readme version", readme.contains("`2.3.68`（versionCode 124）"));
        check("readme recent three", readme.contains("- v2.3.68：")
                && readme.contains("- v2.3.67：")
                && readme.contains("- v2.3.66：")
                && !readme.contains("- v2.3.65："));
        String changelog = read("../CHANGELOG.md");
        check("changelog head", changelog.contains("## v2.3.67（versionCode 123）"));

        System.out.println("PolishV2360Test failures=" + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }
}
