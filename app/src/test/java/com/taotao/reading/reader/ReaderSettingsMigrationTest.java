package com.taotao.reading.reader;

/**
 * ReaderSettings v1.0.8 排版迁移纯函数的 JVM 自测：
 * 只迁「与旧默认不可区分」的值，用户显式选过的值必须原样保留。
 * 全部断言通过以 0 退出；任一失败以 1 退出。
 */
public final class ReaderSettingsMigrationTest {

    private static int failures = 0;

    private ReaderSettingsMigrationTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    public static void main(String[] args) {
        // 行距：未迁移 + 恰为旧默认 1.7 -> 新默认 1.8
        check("旧默认行距迁到 1.8",
                Math.abs(ReaderSettings.migrateLineSpacing(1.7f, false) - 1.8f) < 0.001f);
        // 行距：未迁移 + 用户显式值（1.5 / 2.0）-> 保留
        check("显式行距 1.5 保留",
                Math.abs(ReaderSettings.migrateLineSpacing(1.5f, false) - 1.5f) < 0.001f);
        check("显式行距 2.0 保留",
                Math.abs(ReaderSettings.migrateLineSpacing(2.0f, false) - 2.0f) < 0.001f);
        // 行距：已迁移 -> 一律原样（哪怕值恰好是 1.7，那也是用户后来选的）
        check("已迁移后 1.7 不再被改",
                Math.abs(ReaderSettings.migrateLineSpacing(1.7f, true) - 1.7f) < 0.001f);
        check("已迁移后 1.8 保持",
                Math.abs(ReaderSettings.migrateLineSpacing(1.8f, true) - 1.8f) < 0.001f);
        // 段距：未迁移 -> 开（该开关从未在 UI 出现，不存在显式选择）
        check("未迁移段距默认开（存量关）", ReaderSettings.migrateParagraphSpacing(false, false));
        check("未迁移段距默认开（存量开）", ReaderSettings.migrateParagraphSpacing(true, false));
        // 段距：已迁移 -> 尊重存量
        check("已迁移段距尊重关", !ReaderSettings.migrateParagraphSpacing(false, true));
        check("已迁移段距尊重开", ReaderSettings.migrateParagraphSpacing(true, true));

        // ---- v1.0.9 新增：翻页模式迁移（默认 滑动 -> 仿真） ----
        // 未迁移：存量 0（旧默认，与「显式选滑动」不可区分）-> 仿真
        check("未迁移存量滑动迁到仿真",
                ReaderSettings.migratePageAnim(0, false) == ReaderSettings.PAGE_ANIM_CURL);
        // 未迁移：存量 1 本就是仿真 -> 仍仿真
        check("未迁移存量仿真保持仿真",
                ReaderSettings.migratePageAnim(1, false) == ReaderSettings.PAGE_ANIM_CURL);
        // 已迁移：用户此后显式选回滑动 -> 必须保留，不得再被迁移覆盖
        check("已迁移后显式滑动保留",
                ReaderSettings.migratePageAnim(0, true) == ReaderSettings.PAGE_ANIM_SLIDE);
        check("已迁移后仿真保持",
                ReaderSettings.migratePageAnim(1, true) == ReaderSettings.PAGE_ANIM_CURL);
        // 字段默认值（新装路径：无 pref 时 load 的起点）即仿真
        check("新装默认值为仿真",
                new ReaderSettings().pageAnim == ReaderSettings.PAGE_ANIM_CURL);

        if (failures > 0) {
            System.out.println("ReaderSettingsMigrationTest FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("ReaderSettingsMigrationTest PASS");
    }
}
