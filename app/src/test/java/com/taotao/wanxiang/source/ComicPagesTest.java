package com.taotao.wanxiang.source;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

        List<String> urls = Arrays.asList(
                "https://img.example.com/p1.jpg",
                "https://img.example.com/p2.jpg",
                "https://img.example.com/p3.jpg");
        String joined = ComicPages.joinImages(urls);
        check("join 逐行", joined.equals(
                "https://img.example.com/p1.jpg\nhttps://img.example.com/p2.jpg\nhttps://img.example.com/p3.jpg"));
        check("split 往返", ComicPages.splitImages(joined).equals(urls));

        List<String> split = ComicPages.splitImages(
                " https://a.com/1.jpg \n\nhttps://a.com/1.jpg\nhttps://a.com/2.jpg\n");
        check("split 剔空去重", split.equals(Arrays.asList(
                "https://a.com/1.jpg", "https://a.com/2.jpg")));
        check("split null 安全", ComicPages.splitImages(null).isEmpty()
                && ComicPages.splitImages("").isEmpty());
        check("join null 安全", ComicPages.joinImages(null).isEmpty());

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

        String json = "{\"images\":[\"https://cdn.example.com/1.jpg\",\"https://cdn.example.com/2.jpg\"]}";
        check("JSON 提取", ComicPages.extractUrlsFromText(json, "")
                .equals(Arrays.asList(
                        "https://cdn.example.com/1.jpg", "https://cdn.example.com/2.jpg")));

        String lines = "/img/p1.jpg\n/img/p2.jpg";
        check("逐行相对解析", ComicPages.extractUrlsFromText(
                lines, "https://site.example.com/book/9/chapter/3")
                .equals(Arrays.asList(
                        "https://site.example.com/img/p1.jpg",
                        "https://site.example.com/img/p2.jpg")));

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

        check("选项后缀保留", ComicPages.resolveUrl("https://a.com/ch/1",
                "/p1.jpg,{\"headers\":{\"Referer\":\"https://a.com/\"}}")
                .equals("https://a.com/p1.jpg,{\"headers\":{\"Referer\":\"https://a.com/\"}}"));

        check("空文本无图", ComicPages.extractUrlsFromText("", "https://a.com").isEmpty()
                && ComicPages.extractUrlsFromText(null, "https://a.com").isEmpty()
                && ComicPages.extractUrlsFromText("纯文字没有图片", "https://a.com").isEmpty());

        Map<String, String> srcH = new LinkedHashMap<>();
        srcH.put("User-Agent", "UA-X");
        String w1 = ComicPages.withRequestHeaders(
                "https://cdn.com/p/1.jpg", "https://a.com/ch/1", srcH);
        CharsetDecider.UrlOptions o1 = CharsetDecider.parseUrlOptions(w1);
        check("补头 URL 本体不变", o1.url.equals("https://cdn.com/p/1.jpg"));
        check("补头 Referer=章节页",
                "https://a.com/ch/1".equals(o1.headers.get("Referer")));
        check("补头 带书源 UA", "UA-X".equals(o1.headers.get("User-Agent")));

        String w2 = ComicPages.withRequestHeaders(
                "https://cdn.com/p/2.jpg,{\"headers\":{\"Referer\":\"https://r.com/\"}}",
                "https://a.com/ch/1", srcH);
        CharsetDecider.UrlOptions o2 = CharsetDecider.parseUrlOptions(w2);
        check("自带 Referer 不被覆盖",
                "https://r.com/".equals(o2.headers.get("Referer"))
                        && "UA-X".equals(o2.headers.get("User-Agent")));

        Map<String, String> srcH2 = new LinkedHashMap<>();
        srcH2.put("Referer", "https://root.com/");
        String w3 = ComicPages.withRequestHeaders(
                "https://cdn.com/p/3.jpg", "https://a.com/ch/9", srcH2);
        check("书源 Referer 优先于章节页",
                "https://root.com/".equals(
                        CharsetDecider.parseUrlOptions(w3).headers.get("Referer")));

        check("data URL 不补头", ComicPages.withRequestHeaders(
                "data:image/png;base64,AAAA", "https://a.com/ch/1", srcH)
                .startsWith("data:image"));
        check("无头可加原样", ComicPages.withRequestHeaders(
                "https://cdn.com/p/4.jpg", "", null)
                .equals("https://cdn.com/p/4.jpg"));

        Map<String, String> srcH3 = new LinkedHashMap<>();
        srcH3.put("X-Q", "a\"b\\c");
        String w4 = ComicPages.withRequestHeaders(
                "https://cdn.com/p/5.jpg", "", srcH3);
        check("header 值转义可回解析",
                "a\"b\\c".equals(
                        CharsetDecider.parseUrlOptions(w4).headers.get("X-Q")));

        if (failures > 0) {
            System.out.println("ComicPagesTest FAILED: " + failures);
            System.exit(1);
        }
        System.out.println("ComicPagesTest ALL PASS");
    }
}
