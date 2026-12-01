package com.taotao.reading.ui;

import android.graphics.Color;

/**
 * 内置主题注册表：一套主题 = 浅色 + 深色两套完整色板 + 装饰钩子。
 *
 * <p>主题与日夜模式的关系（定版方案）：</p>
 * <ul>
 *   <li>「晴空」「Hello Kitty」自带日夜两套色板，用哪套由现有夜间模式设置
 *       （跟随系统 / 浅色 / 深色）决定，与旧行为一致；</li>
 *   <li>「夜间」主题 forceDark=true：忽略夜间模式设置，恒用其深色板，
 *       适合想长期深色的用户，语义简单自洽。</li>
 * </ul>
 *
 * <p>色板里的 glassTint / tab* 三色：0 表示「用玻璃组件内置定版值」（晴空即现状，
 * 保证默认主题像素级不变）；非 0 时由 {@link Design#apply} 写入
 * {@link com.taotao.reading.glass.GlassHelper} 的静态覆盖，底栏 / 玻璃条 /
 * 弹窗模糊 tint 随之变色。cardStroke=0 表示卡片不描边。</p>
 */
public final class AppThemes {

    public static final String ID_SKY = "sky";
    public static final String ID_NIGHT = "night";
    public static final String ID_KITTY = "kitty";

    /** 一套明暗色板（字段与 Design 的语义色一一对应）。 */
    public static final class Palette {
        public final int bg;
        public final int surface;
        public final int surfaceAlt;
        public final int textPrimary;
        public final int textSecondary;
        public final int textTertiary;
        public final int divider;
        public final int accent;
        public final int accentSoft;
        public final int danger;
        public final int coverFallback;
        /** 玻璃 tint（带 alpha）；0 = 用 GlassHelper 定版 tint。 */
        public final int glassTint;
        /** 卡片描边色；0 = 不描边。 */
        public final int cardStroke;
        /** 底栏选中文字/图标色；0 = 用 GlassTabBar 定版值。 */
        public final int tabSelected;
        /** 底栏未选中文字/图标色；0 = 用 GlassTabBar 定版值。 */
        public final int tabUnselected;
        /** 底栏选中指示器 tint；0 = 用 GlassTabBar 定版值。 */
        public final int tabIndicator;

        Palette(int bg, int surface, int surfaceAlt,
                int textPrimary, int textSecondary, int textTertiary,
                int divider, int accent, int accentSoft, int danger, int coverFallback,
                int glassTint, int cardStroke,
                int tabSelected, int tabUnselected, int tabIndicator) {
            this.bg = bg;
            this.surface = surface;
            this.surfaceAlt = surfaceAlt;
            this.textPrimary = textPrimary;
            this.textSecondary = textSecondary;
            this.textTertiary = textTertiary;
            this.divider = divider;
            this.accent = accent;
            this.accentSoft = accentSoft;
            this.danger = danger;
            this.coverFallback = coverFallback;
            this.glassTint = glassTint;
            this.cardStroke = cardStroke;
            this.tabSelected = tabSelected;
            this.tabUnselected = tabUnselected;
            this.tabIndicator = tabIndicator;
        }
    }

    /** 一套主题的完整定义。 */
    public static final class ThemeDef {
        public final String id;
        public final String name;
        public final String desc;
        /** true 时恒深色（忽略夜间模式设置），只使用 dark 色板。 */
        public final boolean forceDark;
        /** 装饰钩子：Design.DECO_*。 */
        public final int deco;
        public final Palette light;
        public final Palette dark;

        ThemeDef(String id, String name, String desc, boolean forceDark, int deco,
                 Palette light, Palette dark) {
            this.id = id;
            this.name = name;
            this.desc = desc;
            this.forceDark = forceDark;
            this.deco = deco;
            this.light = light;
            this.dark = dark;
        }

        /** 预览卡应展示的色板：强制深色主题展示深色板，其余按当前明暗展示对应板。 */
        public Palette preview(boolean currentlyDark) {
            return (forceDark || currentlyDark) ? dark : light;
        }
    }

    // ---------------------------------------------------------------- 晴空（现状，逐值保持）

    private static final Palette SKY_LIGHT = new Palette(
            Color.rgb(0xF7, 0xF8, 0xFA), Color.WHITE, Color.rgb(0xEE, 0xF1, 0xF5),
            Color.rgb(0x16, 0x20, 0x2E), Color.rgb(0x5A, 0x6A, 0x7E), Color.rgb(0x9A, 0xA7, 0xB8),
            Color.argb(0x14, 0x10, 0x20, 0x40),
            Color.rgb(0x0B, 0x84, 0xC6), Color.argb(0x1F, 0x0B, 0x84, 0xC6),
            Color.rgb(0xD9, 0x3A, 0x31), Color.rgb(0xDD, 0xE6, 0xF0),
            0, 0, 0, 0, 0);

    private static final Palette SKY_DARK = new Palette(
            Color.rgb(0x0E, 0x14, 0x20), Color.rgb(0x17, 0x20, 0x30), Color.rgb(0x1F, 0x2A, 0x3D),
            Color.rgb(0xE9, 0xEF, 0xF7), Color.rgb(0xA7, 0xB4, 0xC6), Color.rgb(0x6E, 0x7E, 0x94),
            Color.argb(0x22, 0xFF, 0xFF, 0xFF),
            Color.rgb(0x4F, 0xC3, 0xE8), Color.argb(0x2E, 0x4F, 0xC3, 0xE8),
            Color.rgb(0xFF, 0x7A, 0x72), Color.rgb(0x24, 0x33, 0x4D),
            0, 0, 0, 0, 0);

    // ---------------------------------------------------------------- 夜间（恒深色，午夜蓝黑）

    private static final Palette NIGHT_PALETTE = new Palette(
            Color.rgb(0x0A, 0x0D, 0x12), Color.rgb(0x13, 0x19, 0x22), Color.rgb(0x1C, 0x24, 0x2F),
            Color.rgb(0xE8, 0xED, 0xF3), Color.rgb(0x9A, 0xA7, 0xB8), Color.rgb(0x67, 0x75, 0x8A),
            Color.argb(0x1F, 0xFF, 0xFF, 0xFF),
            Color.rgb(0x6F, 0xB7, 0xE8), Color.argb(0x2E, 0x6F, 0xB7, 0xE8),
            Color.rgb(0xFF, 0x7A, 0x72), Color.rgb(0x1C, 0x25, 0x31),
            0x730D1420, 0, 0, 0, 0);

    // ---------------------------------------------------------------- Hello Kitty（粉白奶油 / 深梅夜）

    private static final Palette KITTY_LIGHT = new Palette(
            Color.rgb(0xFF, 0xF7, 0xF9), Color.WHITE, Color.rgb(0xFD, 0xEC, 0xEF),
            Color.rgb(0x4A, 0x34, 0x36), Color.rgb(0x8A, 0x6D, 0x70), Color.rgb(0xC0, 0x9A, 0xA1),
            Color.argb(0x2E, 0xE8, 0x8A, 0xA8),
            Color.rgb(0xEF, 0x5E, 0x93), Color.argb(0x26, 0xEF, 0x5E, 0x93),
            Color.rgb(0xDE, 0x5D, 0x54), Color.rgb(0xFB, 0xDC, 0xE6),
            0x7AFFD9E6, 0xFFF2C4D5,
            0xFF7A2E4A, 0x8C7A2E4A, 0x2BF06292);

    private static final Palette KITTY_DARK = new Palette(
            Color.rgb(0x26, 0x19, 0x1E), Color.rgb(0x2F, 0x21, 0x26), Color.rgb(0x3C, 0x2B, 0x32),
            Color.rgb(0xF8, 0xE9, 0xED), Color.rgb(0xCD, 0xA9, 0xB2), Color.rgb(0x9A, 0x7A, 0x83),
            Color.argb(0x24, 0xFF, 0xD3, 0xE0),
            Color.rgb(0xFF, 0x9E, 0xBB), Color.argb(0x30, 0xFF, 0x9E, 0xBB),
            Color.rgb(0xFF, 0x9A, 0x94), Color.rgb(0x47, 0x31, 0x3A),
            0x80402A35, 0xFF5A3D47,
            0xFFFFFFFF, 0x8CFFFFFF, 0x2EFF9EBB);

    // ---------------------------------------------------------------- 注册表

    public static final ThemeDef SKY = new ThemeDef(ID_SKY, "晴空",
            "清爽的蓝色液态玻璃，默认之选", false, Design.DECO_NONE, SKY_LIGHT, SKY_DARK);
    public static final ThemeDef NIGHT = new ThemeDef(ID_NIGHT, "夜间",
            "恒深色的午夜蓝黑，护眼省电", true, Design.DECO_NONE, NIGHT_PALETTE, NIGHT_PALETTE);
    public static final ThemeDef KITTY = new ThemeDef(ID_KITTY, "Hello Kitty",
            "粉白奶油配色，蝴蝶结与小猫点缀", false, Design.DECO_KITTY, KITTY_LIGHT, KITTY_DARK);

    public static final ThemeDef[] ALL = {SKY, NIGHT, KITTY};

    private AppThemes() {}

    public static ThemeDef byId(String id) {
        if (id != null) {
            for (ThemeDef t : ALL) {
                if (t.id.equals(id)) return t;
            }
        }
        return SKY;
    }
}
