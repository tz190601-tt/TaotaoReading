package com.taotao.reading.ui;

import com.taotao.reading.reader.ReaderSettings;

/**
 * 主题兜底的 JVM 自测：覆盖「设备上存着已被移除的主题标识时
 * 升级后必须回落默认主题、不崩不白屏」场景。
 *
 * <p>构建脚本会编译 teststubs 中的 Android 功能桩，并让它优先于
 * android.jar 进入自测 classpath。运行：{@code .\build.ps1 -SkipBuild}。</p>
 */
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
        // --- 全局主题兜底：已移除的 Kitty 标识（旧版用户可能已选中） ---
        check("已移除主题 id 'kitty' 回落默认晴空",
                AppThemes.byId("kitty") == AppThemes.SKY);
        check("未知 id 回落默认晴空",
                AppThemes.byId("no-such-theme") == AppThemes.SKY);
        check("null id 回落默认晴空",
                AppThemes.byId(null) == AppThemes.SKY);
        check("空 id 回落默认晴空",
                AppThemes.byId("") == AppThemes.SKY);

        // --- 现存主题仍可精确命中，注册表只剩晴空一套（v1.2.0） ---
        check("'sky' 命中晴空", AppThemes.byId("sky") == AppThemes.SKY);
        check("注册表只剩晴空一套主题", AppThemes.ALL.length == 1);

        // --- v1.2.0 下架「夜间」主题：回落默认 + 迁移判定命中 ---
        // 旧用户存着 'night' 时：byId 先回落晴空保证不崩/不白屏，
        // Design.apply 再据 isLegacyNightTheme 把存量改存为晴空 +
        // 夜间模式深色（迁移写存走 Prefs，此处只测纯判定逻辑）。
        check("'night'（已下架）回落默认晴空",
                AppThemes.byId("night") == AppThemes.SKY);
        check("迁移判定命中 'night'", AppThemes.isLegacyNightTheme("night"));
        check("迁移判定不误伤 'sky'", !AppThemes.isLegacyNightTheme("sky"));
        check("迁移判定不误伤 null", !AppThemes.isLegacyNightTheme(null));
        check("迁移判定不误伤未知 id", !AppThemes.isLegacyNightTheme("kitty"));

        // --- 阅读纸色兜底：旧版下标 5（已移除的粉白纸色）不得越界崩溃 ---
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
