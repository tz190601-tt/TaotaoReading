package com.taotao.wanxiang.reader;

import android.content.Context;
import android.content.SharedPreferences;

public class ReaderSettings {
    public float fontSizeSp = 18f;
    public float lineSpacing = 1.8f;
    public int marginDp = 20;
    public boolean paragraphSpacing = true;
    public int theme = 0;
    public static final int PAGE_ANIM_SLIDE = 0;
    public static final int PAGE_ANIM_CURL = 1;
    public int pageAnim = PAGE_ANIM_CURL;

    public float brightness = -1f;

    public int fontFamily = 0;

    public boolean eyeCare = false;

    public int themeBeforeEyeCare = 0;

    public int autoReadSpeedIdx = 1;

    public static final int[][] THEME_COLORS = {
            {0xFFFFFFFF, 0xFF1F1F1F},
            {0xFFF5EEDA, 0xFF43341C},
            {0xFFDCEBDC, 0xFF22331F},
            {0xFFE9E9E9, 0xFF222222},
            {0xFF121212, 0xFFB5B5B5},
    };
    public static final String[] THEME_NAMES = {"纯白", "纸皮黄", "护眼绿", "浅灰", "夜间"};

    public static final int EYE_CARE_THEME = 2;
    public static final String[] FONT_NAMES = {"系统默认", "宋体", "等宽"};

    public int bgColor() { return THEME_COLORS[clampTheme()][0]; }
    public int fgColor() { return THEME_COLORS[clampTheme()][1]; }
    public boolean isDark() { return clampTheme() == 4; }
    private int clampTheme() { return (theme < 0 || theme >= THEME_COLORS.length) ? 0 : theme; }

    static final float LEGACY_DEFAULT_LINE_SPACING = 1.7f;

    static final float NEW_DEFAULT_LINE_SPACING = 1.8f;

    public static float migrateLineSpacing(float stored, boolean migrated) {
        if (migrated) return stored;
        return Math.abs(stored - LEGACY_DEFAULT_LINE_SPACING) < 0.001f
                ? NEW_DEFAULT_LINE_SPACING : stored;
    }

    public static boolean migrateParagraphSpacing(boolean stored, boolean migrated) {
        return migrated ? stored : true;
    }

    public static int migratePageAnim(int stored, boolean hasStoredValue) {
        if (!hasStoredValue) return PAGE_ANIM_CURL;
        return stored == PAGE_ANIM_SLIDE ? PAGE_ANIM_SLIDE : PAGE_ANIM_CURL;
    }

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
            boolean hasStoredPageAnim = sp.contains("pageAnim");
            s.pageAnim = sp.getInt("pageAnim", s.pageAnim);
            s.brightness = sp.getFloat("brightness", s.brightness);
            s.fontFamily = sp.getInt("fontFamily", s.fontFamily);
            s.eyeCare = sp.getBoolean("eyeCare", s.eyeCare);
            s.themeBeforeEyeCare = sp.getInt("themeBeforeEyeCare", s.themeBeforeEyeCare);
            s.autoReadSpeedIdx = sp.getInt("autoReadSpeedIdx", s.autoReadSpeedIdx);

            boolean migrated = sp.getBoolean("mig_typo_v108", false);
            if (!migrated) {
                s.lineSpacing = migrateLineSpacing(s.lineSpacing, false);
                s.paragraphSpacing = migrateParagraphSpacing(s.paragraphSpacing, false);
                try {
                    sp.edit().putBoolean("mig_typo_v108", true)
                            .putFloat("lineSpacing", s.lineSpacing)
                            .putBoolean("paragraphSpacing", s.paragraphSpacing)
                            .apply();
                } catch (Exception ignored) {}
            }
            s.pageAnim = migratePageAnim(s.pageAnim, hasStoredPageAnim);
        } catch (Exception ignored) {}

        s.fontSizeSp = clampFloat(s.fontSizeSp, 14f, 26f, 18f);
        s.lineSpacing = clampFloat(s.lineSpacing, 1.2f, 2.2f, 1.8f);
        if (s.marginDp < 8 || s.marginDp > 40) s.marginDp = 20;
        if (s.pageAnim < PAGE_ANIM_SLIDE || s.pageAnim > PAGE_ANIM_CURL) {
            s.pageAnim = PAGE_ANIM_CURL;
        }

        if (Float.isNaN(s.brightness) || Float.isInfinite(s.brightness) || s.brightness > 1f) {
            s.brightness = -1f;
        } else if (s.brightness >= 0f && s.brightness < 0.05f) {
            s.brightness = 0.05f;
        } else if (s.brightness < 0f) {
            s.brightness = -1f;
        }
        if (s.fontFamily < 0 || s.fontFamily >= FONT_NAMES.length) s.fontFamily = 0;
        if (s.themeBeforeEyeCare < 0 || s.themeBeforeEyeCare >= THEME_COLORS.length) {
            s.themeBeforeEyeCare = 0;
        }
        if (s.autoReadSpeedIdx < 0 || s.autoReadSpeedIdx > 2) s.autoReadSpeedIdx = 1;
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
                    .putFloat("brightness", brightness)
                    .putInt("fontFamily", fontFamily)
                    .putBoolean("eyeCare", eyeCare)
                    .putInt("themeBeforeEyeCare", themeBeforeEyeCare)
                    .putInt("autoReadSpeedIdx", autoReadSpeedIdx)
                    .apply();
        } catch (Exception ignored) {}
    }
}
