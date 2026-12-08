package com.taotao.reading.source;

import java.util.Map;

/**
 * WebView 兜底抓取回归（v2.2.8）：
 *
 * <p>WebView 本身依赖 Android 运行时，JVM 测不了；本测试守可测的纯
 * 逻辑部分：①{@code WebViewFetcher.decodeJsString} 对 evaluateJavascript
 * 返回值（JSON 字符串字面量）的去引号/反转义；②{@code UrlOptions}
 * 对 Legado {@code {"webView":true}} 选项的解析；③fetchToc 的兜底
 * 触发判定（只第一页、只 0 章、WebView 直抓不再兜底）；④兜底请求头
 * 合并口径与 fetchPage 一致。</p>
 */
public final class WebViewFallbackTest {

    private static int failures = 0;

    private WebViewFallbackTest() {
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
        // ---------- 1) decodeJsString ----------
        check("null 输入", WebViewFetcher.decodeJsString(null) == null);
        check("JS null 字面量", WebViewFetcher.decodeJsString("null") == null);
        check("空字符串字面量", "".equals(WebViewFetcher.decodeJsString("\"\"")));
        check("普通文本",
                "<html>正文</html>".equals(
                        WebViewFetcher.decodeJsString("\"<html>正文</html>\"")));
        check("转义引号与反斜杠",
                "a\"b\\c".equals(WebViewFetcher.decodeJsString("\"a\\\"b\\\\c\"")));
        check("转义换行/制表/斜杠",
                "x\ny\tz/w".equals(
                        WebViewFetcher.decodeJsString("\"x\\ny\\tz\\/w\"")));
        check("unicode 转义（中文）",
                "目录".equals(WebViewFetcher.decodeJsString("\"\\u76ee\\u5f55\"")));
        check("unicode 代理对（emoji 不拆）",
                "\uD83D\uDE00".equals(
                        WebViewFetcher.decodeJsString("\"\\ud83d\\ude00\"")));
        check("未加引号原样返回",
                "plain".equals(WebViewFetcher.decodeJsString("plain")));
        check("坏 unicode 转义不崩",
                WebViewFetcher.decodeJsString("\"\\uzzzz\"") != null);

        // ---------- 2) UrlOptions.webView 解析 ----------
        CharsetDecider.UrlOptions o1 = CharsetDecider.parseUrlOptions(
                "https://example.com/toc,{\"webView\":true}");
        check("webView:true 布尔", o1.webView && "https://example.com/toc".equals(o1.url));
        CharsetDecider.UrlOptions o2 = CharsetDecider.parseUrlOptions(
                "https://example.com/toc,{\"webView\":\"true\"}");
        check("webView:\"true\" 字符串兼容", o2.webView);
        CharsetDecider.UrlOptions o3 = CharsetDecider.parseUrlOptions(
                "https://example.com/toc,{\"webView\":false}");
        check("webView:false", !o3.webView);
        CharsetDecider.UrlOptions o4 = CharsetDecider.parseUrlOptions(
                "https://example.com/toc,{\"charset\":\"gbk\"}");
        check("无 webView 字段默认 false", !o4.webView && "gbk".equals(o4.charset));
        CharsetDecider.UrlOptions o5 = CharsetDecider.parseUrlOptions(
                "https://example.com/toc");
        check("无选项默认 false", !o5.webView);
        CharsetDecider.UrlOptions o6 = CharsetDecider.parseUrlOptions(
                "https://example.com/toc,{webView:true}");
        check("非法选项 JSON 按无选项处理", !o6.webView
                && "https://example.com/toc,{webView:true}".equals(o6.url));

        // ---------- 3) 兜底触发判定 ----------
        check("第一页 0 章触发",
                SourceEngine.shouldTryWebViewFallback(true, false, 0, 0));
        check("第一页有章不触发",
                !SourceEngine.shouldTryWebViewFallback(true, false, 0, 5));
        check("非第一页不触发",
                !SourceEngine.shouldTryWebViewFallback(false, false, 5, 5));
        check("WebView 直抓不再兜底",
                !SourceEngine.shouldTryWebViewFallback(true, true, 0, 0));

        // ---------- 4) 兜底请求头合并 ----------
        BookSource src = new BookSource();
        src.header = "{\"User-Agent\":\"SourceUA\",\"Referer\":\"https://a.com/\"}";
        CharsetDecider.UrlOptions o7 = CharsetDecider.parseUrlOptions(
                "https://example.com/toc,{\"headers\":{\"User-Agent\":\"OptUA\"}}");
        Map<String, String> h = SourceEngine.tocWebViewHeaders(src, o7);
        check("选项头覆盖源头", "OptUA".equals(h.get("User-Agent")));
        check("源头其余字段保留", "https://a.com/".equals(h.get("Referer")));
        check("无源头不崩", SourceEngine.tocWebViewHeaders(null, o7)
                .containsKey("User-Agent"));

        if (failures > 0) {
            System.out.println("WebViewFallbackTest FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("WebViewFallbackTest ALL PASS");
    }
}
