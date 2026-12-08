package com.taotao.reading.source;

import com.taotao.reading.util.Http;

/**
 * 目录为空取证摘要回归（v2.2.5）：
 *
 * <p>{@code SourceEngine.summarizeTocResponse} 把最后一次目录页响应的
 * 状态码、最终地址、字节数与开头 200 字拼进「目录为空」异常，供真机
 * 截图定性（空壳页/拦截页/正常页）。本测试守：摘要格式、无响应不崩、
 * 正文截断到 200 字、换行折叠、字节数按 UTF-8 计。
 */
public final class TocEmptySummaryTest {

    private static int failures = 0;

    private TocEmptySummaryTest() {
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
        // 1) 无响应记录：固定占位，不抛异常
        check("null 响应占位",
                "（无响应记录）".equals(SourceEngine.summarizeTocResponse(null)));

        // 2) 常规摘要：状态码/最终地址/字节数/开头齐全
        Http.Response r = new Http.Response();
        r.code = 200;
        r.finalUrl = "https://m.1kkk.com/manhua444/";
        r.body = "<html>章节列表</html>";
        String s = SourceEngine.summarizeTocResponse(r);
        check("摘要含状态码", s.contains("HTTP 200"));
        check("摘要含最终地址", s.contains("https://m.1kkk.com/manhua444/"));
        int expectBytes = r.body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        check("摘要字节数按 UTF-8 计", s.contains("响应 " + expectBytes + " 字节"));
        check("摘要含正文开头", s.contains("<html>章节列表</html>"));

        // 3) 正文截断：超过 200 字只取前 200 字
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 500; i++) {
            sb.append('a');
        }
        r.body = sb.toString();
        s = SourceEngine.summarizeTocResponse(r);
        check("正文截断到 200 字", s.contains("a".repeat(200)) && !s.contains("a".repeat(201)));

        // 4) 换行折叠：开头里不出现原始换行
        r.body = "第一行\n第二行\r\n第三行";
        s = SourceEngine.summarizeTocResponse(r);
        check("换行被折为空格", !s.contains("\n") && !s.contains("\r")
                && s.contains("第一行 第二行"));

        // 5) body/finalUrl 为 null 不崩
        Http.Response r2 = new Http.Response();
        r2.code = 403;
        String s2 = SourceEngine.summarizeTocResponse(r2);
        check("null 字段不崩", s2.contains("HTTP 403") && s2.contains("响应 0 字节"));

        if (failures > 0) {
            System.out.println("TocEmptySummaryTest FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("TocEmptySummaryTest ALL PASS");
    }
}
