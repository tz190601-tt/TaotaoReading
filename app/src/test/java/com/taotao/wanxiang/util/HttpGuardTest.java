package com.taotao.wanxiang.util;

public class HttpGuardTest {

    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    public static void main(String[] args) {
        check("upgrade basic", "https://a.com/x.jpg".equals(
                Http.upgradeToHttps("http://a.com/x.jpg")));
        check("upgrade strips port 80", "https://a.com/x.jpg".equals(
                Http.upgradeToHttps("http://a.com:80/x.jpg")));
        check("upgrade keeps other port", "https://a.com:8080/x.jpg".equals(
                Http.upgradeToHttps("http://a.com:8080/x.jpg")));
        check("upgrade drops userinfo", "https://a.com/x.jpg".equals(
                Http.upgradeToHttps("http://user:pass@a.com/x.jpg")));
        check("upgrade https passthrough", "https://a.com/x.jpg".equals(
                Http.upgradeToHttps("https://a.com/x.jpg")));
        check("upgrade file rejected", Http.upgradeToHttps("file:///etc/passwd") == null);
        check("upgrade null", Http.upgradeToHttps(null) == null);

        check("domain same host", Http.sameRegistrableDomain(
                "https://api.a.com/x", "https://api.a.com/y"));
        check("domain subdomain", Http.sameRegistrableDomain(
                "https://cdn.a.com/x", "https://api.a.com/y"));
        check("domain parent", Http.sameRegistrableDomain(
                "https://a.com/x", "https://api.a.com/y"));
        check("domain different", !Http.sameRegistrableDomain(
                "https://evil.com/x", "https://api.a.com/y"));
        check("domain com.cn", Http.sameRegistrableDomain(
                "https://cdn.a.com.cn/x", "https://api.a.com.cn/y"));
        check("domain com.cn different", !Http.sameRegistrableDomain(
                "https://cdn.b.com.cn/x", "https://api.a.com.cn/y"));
        check("domain suffix trick", !Http.sameRegistrableDomain(
                "https://a.com.evil.com/x", "https://api.a.com/y"));
        check("domain null safe", !Http.sameRegistrableDomain(null, "https://a.com/"));
        check("domain bad url safe", !Http.sameRegistrableDomain("not a url", "https://a.com/"));

        System.out.println("HttpGuardTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
