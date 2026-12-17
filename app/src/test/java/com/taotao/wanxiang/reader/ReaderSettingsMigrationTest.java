package com.taotao.wanxiang.reader;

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

        check("旧默认行距迁到 1.8",
                Math.abs(ReaderSettings.migrateLineSpacing(1.7f, false) - 1.8f) < 0.001f);

        check("显式行距 1.5 保留",
                Math.abs(ReaderSettings.migrateLineSpacing(1.5f, false) - 1.5f) < 0.001f);
        check("显式行距 2.0 保留",
                Math.abs(ReaderSettings.migrateLineSpacing(2.0f, false) - 2.0f) < 0.001f);

        check("已迁移后 1.7 不再被改",
                Math.abs(ReaderSettings.migrateLineSpacing(1.7f, true) - 1.7f) < 0.001f);
        check("已迁移后 1.8 保持",
                Math.abs(ReaderSettings.migrateLineSpacing(1.8f, true) - 1.8f) < 0.001f);

        check("未迁移段距默认开（存量关）", ReaderSettings.migrateParagraphSpacing(false, false));
        check("未迁移段距默认开（存量开）", ReaderSettings.migrateParagraphSpacing(true, false));

        check("已迁移段距尊重关", !ReaderSettings.migrateParagraphSpacing(false, true));
        check("已迁移段距尊重开", ReaderSettings.migrateParagraphSpacing(true, true));

        check("新装无存量值默认仿真",
                ReaderSettings.migratePageAnim(0, false) == ReaderSettings.PAGE_ANIM_CURL);
        check("存量显式滑动保留",
                ReaderSettings.migratePageAnim(0, true) == ReaderSettings.PAGE_ANIM_SLIDE);
        check("存量仿真保留",
                ReaderSettings.migratePageAnim(1, true) == ReaderSettings.PAGE_ANIM_CURL);
        check("非法存量翻页值回落仿真",
                ReaderSettings.migratePageAnim(2, true) == ReaderSettings.PAGE_ANIM_CURL);

        check("新装默认值为仿真",
                new ReaderSettings().pageAnim == ReaderSettings.PAGE_ANIM_CURL);
        check("自动阅读速度默认标准", new ReaderSettings().autoReadSpeedIdx == 1);
        check("自动阅读慢档 12 秒", AutoReadPolicy.intervalMs(0) == 12000L);
        check("自动阅读快档 5 秒", AutoReadPolicy.intervalMs(2) == 5000L);
        check("自动阅读非法速度回落标准", AutoReadPolicy.intervalMs(99) == 8000L);
        check("自动阅读速度循环", AutoReadPolicy.nextSpeed(2) == 0);

        if (failures > 0) {
            System.out.println("ReaderSettingsMigrationTest FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("ReaderSettingsMigrationTest PASS");
    }
}
