package com.taotao.wanxiang.ui;

import com.taotao.wanxiang.reader.ReaderSettings;

public final class ThemeFallbackTest {

    private static int failures = 0;

    private ThemeFallbackTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    public static void main(String[] args) {

        check("已移除主题 id 'kitty' 回落默认晴空",
                AppThemes.byId("kitty") == AppThemes.SKY);
        check("未知 id 回落默认晴空",
                AppThemes.byId("no-such-theme") == AppThemes.SKY);
        check("null id 回落默认晴空",
                AppThemes.byId(null) == AppThemes.SKY);
        check("空 id 回落默认晴空",
                AppThemes.byId("") == AppThemes.SKY);

        check("'sky' 命中晴空", AppThemes.byId("sky") == AppThemes.SKY);
        check("注册表只剩晴空一套主题", AppThemes.ALL.length == 1);

        check("'night'（已下架）回落默认晴空",
                AppThemes.byId("night") == AppThemes.SKY);
        check("迁移判定命中 'night'", AppThemes.isLegacyNightTheme("night"));
        check("迁移判定不误伤 'sky'", !AppThemes.isLegacyNightTheme("sky"));
        check("迁移判定不误伤 null", !AppThemes.isLegacyNightTheme(null));
        check("迁移判定不误伤未知 id", !AppThemes.isLegacyNightTheme("kitty"));

        ReaderSettings s = new ReaderSettings();
        s.theme = 5;
        check("纸色下标 5（已移除）回落纯白背景",
                s.bgColor() == ReaderSettings.THEME_COLORS[0][0]);
        check("纸色下标 5 回落纯白文字色",
                s.fgColor() == ReaderSettings.THEME_COLORS[0][1]);
        s.theme = -1;
        check("纸色下标 -1 回落纯白", s.bgColor() == ReaderSettings.THEME_COLORS[0][0]);
        s.theme = 4;
        check("纸色下标 4（夜间）仍精确命中",
                s.bgColor() == ReaderSettings.THEME_COLORS[4][0] && s.isDark());

        if (failures > 0) {
            System.out.println("FAIL: " + failures + " 个断言失败");
            System.exit(1);
        }
        System.out.println("PASS");
    }
}
