package com.taotao.wanxiang.util;

public final class IntroCleanerTest {

    private static int failures = 0;

    private IntroCleanerTest() {}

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

    public static void main(String[] args) {

        checkEquals("标签齐全正文为空（空格形态）", "",
                IntroCleaner.clean("🔔 更新时间： 📂 内容简介："));

        checkEquals("标签齐全正文为空（换行形态）", "",
                IntroCleaner.clean("🔔 更新时间：\n📂 内容简介："));

        checkEquals("带正文时只留正文（空格形态）",
                "福贵的一生，苦难的一生。",
                IntroCleaner.clean("🔔 更新时间：2026-12-01 08:30:00 📂 内容简介：福贵的一生，苦难的一生。"));

        checkEquals("带正文时只留正文（换行形态）",
                "福贵的一生，苦难的一生。",
                IntroCleaner.clean("🔔 更新时间：2026-12-01 08:30:00\n📂 内容简介：福贵的一生，苦难的一生。"));

        checkEquals("只有更新时间", "",
                IntroCleaner.clean("🔔 更新时间：2026-12-01 08:30:00"));

        checkEquals("普通简介不动", "天才少年逆袭的故事。",
                IntroCleaner.clean("天才少年逆袭的故事。"));
        checkEquals("正文中的简介两个字不误判为标签",
                "这是作者写下的简介：一段完整说明。",
                IntroCleaner.clean("这是作者写下的简介：一段完整说明。"));

        checkEquals("无标签剥 emoji 前缀", "一段简介。",
                IntroCleaner.clean("📖 一段简介。"));

        checkEquals("简介标签剥离", "正文从这里开始。",
                IntroCleaner.clean("简介：正文从这里开始。"));

        checkEquals("正文在标签下一行", "第一段正文。",
                IntroCleaner.clean("内容简介：\n第一段正文。"));

        checkEquals("null", "", IntroCleaner.clean(null));
        checkEquals("空白", "", IntroCleaner.clean("   "));

        if (failures > 0) {
            System.out.println("IntroCleanerTest FAIL: " + failures);
            System.exit(1);
        }
        System.out.println("IntroCleanerTest PASS");
    }
}
