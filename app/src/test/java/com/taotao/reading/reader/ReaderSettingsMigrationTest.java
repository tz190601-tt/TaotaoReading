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

        if (failures > 0) {
            System.out.println("ReaderSettingsMigrationTest FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("ReaderSettingsMigrationTest PASS");
    }
}
