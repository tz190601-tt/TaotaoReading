package com.taotao.reading.ui;

import com.taotao.reading.reader.ReaderSettings;

/**
 * 主题兜底的 JVM 自测（1.0.5 新增）：覆盖「设备上存着已被移除的主题标识时
 * 升级后必须回落默认主题、不崩不白屏」场景。
 *
 * <p>运行方式（在项目根目录下；AppThemes 静态初始化要调 Color.rgb，
 * android.jar 的桩实现会抛 Stub!，故先编译 teststubs 里的功能桩并让它
 * 在 classpath 上排在 android.jar 之前）：</p>
 * <pre>
 * javac -cp $HOME/tools/android-sdk/platforms/android-35/android.jar \
 *   -d /tmp/theme-fallback-test \
 *   teststubs/android/graphics/Color.java \
 *   app/src/main/java/com/taotao/reading/ui/AppThemes.java \
 *   app/src/main/java/com/taotao/reading/reader/ReaderSettings.java \
 *   app/src/main/java/com/taotao/reading/ui/ThemeFallbackTest.java
 * java -cp /tmp/theme-fallback-test com.taotao.reading.ui.ThemeFallbackTest
 * </pre>
 * 全部断言通过打印 PASS 并以 0 退出；任一失败打印 FAIL 并以 1 退出。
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
        // --- 全局主题兜底：已移除的 Kitty 标识（v1.0.5 前用户可能已选中） ---
        check("已移除主题 id 'kitty' 回落默认晴空",
                AppThemes.byId("kitty") == AppThemes.SKY);
        check("未知 id 回落默认晴空",
                AppThemes.byId("no-such-theme") == AppThemes.SKY);
        check("null id 回落默认晴空",
                AppThemes.byId(null) == AppThemes.SKY);
        check("空 id 回落默认晴空",
                AppThemes.byId("") == AppThemes.SKY);

        // --- 现存主题仍可精确命中，注册表只剩两套 ---
        check("'sky' 命中晴空", AppThemes.byId("sky") == AppThemes.SKY);
        check("'night' 命中夜间", AppThemes.byId("night") == AppThemes.NIGHT);
        check("注册表只剩晴空+夜间两套主题", AppThemes.ALL.length == 2);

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
