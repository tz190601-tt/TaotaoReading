package com.taotao.wanxiang.ui;

import android.graphics.Color;

public final class AppThemes {

    public static final String ID_SKY = "sky";

    public static final String ID_NIGHT = "night";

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

        public final int glassTint;

        public final int cardStroke;

        public final int tabSelected;

        public final int tabUnselected;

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

    public static final class ThemeDef {
        public final String id;
        public final String name;
        public final String desc;

        public final boolean forceDark;
        public final Palette light;
        public final Palette dark;

        ThemeDef(String id, String name, String desc, boolean forceDark,
                 Palette light, Palette dark) {
            this.id = id;
            this.name = name;
            this.desc = desc;
            this.forceDark = forceDark;
            this.light = light;
            this.dark = dark;
        }

        public Palette preview(boolean currentlyDark) {
            return (forceDark || currentlyDark) ? dark : light;
        }
    }

    private static final Palette SKY_LIGHT = new Palette(
            Color.rgb(0xF7, 0xF8, 0xFA), Color.WHITE, Color.rgb(0xEE, 0xF1, 0xF5),
            Color.rgb(0x16, 0x20, 0x2E), Color.rgb(0x5A, 0x6A, 0x7E), Color.rgb(0x5F, 0x71, 0x89),
            Color.argb(0x14, 0x10, 0x20, 0x40),
            Color.rgb(0x0A, 0x6F, 0xA8), Color.argb(0x1F, 0x0A, 0x6F, 0xA8),
            Color.rgb(0xD9, 0x3A, 0x31), Color.rgb(0xDD, 0xE6, 0xF0),
            0, Color.argb(0x1F, 0x10, 0x20, 0x40), 0, 0, Color.argb(0xD9, 0xFF, 0xFF, 0xFF));

    private static final Palette SKY_DARK = new Palette(
            Color.rgb(0x0E, 0x14, 0x20), Color.rgb(0x17, 0x20, 0x30), Color.rgb(0x1F, 0x2A, 0x3D),
            Color.rgb(0xE9, 0xEF, 0xF7), Color.rgb(0xA7, 0xB4, 0xC6), Color.rgb(0x84, 0x96, 0xAE),
            Color.argb(0x22, 0xFF, 0xFF, 0xFF),
            Color.rgb(0x4F, 0xC3, 0xE8), Color.argb(0x2E, 0x4F, 0xC3, 0xE8),
            Color.rgb(0xFF, 0x7A, 0x72), Color.rgb(0x24, 0x33, 0x4D),
            0, Color.argb(0x2E, 0xFF, 0xFF, 0xFF), 0, 0, Color.argb(0x33, 0xFF, 0xFF, 0xFF));

    public static final ThemeDef SKY = new ThemeDef(ID_SKY, "晴空",
            "清爽的蓝色液态玻璃，默认之选", false, SKY_LIGHT, SKY_DARK);

    public static final ThemeDef[] ALL = {SKY};

    private AppThemes() {}

    public static boolean isLegacyNightTheme(String id) {
        return ID_NIGHT.equals(id);
    }

    public static ThemeDef byId(String id) {
        if (id != null) {
            for (ThemeDef t : ALL) {
                if (t.id.equals(id)) return t;
            }
        }
        return SKY;
    }
}
