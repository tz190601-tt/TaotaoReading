package com.taotao.wanxiang.source;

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

        BookSource none = src("http://x.com", "", "");
        check("无登录NONE", LoginUrlResolver.resolve(none).kind == LoginUrlResolver.Kind.NONE
                && !LoginUrlResolver.hasLogin(none));

        LoginUrlResolver.Result r2 = LoginUrlResolver.resolve(
                src("http://x.com", "https://x.com/login.html", ""));
        check("绝对链接WEBVIEW", r2.kind == LoginUrlResolver.Kind.WEBVIEW
                && "https://x.com/login.html".equals(r2.url));

        LoginUrlResolver.Result r3 = LoginUrlResolver.resolve(
                src("http://www.4ytw.com", "/passport", ""));
        check("相对路径WEBVIEW", r3.kind == LoginUrlResolver.Kind.WEBVIEW
                && r3.url.contains("4ytw.com") && r3.url.contains("passport"));

        LoginUrlResolver.Result r4 = LoginUrlResolver.resolve(
                src("http://www.chamaxs.com", "/", ""));
        check("根路径WEBVIEW", r4.kind == LoginUrlResolver.Kind.WEBVIEW);

        LoginUrlResolver.Result r5 = LoginUrlResolver.resolve(src("http://x.com",
                "function login() { let u = source.getLoginInfoMap().get(\"用户名\"); }", ""));
        check("JS函数不支持", r5.kind == LoginUrlResolver.Kind.UNSUPPORTED
                && !r5.reason.isEmpty());

        LoginUrlResolver.Result r6 = LoginUrlResolver.resolve(
                src("http://x.com", "{\n  \"url\": \"null\"\n}", ""));
        check("空JSON不支持", r6.kind == LoginUrlResolver.Kind.UNSUPPORTED);

        LoginUrlResolver.Result r7 = LoginUrlResolver.resolve(
                src("http://x.com", "{\"url\": \"http://x.com/signin\"}", ""));
        check("JSON真实url", r7.kind == LoginUrlResolver.Kind.WEBVIEW
                && "http://x.com/signin".equals(r7.url));

        check("相对路径需登录", LoginUrlResolver.requiresLogin(
                src("http://www.4ytw.com", "/passport", "")));
        check("绝对链接需登录", LoginUrlResolver.requiresLogin(
                src("http://x.com", "https://x.com/login.html", "")));
        check("无loginUrl免登录", !LoginUrlResolver.requiresLogin(none));

        check("脚本型loginUrl免登录", !LoginUrlResolver.requiresLogin(src("https://fqapi.komr.cn",
                "// 音色设置\nfunction login() {}\nfunction zs(zs) { java.startBrowserAwait(source.bookSourceUrl, \"x\"); }",
                "")));
        check("空JSON免登录层级", !LoginUrlResolver.requiresLogin(
                src("http://x.com", "{\"url\": \"null\"}", "")));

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
