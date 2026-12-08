package com.taotao.reading.source;

import java.util.Arrays;
import java.util.List;

/**
 * ComicPages 单测（v2.1.0）：图片清单互转（join/split）、三种规则产物
 * 形态的 URL 提取（逐行 / img 标签 / JSON 夹带）、相对地址解析、
 * Legado 选项后缀的保留。
 */
public final class ComicPagesTest {

    private static int failures = 0;

    private ComicPagesTest() {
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
        // 1. join/split 往返
        List<String> urls = Arrays.asList(
                "https://img.example.com/p1.jpg",
                "https://img.example.com/p2.jpg",
                "https://img.example.com/p3.jpg");
        String joined = ComicPages.joinImages(urls);
        check("join 逐行", joined.equals(
                "https://img.example.com/p1.jpg\nhttps://img.example.com/p2.jpg\nhttps://img.example.com/p3.jpg"));
        check("split 往返", ComicPages.splitImages(joined).equals(urls));

        // 2. split 剔空行 + 去重保序
        List<String> split = ComicPages.splitImages(
                " https://a.com/1.jpg \n\nhttps://a.com/1.jpg\nhttps://a.com/2.jpg\n");
        check("split 剔空去重", split.equals(Arrays.asList(
                "https://a.com/1.jpg", "https://a.com/2.jpg")));
        check("split null 安全", ComicPages.splitImages(null).isEmpty()
                && ComicPages.splitImages("").isEmpty());
        check("join null 安全", ComicPages.joinImages(null).isEmpty());

        // 3. img 标签形态（含懒加载 data-src 优先于占位 src）
        String html = "<div class=\"pages\">"
                + "<img src=\"https://img.example.com/loading.gif\" data-src=\"https://img.example.com/a.jpg\">"
                + "<img src='https://img.example.com/b.jpg'>"
                + "<img data-original=\"https://img.example.com/c.jpg\" src=\"https://img.example.com/x.gif\">"
                + "</div>";
        List<String> fromHtml = ComicPages.extractUrlsFromText(html, "https://site.example.com/ch/1");
        check("img 提取三张", fromHtml.equals(Arrays.asList(
                "https://img.example.com/a.jpg",
                "https://img.example.com/b.jpg",
                "https://img.example.com/c.jpg")));

        // 4. JSON 夹带形态
        String json = "{\"images\":[\"https://cdn.example.com/1.jpg\",\"https://cdn.example.com/2.jpg\"]}";
        check("JSON 提取", ComicPages.extractUrlsFromText(json, "")
                .equals(Arrays.asList(
                        "https://cdn.example.com/1.jpg", "https://cdn.example.com/2.jpg")));

        // 5. 逐行相对地址形态（无绝对 URL 时按 base 解析）
        String lines = "/img/p1.jpg\n/img/p2.jpg";
        check("逐行相对解析", ComicPages.extractUrlsFromText(
                lines, "https://site.example.com/book/9/chapter/3")
                .equals(Arrays.asList(
                        "https://site.example.com/img/p1.jpg",
                        "https://site.example.com/img/p2.jpg")));

        // 6. resolveUrl 各形态
        check("resolve 绝对", ComicPages.resolveUrl(
                "https://a.com/x", "https://b.com/y.jpg").equals("https://b.com/y.jpg"));
        check("resolve 协议相对", ComicPages.resolveUrl(
                "https://a.com/x", "//cdn.com/y.jpg").equals("https://cdn.com/y.jpg"));
        check("resolve 根相对", ComicPages.resolveUrl(
                "https://a.com/book/1", "/i/y.jpg").equals("https://a.com/i/y.jpg"));
        check("resolve 路径相对", ComicPages.resolveUrl(
                "https://a.com/book/1", "i/y.jpg").equals("https://a.com/book/i/y.jpg"));
        check("resolve 空 base", ComicPages.resolveUrl("", "https://a.com/y.jpg")
                .equals("https://a.com/y.jpg"));
        check("resolve data 透传", ComicPages.resolveUrl(
                "https://a.com", "data:image/png;base64,AAAA").startsWith("data:image"));

        // 7. Legado 选项后缀：解析 URL 部分、后缀原样保留（加载器再解析 headers）
        check("选项后缀保留", ComicPages.resolveUrl("https://a.com/ch/1",
                "/p1.jpg,{\"headers\":{\"Referer\":\"https://a.com/\"}}")
                .equals("https://a.com/p1.jpg,{\"headers\":{\"Referer\":\"https://a.com/\"}}"));

        // 8. 空/无图文本
        check("空文本无图", ComicPages.extractUrlsFromText("", "https://a.com").isEmpty()
                && ComicPages.extractUrlsFromText(null, "https://a.com").isEmpty()
                && ComicPages.extractUrlsFromText("纯文字没有图片", "https://a.com").isEmpty());

        if (failures > 0) {
            System.out.println("ComicPagesTest FAILED: " + failures);
            System.exit(1);
        }
        System.out.println("ComicPagesTest ALL PASS");
    }
}
