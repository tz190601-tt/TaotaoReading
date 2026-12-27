package com.taotao.wanxiang.util;

import com.taotao.wanxiang.source.RuleContext;
import com.taotao.wanxiang.source.SourceEngine;

import java.io.IOException;
import java.util.Collections;

public final class V2321ComicRegressionTest {

    private static int failures = 0;

    private V2321ComicRegressionTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    public static void main(String[] args) throws Exception {
        SourceEngine.SourceDataException empty = new SourceEngine.SourceDataException(
                SourceEngine.SourceDataException.Kind.EMPTY,
                "书源[漫蛙书苑]目录为空（源站没数据：请求已通，但目录页没有章节，HTTP 200）"
                        + ": https://manwauu.cc/comic/58100?sign=abc123&ts=1");
        String emptyMsg = FriendlyError.of(empty);
        check("空目录错误带源站没数据分型", emptyMsg.contains("源站没数据"));
        check("空目录错误不露查询串", !emptyMsg.contains("sign="));
        check("空目录错误不再是泛化操作失败", !emptyMsg.contains("操作失败"));

        SourceEngine.SourceDataException invalid = new SourceEngine.SourceDataException(
                SourceEngine.SourceDataException.Kind.INVALID,
                "书源[漫客栈]目录数据异常：共解析到 28 条章节，但全部缺少章节名或有效链接");
        String invalidMsg = FriendlyError.of(invalid);
        check("数据异常错误带分型", invalidMsg.contains("数据异常"));

        String httpMsg = FriendlyError.of(new IOException("请求失败：HTTP 403"));
        check("HTTP 403 错误带状态码分型", httpMsg.contains("403"));

        check("漫画 CDN 证书主机名不符时终止请求", !Http.isRetryable(
                new javax.net.ssl.SSLPeerUnverifiedException("Hostname s1.bzcdn.net not verified")));

        SourceCookies.resetForTest();
        SourceCookies.absorbSetCookies("https://example.com",
                Collections.singletonList("sess=abc; Domain=example.com; Path=/comic/"),
                "https://www.example.com/comic/1");
        String header = SourceCookies.headerFor("https://example.com",
                "https://www.example.com/other/page");
        check("Cookie 不再因 Path 不匹配被丢弃", header.contains("sess=abc"));
        SourceCookies.resetForTest();

        RuleContext ctx = new RuleContext(null);
        long first = ctx.regexDeadlineNanos();
        Thread.sleep(5L);
        long second = ctx.regexDeadlineNanos();
        check("正则截止每次调用刷新不跨环累积", second > first);

        if (failures > 0) {
            throw new AssertionError(failures + " checks failed");
        }
        System.out.println("V2321ComicRegressionTest PASS");
    }
}
