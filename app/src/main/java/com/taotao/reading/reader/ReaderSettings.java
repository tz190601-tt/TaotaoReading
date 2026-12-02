package com.taotao.reading.reader;

import android.content.Context;
import android.content.SharedPreferences;

/** 阅读设置：SharedPreferences "reader_settings" 持久化。 */
public class ReaderSettings {
    public float fontSizeSp = 18f;
    public float lineSpacing = 1.8f;      // 行高倍数（v1.0.8 默认 1.7 -> 1.8，QQ 阅读式松行距）
    public int marginDp = 20;
    public boolean paragraphSpacing = true; // v1.0.8 默认开：段距约半行，计入分页
    public int theme = 0;
    public static final int PAGE_ANIM_SLIDE = 0;  // 滑动
    public static final int PAGE_ANIM_CURL = 1;   // 仿真（卷页）
    public int pageAnim = PAGE_ANIM_CURL;         // 新装默认仿真；存量值原样保留
    /** 窗口亮度覆盖：-1 = 跟随系统；0.05..1 = 手动值（v1.0.8 新增）。 */
    public float brightness = -1f;
    /** 字体：0=系统默认 1=宋体(serif) 2=等宽(monospace)（v1.0.8 新增）。 */
    public int fontFamily = 0;
    /** 护眼模式开（纸色被切到护眼绿预设）（v1.0.8 新增）。 */
    public boolean eyeCare = false;
    /** 开护眼前的纸色下标，关护眼时恢复（v1.0.8 新增）。 */
    public int themeBeforeEyeCare = 0;
    /** 自动阅读速度：0=慢 1=标准 2=快。 */
    public int autoReadSpeedIdx = 1;

    /** {背景, 文字} */
    public static final int[][] THEME_COLORS = {
            {0xFFFFFFFF, 0xFF1F1F1F}, // 纯白
            {0xFFF5EEDA, 0xFF43341C}, // 纸皮黄
            {0xFFDCEBDC, 0xFF22331F}, // 护眼绿
            {0xFFE9E9E9, 0xFF222222}, // 浅灰
            {0xFF121212, 0xFFB5B5B5}, // 夜间
    };
    public static final String[] THEME_NAMES = {"纯白", "纸皮黄", "护眼绿", "浅灰", "夜间"};
    /** 护眼预设 = 护眼绿的下标。 */
    public static final int EYE_CARE_THEME = 2;
    public static final String[] FONT_NAMES = {"系统默认", "宋体", "等宽"};

    public int bgColor() { return THEME_COLORS[clampTheme()][0]; }
    public int fgColor() { return THEME_COLORS[clampTheme()][1]; }
    public boolean isDark() { return clampTheme() == 4; }
    private int clampTheme() { return (theme < 0 || theme >= THEME_COLORS.length) ? 0 : theme; }

    // ------------------------------------------------------------------
    // v1.0.8 排版默认值迁移（纯逻辑，可 JVM 自测）
    // ------------------------------------------------------------------

    /** 旧版行距默认值；存量值恰等于它 = 与「从未显式改过」不可区分。 */
    static final float LEGACY_DEFAULT_LINE_SPACING = 1.7f;
    /** v1.0.8 新行距默认值。 */
    static final float NEW_DEFAULT_LINE_SPACING = 1.8f;

    /**
     * 行距迁移：未迁移过且存量恰为旧默认（视为未显式改过）时采用新默认；
     * 其余（已迁移、或用户显式选过的值）原样保留。
     */
    public static float migrateLineSpacing(float stored, boolean migrated) {
        if (migrated) return stored;
        return Math.abs(stored - LEGACY_DEFAULT_LINE_SPACING) < 0.001f
                ? NEW_DEFAULT_LINE_SPACING : stored;
    }

    /**
     * 段距迁移：段距开关从未在任何 UI 出现过（不存在用户显式选择），
     * 未迁移时一律采用新默认「开」；已迁移后尊重存量值。
     */
    public static boolean migrateParagraphSpacing(boolean stored, boolean migrated) {
        return migrated ? stored : true;
    }

    /**
     * 翻页模式兼容：只有确实没有存量 key 的新装才使用新默认「仿真」；
     * 已存在的 0/1 均视为用户偏好原样保留，避免升级强改显式选择。
     */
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
            // v1.0.8 排版迁移（一次性）：只动「与旧默认不可区分」的值，
            // 用户显式改过的行距保留；迁移后落盘打标，之后不再干预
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
        // 持久化值防篡改/防旧版异常数据：夹回设置面板的合法范围，
        // 否则负字号/超大行距会让分页得到空页、阅读页全白（theme 已有 clampTheme）
        // 范围与设置面板 SeekBar 一致：字号 14~26、行距 1.2~2.2、边距 8~40
        s.fontSizeSp = clampFloat(s.fontSizeSp, 14f, 26f, 18f);
        s.lineSpacing = clampFloat(s.lineSpacing, 1.2f, 2.2f, 1.8f);
        if (s.marginDp < 8 || s.marginDp > 40) s.marginDp = 20;
        if (s.pageAnim < PAGE_ANIM_SLIDE || s.pageAnim > PAGE_ANIM_CURL) {
            s.pageAnim = PAGE_ANIM_CURL;
        }
        // 亮度：NaN/Inf/>1 回落跟随系统（-1）；手动值不得低于 0.05（0 是黑屏）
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
