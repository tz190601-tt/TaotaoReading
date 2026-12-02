package com.taotao.reading.util;

/**
 * IntroCleaner 的 JVM 自测（v1.0.7 新增）。
 * 样本形态来自 tao 真机截图：笔趣阁132《活着》详情页简介只剩
 * 「🔔 更新时间：」「📂 内容简介：」两个标签、正文为空。
 * 全部断言通过打印 PASS 并以 0 退出；任一失败以 1 退出。
 */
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
        // 样本 A（截图形态，空格分隔）：标签齐全但正文为空 → 清洗后为空
        checkEquals("标签齐全正文为空（空格形态）", "",
                IntroCleaner.clean("🔔 更新时间： 📂 内容简介："));
        // 样本 A'（换行形态）：同上
        checkEquals("标签齐全正文为空（换行形态）", "",
                IntroCleaner.clean("🔔 更新时间：\n📂 内容简介："));

        // 样本 B（空格形态）：更新时间段整段丢弃，只剩简介正文
        checkEquals("带正文时只留正文（空格形态）",
                "福贵的一生，苦难的一生。",
                IntroCleaner.clean("🔔 更新时间：2026-12-01 08:30:00 📂 内容简介：福贵的一生，苦难的一生。"));
        // 样本 B'（换行形态）
        checkEquals("带正文时只留正文（换行形态）",
                "福贵的一生，苦难的一生。",
                IntroCleaner.clean("🔔 更新时间：2026-12-01 08:30:00\n📂 内容简介：福贵的一生，苦难的一生。"));

        // 只有更新时间、正文标签缺席且有值 → 仍为空（更新时间不是简介）
        checkEquals("只有更新时间", "",
                IntroCleaner.clean("🔔 更新时间：2026-12-01 08:30:00"));

        // 无标签的普通简介：原样保留
        checkEquals("普通简介不动", "天才少年逆袭的故事。",
                IntroCleaner.clean("天才少年逆袭的故事。"));
        checkEquals("正文中的简介两个字不误判为标签",
                "这是作者写下的简介：一段完整说明。",
                IntroCleaner.clean("这是作者写下的简介：一段完整说明。"));
        // 无标签但带 emoji 前缀：剥掉前缀
        checkEquals("无标签剥 emoji 前缀", "一段简介。",
                IntroCleaner.clean("📖 一段简介。"));
        // 「简介：」标签开头：剥标签留正文
        checkEquals("简介标签剥离", "正文从这里开始。",
                IntroCleaner.clean("简介：正文从这里开始。"));
        // 正文在标签下一行
        checkEquals("正文在标签下一行", "第一段正文。",
                IntroCleaner.clean("内容简介：\n第一段正文。"));

        // null / 空白
        checkEquals("null", "", IntroCleaner.clean(null));
        checkEquals("空白", "", IntroCleaner.clean("   "));

        if (failures > 0) {
            System.out.println("IntroCleanerTest FAIL: " + failures);
            System.exit(1);
        }
        System.out.println("IntroCleanerTest PASS");
    }
}
