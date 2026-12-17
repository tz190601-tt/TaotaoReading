package com.taotao.wanxiang.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

        checkEq("replaceAll 常规替换", "a#b#c",
                RegexGuard.replaceAll(Pattern.compile("\\d"), "a1b2c", "#"));
        Matcher m = RegexGuard.matcher(Pattern.compile("(\\d+)"), "abc123def");
        check("matcher find 命中", m.find());
        checkEq("matcher group 取值", "123", m.group(1));

        CharSequence guarded = RegexGuard.wrap("0123456789abcdef", 60_000L);
        CharSequence slice = guarded.subSequence(4, 10);
        checkEq("切片内容正确", "456789", slice.toString());
        checkEq("切片长度正确", 6, slice.length());
        checkEq("切片 charAt 正确", '7', slice.charAt(3));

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
