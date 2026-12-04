package com.taotao.reading.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * RegexGuard 超时防护的 JVM 自测（v1.5.1 新增）。
 *
 * <p>重点钉住 subSequence 切片路径：v1.5.0 及以前 subSequence 原样透传
 * inner 子串，切出的片段脱离截止时钟——拿片段再做匹配时回溯不受超时
 * 保护。本测试验证：①切片内容正确且截止前可正常读取；②对切片跑灾难性
 * 回溯正则时，在共享 deadline 附近抛 RegexTimeoutException 中止；
 * ③切片的再切片仍受保护；④常规 matcher/replaceAll 行为不变。</p>
 *
 * 全部断言通过打印 PASS 并以 0 退出；任一失败打印 FAIL 并以 1 退出。
 */
public final class RegexGuardTest {

    private static int failures = 0;

    private RegexGuardTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok   - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static void checkEq(String name, Object expected, Object actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (!ok) {
            System.out.println("     expected: " + expected);
            System.out.println("     actual  : " + actual);
        }
        check(name, ok);
    }

    private static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }

    public static void main(String[] args) {
        // ④ 常规路径行为不变
        checkEq("replaceAll 常规替换", "a#b#c",
                RegexGuard.replaceAll(Pattern.compile("\\d"), "a1b2c", "#"));
        Matcher m = RegexGuard.matcher(Pattern.compile("(\\d+)"), "abc123def");
        check("matcher find 命中", m.find());
        checkEq("matcher group 取值", "123", m.group(1));

        // ① 切片内容正确、截止前正常读取
        CharSequence guarded = RegexGuard.wrap("0123456789abcdef", 60_000L);
        CharSequence slice = guarded.subSequence(4, 10);
        checkEq("切片内容正确", "456789", slice.toString());
        checkEq("切片长度正确", 6, slice.length());
        checkEq("切片 charAt 正确", '7', slice.charAt(3));

        // ② 切片路径触发回溯超时：灾难性正则直接跑在切片上，
        // 引擎经切片 charAt 读取，必须被共享 deadline 掐断。
        // 模式选择：JDK 21 引擎对 (a+)+$ / (a|aa)+$ 等经典嵌套量词模式
        // 有快速失败优化（实测毫秒级返回），多段 a* 串联的组合回溯未被
        // 优化掉——44 个 a 无防护实测约 8.6 秒，足够拉开与 500ms
        // deadline 的差距（探针验证于 v1.5.1 开发时）。
        String evil = repeat('a', 44);
        CharSequence g2 = RegexGuard.wrap("xx" + evil + "yy", 500L);
        CharSequence evilSlice = g2.subSequence(2, 2 + evil.length());
        Pattern catastrophic = Pattern.compile("^a*a*a*a*a*a*a*a*b$");
        long t0 = System.nanoTime();
        boolean timedOut = false;
        try {
            catastrophic.matcher(evilSlice).matches();
        } catch (RegexGuard.RegexTimeoutException e) {
            timedOut = true;
        }
        long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
        check("切片回溯触发超时异常", timedOut);
        check("超时在 deadline 量级中止（实际 " + elapsedMs + "ms）", elapsedMs < 8000);

        // ③ 再切片仍受同一时钟保护
        CharSequence g3 = RegexGuard.wrap("zz" + evil, 500L);
        CharSequence nested = g3.subSequence(1, g3.length()).subSequence(1, evil.length() + 1);
        t0 = System.nanoTime();
        timedOut = false;
        try {
            catastrophic.matcher(nested).matches();
        } catch (RegexGuard.RegexTimeoutException e) {
            timedOut = true;
        }
        elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
        check("二级切片回溯仍触发超时", timedOut);
        check("二级切片超时及时中止（实际 " + elapsedMs + "ms）", elapsedMs < 8000);

        if (failures > 0) {
            System.out.println("FAIL: " + failures + " 条断言失败");
            System.exit(1);
        }
        System.out.println("PASS");
    }
}
