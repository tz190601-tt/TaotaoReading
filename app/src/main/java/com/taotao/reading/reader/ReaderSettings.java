package com.taotao.reading.reader;

import android.content.Context;
import android.content.SharedPreferences;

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
    };
    public static final String[] THEME_NAMES = {"纯白", "纸皮黄", "护眼绿", "浅灰", "夜间"};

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
            s.pageAnim = sp.getInt("pageAnim", s.pageAnim);
        } catch (Exception ignored) {}
        // 持久化值防篡改/防旧版异常数据：夹回设置面板的合法范围，
        // 否则负字号/超大行距会让分页得到空页、阅读页全白（theme 已有 clampTheme）
        // 范围与设置面板 SeekBar 一致：字号 14~26、行距 1.2~2.2、边距 8~40
        s.fontSizeSp = clampFloat(s.fontSizeSp, 14f, 26f, 18f);
        s.lineSpacing = clampFloat(s.lineSpacing, 1.2f, 2.2f, 1.7f);
        if (s.marginDp < 8 || s.marginDp > 40) s.marginDp = 20;
        if (s.pageAnim < 0 || s.pageAnim > 2) s.pageAnim = 0;
        return s;
    }

    private static float clampFloat(float v, float min, float max, float fallback) {
        if (Float.isNaN(v) || Float.isInfinite(v)) return fallback;
        return Math.max(min, Math.min(max, v));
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
