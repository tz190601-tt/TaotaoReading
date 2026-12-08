package com.taotao.reading.util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPOutputStream;

/**
 * 多成员 gzip 解压回归：服务端分段 flush 时响应是多个 gzip 成员串联，
 * 浏览器/curl 都会读全成员；{@code GZIPInputStream} 对串联成员的
 * 处理随运行时实现而异（桌面 JDK 21 恰好读全，Android libcore 的
 * 经典实现只读第一个成员），不能依赖。{@link Http#gunzipAll} 显式
 * 逐成员解压保证读全，且单成员行为不变、非 gzip 数据报错口径不变。
 */
public final class HttpGzipTest {

    private static int failures = 0;

    private HttpGzipTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static byte[] member(String text) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        GZIPOutputStream gz = new GZIPOutputStream(baos);
        gz.write(text.getBytes(StandardCharsets.UTF_8));
        gz.close();
        return baos.toByteArray();
    }

    public static void main(String[] args) throws Exception {
        long deadline = System.currentTimeMillis() + 30000;
        String part1 = "<html><head><title>目录</title></head><body>前段";
        String part2 = "<ul class=\"detail-list-select\"><li>第1话</li></ul></body></html>";

        // 单成员：与旧行为一致
        byte[] single = member(part1 + part2);
        check("单成员解全", (part1 + part2).equals(
                new String(Http.gunzipAll(single, deadline), StandardCharsets.UTF_8)));

        // 双成员串联：gunzipAll 必须读全（运行时自带实现不保证）
        ByteArrayOutputStream both = new ByteArrayOutputStream();
        both.write(member(part1));
        both.write(member(part2));
        byte[] two = both.toByteArray();
        check("gunzipAll 读全双成员", (part1 + part2).equals(
                new String(Http.gunzipAll(two, deadline), StandardCharsets.UTF_8)));

        // 空输入与非 gzip 输入
        check("空输入空输出", Http.gunzipAll(new byte[0], deadline).length == 0);
        boolean threw = false;
        try {
            Http.gunzipAll("plain".getBytes(StandardCharsets.UTF_8), deadline);
        } catch (IOException expected) {
            threw = true;
        }
        check("非 gzip 抛 IOException", threw);

        if (failures > 0) {
            System.out.println("HttpGzipTest: " + failures + " FAILURES");
            System.exit(1);
        }
        System.out.println("HttpGzipTest: ALL OK");
    }
}
