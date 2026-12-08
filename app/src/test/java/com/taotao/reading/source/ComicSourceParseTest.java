package com.taotao.reading.source;

import java.util.List;

/**
 * 漫画书源解析单测（v2.1.0）：bookSourceType 解析（数字/字符串/缺失/
 * 非法）、type=2 判定、搜索结果类型回填口径所依赖的字段，以及图片
 * URL 选项 headers 解析（防盗链透传的前置）。
 */
public final class ComicSourceParseTest {

    private static int failures = 0;

    private ComicSourceParseTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    public static void main(String[] args) {
        // 1. 数字型 bookSourceType=2 → 漫画
        BookSource comic = BookSource.parse(
                "{\"bookSourceUrl\":\"https://mh.example.com\","
                        + "\"bookSourceName\":\"测试漫画源\",\"bookSourceType\":2}");
        check("type2 解析", comic.bookSourceType == 2 && comic.isComic());

        // 2. 字符串型 "2" 同样认
        BookSource comicStr = BookSource.parse(
                "{\"bookSourceUrl\":\"https://mh2.example.com\","
                        + "\"bookSourceName\":\"字符串类型源\",\"bookSourceType\":\"2\"}");
        check("字符串 type2", comicStr.isComic());

        // 3. 缺失/非法/其他类型 → 非漫画
        check("缺失默认文本", !BookSource.parse(
                "{\"bookSourceUrl\":\"https://a.com\",\"bookSourceName\":\"x\"}").isComic());
        check("type0 文本", !BookSource.parse(
                "{\"bookSourceUrl\":\"https://a.com\",\"bookSourceName\":\"x\",\"bookSourceType\":0}").isComic());
        check("type1 音频非漫画", !BookSource.parse(
                "{\"bookSourceUrl\":\"https://a.com\",\"bookSourceName\":\"x\",\"bookSourceType\":1}").isComic());
        check("非法类型回退", !BookSource.parse(
                "{\"bookSourceUrl\":\"https://a.com\",\"bookSourceName\":\"x\",\"bookSourceType\":\"abc\"}").isComic());

        // 4. 数组导入：漫画与文字源混装都保留各自类型
        List<BookSource> arr = BookSource.parseArray(
                "[{\"bookSourceUrl\":\"https://a.com\",\"bookSourceName\":\"文\",\"bookSourceType\":0},"
                        + "{\"bookSourceUrl\":\"https://b.com\",\"bookSourceName\":\"漫\",\"bookSourceType\":2}]");
        check("混装解析", arr.size() == 2 && !arr.get(0).isComic() && arr.get(1).isComic());

        // 5. 图片 URL 选项 headers 解析（防盗链透传前置，加载器与封面共用）
        CharsetDecider.UrlOptions opt = CharsetDecider.parseUrlOptions(
                "https://img.example.com/p1.jpg,{\"headers\":{\"Referer\":\"https://mh.example.com/\","
                        + "\"User-Agent\":\"TestUA\"}}");
        check("选项剥 URL", opt.url.equals("https://img.example.com/p1.jpg"));
        check("选项 Referer", "https://mh.example.com/".equals(opt.headers.get("Referer")));
        check("选项 UA", "TestUA".equals(opt.headers.get("User-Agent")));
        CharsetDecider.UrlOptions plain = CharsetDecider.parseUrlOptions(
                "https://img.example.com/p2.jpg");
        check("无选项原样", plain.url.equals("https://img.example.com/p2.jpg")
                && plain.headers.isEmpty());

        if (failures > 0) {
            System.out.println("ComicSourceParseTest FAILED: " + failures);
            System.exit(1);
        }
        System.out.println("ComicSourceParseTest ALL PASS");
    }
}
