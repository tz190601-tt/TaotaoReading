package com.taotao.wanxiang.source;

import com.taotao.wanxiang.util.SourceCookies;

import java.lang.reflect.Method;
import java.util.regex.Pattern;

public final class WebViewBridgeV2315Test {

    private static int failures = 0;

    private WebViewBridgeV2315Test() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static boolean hasMethod(Class<?> cls, String name, Class<?>... params) {
        try {
            cls.getDeclaredMethod(name, params);
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    public static void main(String[] args) throws Exception {
        Class<?> bridge = JsEngine.JavaBridge.class;

        check("java.webView(html,url,js) 存在", hasMethod(bridge, "webView",
                String.class, String.class, String.class));
        check("java.webView(url,js) 存在", hasMethod(bridge, "webView",
                String.class, String.class));
        check("java.webViewGetSource(url) 存在", hasMethod(bridge, "webViewGetSource",
                String.class));
        check("java.webViewGetSource(url,js) 存在", hasMethod(bridge, "webViewGetSource",
                String.class, String.class));
        check("java.webViewGetSource(url,js,regex) 存在", hasMethod(bridge,
                "webViewGetSource", String.class, String.class, String.class));
        check("java.webViewGetOverrideUrl(url,js,regex) 存在", hasMethod(bridge,
                "webViewGetOverrideUrl", String.class, String.class, String.class));
        check("java.webViewGetOverrideUrl(url,regex) 存在", hasMethod(bridge,
                "webViewGetOverrideUrl", String.class, String.class));

        BookSource src = BookSource.parse(
                "{\"bookSourceUrl\":\"https://example.com\",\"bookSourceName\":\"桥测试\"}");
        RuleContext ctx = new RuleContext(src);
        ctx.baseUrl = "https://example.com/book/1";
        Object r = ctx.js().eval(
                "java.webView(null, 'https://example.com/', 'document.title')", "");
        check("JVM 下 java.webView 回空串", "".equals(String.valueOf(r)));
        r = ctx.js().eval("java.webViewGetSource('https://example.com/')", "");
        check("JVM 下 java.webViewGetSource 回空串", "".equals(String.valueOf(r)));
        r = ctx.js().eval(
                "java.webViewGetOverrideUrl('https://example.com/', null, '.*')", "");
        check("JVM 下 java.webViewGetOverrideUrl 回空串", "".equals(String.valueOf(r)));
        r = ctx.js().eval("java.webView('', '', '')", "");
        check("空参 java.webView 回空串", "".equals(String.valueOf(r)));
        r = ctx.js().eval("'alive'", "");
        check("桥调用后 JS 引擎仍可用", "alive".equals(String.valueOf(r)));

        Pattern p = WebViewFetcher.compileCapture("chapter/\\d+");
        check("捕获正则编译成功", p != null);
        check("捕获命中 find 语义", WebViewFetcher.captureMatches(p,
                "https://x.example.com/chapter/12?p=1"));
        check("捕获不命中", !WebViewFetcher.captureMatches(p,
                "https://x.example.com/cover/12"));
        check("空正则不捕获", WebViewFetcher.compileCapture("") == null
                && WebViewFetcher.compileCapture(null) == null);
        check("非法正则编译回 null（调用方判 badregex）",
                WebViewFetcher.compileCapture("[") == null);
        check("captureMatches 空参安全", !WebViewFetcher.captureMatches(null, "https://x/")
                && !WebViewFetcher.captureMatches(p, null));

        r = ctx.js().eval(
                "java.webViewGetOverrideUrl('https://example.com/', null, '[')", "");
        check("非法正则桥回空串", "".equals(String.valueOf(r)));

        check("fetchOutcome 四参（带 sourceKey）存在", hasMethod(WebViewFetcher.class,
                "fetchOutcome", String.class, java.util.Map.class, int.class, String.class));
        check("fetchOutcome 空 URL 回 null 不触 Android",
                WebViewFetcher.fetchOutcome("", null, 1000, "https://example.com") == null);

        String key = "https://wv-cookie.example.com";
        SourceCookies.absorbCookieHeader(key, "cf_clearance=abc123; session=xyz");
        String header = SourceCookies.headerFor(key);
        check("回流存储吸收 WebView Cookie", header.contains("cf_clearance=abc123")
                && header.contains("session=xyz"));

        boolean quiet = true;
        try {
            WebViewFetcher.seedCookies(key, "https://wv-cookie.example.com/book");
            WebViewFetcher.harvestCookies(key, "https://wv-cookie.example.com/book");
            WebViewFetcher.seedCookies(null, "https://x/");
            WebViewFetcher.harvestCookies(null, "https://x/");
        } catch (Throwable t) {
            quiet = false;
        }
        check("seed/harvest 桩环境静默不抛", quiet);

        if (failures > 0) {
            throw new AssertionError(failures + " 项失败");
        }
        System.out.println("WebViewBridgeV2315Test 全部通过");
    }
}
