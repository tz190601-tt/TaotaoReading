package com.taotao.reading.util;

import java.util.Arrays;
import java.util.Collections;

/**
 * SourceCookies 单测（v1.1.2）：Set-Cookie 吸收、per-source 隔离、
 * 序列化往返、删除语义、WebView Cookie 头吸收。
 */
public final class SourceCookiesTest {

    private static int failures = 0;

    private SourceCookiesTest() {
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
        String a = "http://a.example.com";
        String b = "http://b.example.com";

        // 1. 吸收 Set-Cookie 后能拼出 Cookie 头
        SourceCookies.absorbSetCookies(a, Arrays.asList(
                "sid=abc123; Path=/; HttpOnly", "uid=42; Path=/"));
        String h = SourceCookies.headerFor(a);
        check("吸收并拼头", h.contains("sid=abc123") && h.contains("uid=42"));

        // 2. per-source 隔离
        check("源间隔离", SourceCookies.headerFor(b).isEmpty());
        SourceCookies.absorbSetCookies(b, Collections.singletonList("sid=other; Path=/"));
        check("各自独立", SourceCookies.headerFor(b).contains("sid=other")
                && SourceCookies.headerFor(a).contains("sid=abc123"));

        // 3. 同名覆盖（登录态滚动更新）
        SourceCookies.absorbSetCookies(a, Collections.singletonList("sid=new999; Path=/"));
        check("同名覆盖", SourceCookies.headerFor(a).contains("sid=new999")
                && !SourceCookies.headerFor(a).contains("abc123"));

        // 4. 删除语义：空值 / Max-Age=0
        SourceCookies.absorbSetCookies(a, Collections.singletonList("uid=; Path=/"));
        check("空值删除", !SourceCookies.headerFor(a).contains("uid="));
        SourceCookies.absorbSetCookies(b, Collections.singletonList("sid=x; Max-Age=0"));
        check("MaxAge0删除", SourceCookies.headerFor(b).isEmpty());

        // 5. 序列化往返
        String data = SourceCookies.serialize();
        SourceCookies.resetForTest();
        check("清空后无数据", SourceCookies.headerFor(a).isEmpty());
        SourceCookies.deserialize(data);
        check("往返恢复", SourceCookies.headerFor(a).contains("sid=new999"));

        // 6. WebView Cookie 头吸收
        SourceCookies.absorbCookieHeader(a, "token=tk-1; theme=dark");
        check("WebView头吸收", SourceCookies.headerFor(a).contains("token=tk-1")
                && SourceCookies.headerFor(a).contains("theme=dark"));

        // 7. 坏输入不崩
        SourceCookies.absorbSetCookies(a, Arrays.asList("noequals", "", null));
        SourceCookies.absorbCookieHeader(a, null);
        check("坏输入容错", SourceCookies.headerFor(a).contains("sid=new999"));

        if (failures == 0) {
            System.out.println("PASS");
        } else {
            System.out.println("FAIL (" + failures + " assertions failed)");
            System.exit(1);
        }
    }
}
