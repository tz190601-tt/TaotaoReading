package com.taotao.reading.reader;

import android.content.Context;
import android.content.SharedPreferences;

import com.taotao.reading.ui.AppThemes;
import com.taotao.reading.ui.Design;
import com.taotao.reading.util.Prefs;

/** 阅读设置：SharedPreferences "reader_settings" 持久化。 */
public class ReaderSettings {
    public float fontSizeSp = 18f;
    public float lineSpacing = 1.7f;      // 行高倍数
    public int marginDp = 20;
    public boolean paragraphSpacing = false;
    public int theme = 0;
    public int pageAnim = 0;              // 0=滑动

    /** {背景, 文字} */
    public static final int[][] THEME_COLORS = {
            {0xFFFFFFFF, 0xFF1F1F1F}, // 纯白
            {0xFFF5EEDA, 0xFF43341C}, // 纸皮黄
            {0xFFDCEBDC, 0xFF22331F}, // 护眼绿
            {0xFFE9E9E9, 0xFF222222}, // 浅灰
            {0xFF121212, 0xFFB5B5B5}, // 夜间
            {0xFFFFF5F8, 0xFF4A3436}, // Kitty 粉白（下标 5，与全局 Kitty 主题联动）
    };
    public static final String[] THEME_NAMES = {"纯白", "纸皮黄", "护眼绿", "浅灰", "夜间", "Kitty 粉白"};

    public int bgColor() { return THEME_COLORS[clampTheme()][0]; }
    public int fgColor() { return THEME_COLORS[clampTheme()][1]; }
    public boolean isDark() { return clampTheme() == 4; }
    private int clampTheme() { return (theme < 0 || theme >= THEME_COLORS.length) ? 0 : theme; }

    public static ReaderSettings load(Context c) {
        ReaderSettings s = new ReaderSettings();
        if (c == null) return s;
        try {
            SharedPreferences sp = c.getSharedPreferences("reader_settings", Context.MODE_PRIVATE);
            s.fontSizeSp = sp.getFloat("fontSizeSp", s.fontSizeSp);
            s.lineSpacing = sp.getFloat("lineSpacing", s.lineSpacing);
            s.marginDp = sp.getInt("marginDp", s.marginDp);
            s.paragraphSpacing = sp.getBoolean("paragraphSpacing", s.paragraphSpacing);
            s.theme = sp.getInt("theme", s.theme);
            // 纸色与全局主题联动规则：仅当 sp 从未存过 "theme" 键（用户从没在设置
            // 面板手动选过纸色）且全局主题为 Kitty 时，默认纸色才跟随为 Kitty 粉白
            // （下标 5）。用户一旦手动选过纸色，save() 会落 "theme" 键，此后永不强改。
            if (!sp.contains("theme")
                    && AppThemes.ID_KITTY.equals(Prefs.getString(c, Design.KEY_THEME, AppThemes.ID_SKY))) {
                s.theme = 5;
            }
            s.pageAnim = sp.getInt("pageAnim", s.pageAnim);
        } catch (Exception ignored) {}
        return s;
    }

    public void save(Context c) {
        if (c == null) return;
        try {
            c.getSharedPreferences("reader_settings", Context.MODE_PRIVATE).edit()
                    .putFloat("fontSizeSp", fontSizeSp)
                    .putFloat("lineSpacing", lineSpacing)
                    .putInt("marginDp", marginDp)
                    .putBoolean("paragraphSpacing", paragraphSpacing)
                    .putInt("theme", theme)
                    .putInt("pageAnim", pageAnim)
                    .apply();
        } catch (Exception ignored) {}
    }
}
