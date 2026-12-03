package com.taotao.reading.source;

/**
 * LoginUrlResolver 单测（v1.1.2）：loginUrl 各形态判定——
 * 绝对链接/相对路径走 WebView，JS 函数与空 JSON 判不支持且带原因。
 */
public final class LoginUrlResolverTest {

    private static int failures = 0;

    private LoginUrlResolverTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static BookSource src(String base, String loginUrl, String loginUi) {
        BookSource s = new BookSource();
        s.bookSourceUrl = base;
        s.loginUrl = loginUrl;
        s.loginUi = loginUi == null ? "" : loginUi;
        return s;
    }

    public static void main(String[] args) {
        // 1. 无 loginUrl → NONE，入口不显示
        BookSource none = src("http://x.com", "", "");
        check("无登录NONE", LoginUrlResolver.resolve(none).kind == LoginUrlResolver.Kind.NONE
                && !LoginUrlResolver.hasLogin(none));

        // 2. 绝对链接 → WEBVIEW 原样
        LoginUrlResolver.Result r2 = LoginUrlResolver.resolve(
                src("http://x.com", "https://x.com/login.html", ""));
        check("绝对链接WEBVIEW", r2.kind == LoginUrlResolver.Kind.WEBVIEW
                && "https://x.com/login.html".equals(r2.url));

        // 3. 相对路径 → 按 bookSourceUrl 解析（tickmao 样本：四月天 /passport）
        LoginUrlResolver.Result r3 = LoginUrlResolver.resolve(
                src("http://www.4ytw.com", "/passport", ""));
        check("相对路径WEBVIEW", r3.kind == LoginUrlResolver.Kind.WEBVIEW
                && r3.url.contains("4ytw.com") && r3.url.contains("passport"));

        // 4. 根路径 "/" → WEBVIEW（茶马小说样本）
        LoginUrlResolver.Result r4 = LoginUrlResolver.resolve(
                src("http://www.chamaxs.com", "/", ""));
        check("根路径WEBVIEW", r4.kind == LoginUrlResolver.Kind.WEBVIEW);

        // 5. JS 函数 → UNSUPPORTED 且带原因
        LoginUrlResolver.Result r5 = LoginUrlResolver.resolve(src("http://x.com",
                "function login() { let u = source.getLoginInfoMap().get(\"用户名\"); }", ""));
        check("JS函数不支持", r5.kind == LoginUrlResolver.Kind.UNSUPPORTED
                && !r5.reason.isEmpty());

        // 6. JSON {"url":"null"} → UNSUPPORTED
        LoginUrlResolver.Result r6 = LoginUrlResolver.resolve(
                src("http://x.com", "{\n  \"url\": \"null\"\n}", ""));
        check("空JSON不支持", r6.kind == LoginUrlResolver.Kind.UNSUPPORTED);

        // 7. JSON 带真实 url → WEBVIEW
        LoginUrlResolver.Result r7 = LoginUrlResolver.resolve(
                src("http://x.com", "{\"url\": \"http://x.com/signin\"}", ""));
        check("JSON真实url", r7.kind == LoginUrlResolver.Kind.WEBVIEW
                && "http://x.com/signin".equals(r7.url));

        // 9. requiresLogin（v1.1.3 搜索排序层级）：只有 WEBVIEW 形态算需登录
        check("相对路径需登录", LoginUrlResolver.requiresLogin(
                src("http://www.4ytw.com", "/passport", "")));
        check("绝对链接需登录", LoginUrlResolver.requiresLogin(
                src("http://x.com", "https://x.com/login.html", "")));
        check("无loginUrl免登录", !LoginUrlResolver.requiresLogin(none));
        // 番茄小说2 形态：loginUrl 是音色设置脚本，不是登录门槛 → 免登录
        check("脚本型loginUrl免登录", !LoginUrlResolver.requiresLogin(src("https://fqapi.komr.cn",
                "// 音色设置\nfunction login() {}\nfunction zs(zs) { java.startBrowserAwait(source.bookSourceUrl, \"x\"); }",
                "")));
        check("空JSON免登录层级", !LoginUrlResolver.requiresLogin(
                src("http://x.com", "{\"url\": \"null\"}", "")));

        // 8. BookSource 解析 loginUrl/loginUi 字段
        BookSource parsed = BookSource.parse(
                "{\"bookSourceUrl\":\"http://x.com\",\"bookSourceName\":\"t\","
                        + "\"loginUrl\":\"/passport\",\"loginUi\":\"[]\"}");
        check("字段解析", "/passport".equals(parsed.loginUrl) && "[]".equals(parsed.loginUi));

        if (failures == 0) {
            System.out.println("PASS");
        } else {
            System.out.println("FAIL (" + failures + " assertions failed)");
            System.exit(1);
        }
    }
}
