package com.taotao.wanxiang.util;

import java.util.Arrays;
import java.util.Collections;

public final class ReviewV2329Test {

    private static int failures = 0;

    private ReviewV2329Test() {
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
        SourceCookies.resetForTest();
        String shop = "https://shop.example.com";
        SourceCookies.absorbSetCookies(shop,
                Arrays.asList("sid=secret; Path=/; HttpOnly; Secure"), shop + "/login");
        check("host-only 同源发送", SourceCookies.headerFor(shop, shop + "/api").contains("sid=secret"));
        check("host-only 不发无关域",
                SourceCookies.headerFor(shop, "https://cdn.example.net/a.jpg").isEmpty());
        check("host-only 不发后缀伪装域",
                SourceCookies.headerFor(shop, "https://evilshop.example.com/x").isEmpty());
        check("host-only 不发子域",
                SourceCookies.headerFor(shop, "https://api.shop.example.com/x").isEmpty());
        check("Secure Cookie 不发 http",
                SourceCookies.headerFor(shop, "http://shop.example.com/x").isEmpty());
        SourceCookies.absorbSetCookies(shop,
                Collections.singletonList("sid=planted; Domain=com; Path=/"),
                shop + "/redirect");
        check("单标签公共后缀 Domain 被拒",
                SourceCookies.headerFor(shop, shop + "/api").contains("sid=secret")
                        && !SourceCookies.headerFor(shop, shop + "/api").contains("planted"));
        SourceCookies.resetForTest();
        SourceCookies.absorbCookieHeader(shop, "login=abc", "https://passport.example.com/");
        check("登录子域 Cookie 只归该子域",
                !SourceCookies.headerFor(shop, shop + "/api").contains("login=abc")
                        && SourceCookies.headerFor(shop, "https://passport.example.com/me")
                        .contains("login=abc"));
        check("相关子域判定", SourceCookies.isRelatedHost(shop, "https://api.shop.example.com/")
                && !SourceCookies.isRelatedHost(shop, "https://passport.example.com/")
                && !SourceCookies.isRelatedHost("https://foo.co.uk", "https://bar.co.uk/"));
        SourceCookies.resetForTest();
        SourceCookies.absorbSetCookies("https://foo.co.uk",
                Collections.singletonList("sid=bad; Domain=co.uk; Path=/"),
                "https://www.foo.co.uk/login");
        check("多标签公共后缀 Domain 被拒",
                !SourceCookies.headerFor("https://foo.co.uk", "https://bar.co.uk/").contains("sid=bad"));
        SourceCookies.absorbCookieHeader("https://www.example.com", "SESSION=apex",
                "https://example.com/");
        SourceCookies.absorbCookieHeader("https://www.example.com", "SESSION=passport",
                "https://passport.example.com/");
        check("同名不同域分别保存",
                SourceCookies.headerFor("https://www.example.com", "https://example.com/")
                        .contains("SESSION=apex")
                        && SourceCookies.headerFor("https://www.example.com",
                        "https://passport.example.com/").contains("SESSION=passport")
                        && !SourceCookies.headerFor("https://www.example.com", "https://example.com/")
                        .contains("passport"));
        String cookies = SourceCookies.serialize();
        SourceCookies.resetForTest();
        SourceCookies.deserialize(cookies);
        check("多域 Cookie 序列化往返",
                SourceCookies.headerFor("https://www.example.com", "https://example.com/")
                        .contains("SESSION=apex")
                        && SourceCookies.headerFor("https://www.example.com",
                        "https://passport.example.com/").contains("SESSION=passport"));

        check("跨域剥离 Bearer/API Key/Token/密码类头",
                Http.isCredentialHeader("Cookie") && Http.isCredentialHeader("Authorization")
                        && Http.isCredentialHeader("Proxy-Authorization")
                        && Http.isCredentialHeader("X-API-Key") && Http.isCredentialHeader("X-Auth-Token")
                        && Http.isCredentialHeader("X-Password"));
        check("非凭证头保留", !Http.isCredentialHeader("User-Agent")
                && !Http.isCredentialHeader("Accept") && !Http.isCredentialHeader("Referer"));
        check("origin 含端口", Http.sameOrigin("https://a.example/x", "https://a.example:443/y")
                && !Http.sameOrigin("https://a.example/x", "http://a.example/x")
                && !Http.sameOrigin("https://a.example/x", "https://a.example:8443/x"));

        final int[] calls = {0};
        ReplaceRules.jsEvaluator = (js, matched) -> {
            calls[0]++;
            try {
                Thread.sleep(35L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            return "x";
        };
        long start = System.nanoTime();
        String bounded = ReplaceRules.applyWithin("aaaa",
                Collections.singletonList(new ReplaceRules.Rule("t", ".", "@js:slow", true)), 45L);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        ReplaceRules.jsEvaluator = null;
        check("JS 替换预算耗尽保留原文", "aaaa".equals(bounded));
        check("JS 替换匹配共享预算（调用 " + calls[0] + " 次）", calls[0] >= 1 && calls[0] < 4);
        check("JS 替换墙钟耗时受约束（" + elapsedMs + "ms）", elapsedMs < 1500L);

        String oversized = "x".repeat(8_000_001);
        ReplaceRules.jsEvaluator = (js, matched) -> oversized;
        String capped = ReplaceRules.applyWithin("a",
                Collections.singletonList(new ReplaceRules.Rule("cap", "a", "@js:boom", true)),
                5000L);
        ReplaceRules.jsEvaluator = null;
        check("JS 替换超长输出被拒绝并保留原文", "a".equals(capped));
        check("错误文案过滤查询参数", !FriendlyError.isClean("请求失败 https://host/api?token=abc")
                && FriendlyError.businessText("请求失败 https://host/api?token=abc") == null);

        if (failures > 0) {
            System.out.println("ReviewV2329Test FAIL: " + failures);
            System.exit(1);
        }
        System.out.println("ReviewV2329Test PASS");
    }
}
