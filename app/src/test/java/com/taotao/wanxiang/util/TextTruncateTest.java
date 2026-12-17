package com.taotao.wanxiang.util;

public final class TextTruncateTest {

    private static int failures = 0;

    private TextTruncateTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static void checkEquals(String name, Object expected, Object actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (!ok) {
            System.out.println("  expected: " + expected);
            System.out.println("  actual:   " + actual);
        }
        check(name, ok);
    }

    private static boolean hasUnpairedSurrogate(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= s.length() || !Character.isLowSurrogate(s.charAt(i + 1))) {
                    return true;
                }
                i++;
            } else if (Character.isLowSurrogate(c)) {
                return true;
            }
        }
        return false;
    }

    private static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }

    public static void main(String[] args) {
        final String emoji = "😀";

        checkEquals("null 返回空串", "", TextTruncate.ellipsize(null, 60));
        checkEquals("空串不变", "", TextTruncate.ellipsize("", 60));
        checkEquals("短串原样返回不加省略号", "abc", TextTruncate.ellipsize("abc", 60));
        checkEquals("恰好 60 码元不截断", repeat('a', 60),
                TextTruncate.ellipsize(repeat('a', 60), 60));
        checkEquals("61 码元纯 ASCII 截到 60 加省略号", repeat('a', 60) + "…",
                TextTruncate.ellipsize(repeat('a', 61), 60));

        String splitPair = repeat('a', 59) + emoji + "后续文本继续继续";
        String r1 = TextTruncate.ellipsize(splitPair, 60);
        check("切断代理对时结果无孤代理", !hasUnpairedSurrogate(r1));
        checkEquals("切断代理对时整对回退", repeat('a', 59) + "…", r1);

        String fullPair = repeat('a', 58) + emoji + "后续文本继续继续";
        String r2 = TextTruncate.ellipsize(fullPair, 60);
        check("整对保留时结果无孤代理", !hasUnpairedSurrogate(r2));
        checkEquals("整对保留不回退", repeat('a', 58) + emoji + "…", r2);
        check("整对保留结果以表情结尾再加省略号", r2.contains(emoji));

        String summaryLike = repeat('x', 59) + emoji + repeat('y', 20);
        String r3 = TextTruncate.ellipsize(summaryLike, 60);
        check("摘要形态结果无孤代理", !hasUnpairedSurrogate(r3));
        check("摘要形态结果以省略号结尾", r3.endsWith("…"));

        checkEquals("maxLength=0 只剩省略号", "…", TextTruncate.ellipsize("abc", 0));
        check("maxLength=1 且首字符为表情时无孤代理",
                !hasUnpairedSurrogate(TextTruncate.ellipsize(emoji + "abc", 1)));
        checkEquals("负 maxLength 按 0 处理", "…", TextTruncate.ellipsize("abc", -5));

        String withEmoji = "替换＊＊ " + emoji + " 完成";
        checkEquals("未超长含表情原样返回", withEmoji, TextTruncate.ellipsize(withEmoji, 60));

        String mixed = repeat('a', 30) + emoji + repeat('b', 30) + emoji + repeat('c', 30);
        boolean allSafe = true;
        for (int max = 0; max <= mixed.length() + 1; max++) {
            if (hasUnpairedSurrogate(TextTruncate.ellipsize(mixed, max))) {
                allSafe = false;
                System.out.println("  max=" + max + " 产出孤代理");
            }
        }
        check("全截断长度扫描无孤代理", allSafe);

        if (failures == 0) {
            System.out.println("PASS");
        } else {
            System.out.println("FAIL (" + failures + " assertions failed)");
            System.exit(1);
        }
    }
}
