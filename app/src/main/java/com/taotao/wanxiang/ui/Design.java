package com.taotao.wanxiang.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;

import com.taotao.wanxiang.glass.GlassHelper;
import com.taotao.wanxiang.util.Prefs;

public final class Design {

    public static final int NIGHT_FOLLOW = 0;
    public static final int NIGHT_LIGHT = 1;
    public static final int NIGHT_DARK = 2;
    public static final String KEY_NIGHT_MODE = "night_mode";

    public static final String KEY_THEME = "app_theme";

    public static boolean dark;

    public static String themeId = AppThemes.ID_SKY;
    public static String themeName = "晴空";

    public static int cardStroke;

    public static int glassTint;

    public static int bg;
    public static int surface;
    public static int surfaceAlt;
    public static int textPrimary;
    public static int textSecondary;
    public static int textTertiary;
    public static int divider;
    public static int accent;
    public static int accentSoft;
    public static int danger;
    public static int coverFallback;

    public static final float TEXT_TITLE = 26f;
    public static final float TEXT_HEADING = 18f;
    public static final float TEXT_BODY = 15f;
    public static final float TEXT_SUB = 13f;
    public static final float TEXT_META = 12.5f;
    public static final float TEXT_CAPTION = 11.5f;

    public static final int SPACE_XS = 4;
    public static final int SPACE_SM = 8;
    public static final int SPACE_ITEM = 12;
    public static final int SPACE_PAGE = 18;
    public static final int SPACE_SECTION = 24;
    public static final int HEADER_TOP = 10;
    public static final int HEADER_BOTTOM = 6;
    public static final int ROW_PAD_V = 14;
    public static final int BTN_PAD_H = 18;
    public static final int BTN_PAD_V = 11;
    public static final int DIALOG_PAD_H = 20;

    public static final int RADIUS_CARD = 20;
    public static final int RADIUS_BUTTON = 14;
    public static final int RADIUS_SMALL = 10;
    public static final int RADIUS_COVER = 12;
    public static final int RADIUS_PILL = 100;
    public static final int RADIUS_DIALOG = 24;
    public static final int CHIP_MIN_HEIGHT = 36;
    public static final int ICON_TILE = 40;
    public static final int BOTTOM_CLEARANCE = 20;
    public static final int HEADER_ACTION = 44;
    public static final int HEADER_ACTION_GAP = 8;
    public static final int HEADER_ACTION_ICON = 22;
    public static final int DIALOG_PAD_V = 20;

    public static int cardShadowColor() {
        return dark ? 0x26000000 : 0x0C102040;
    }

    private Design() {}

    public static AppThemes.ThemeDef currentTheme(Context ctx) {
        return AppThemes.byId(Prefs.getString(ctx, KEY_THEME, AppThemes.ID_SKY));
    }

    public static boolean resolveDark(Context ctx) {
        int mode = Prefs.getInt(ctx, KEY_NIGHT_MODE, NIGHT_FOLLOW);
        if (mode == NIGHT_DARK) return true;
        if (mode == NIGHT_LIGHT) return false;
        int uiMode = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return uiMode == Configuration.UI_MODE_NIGHT_YES;
    }

    public static String currentStamp(Context ctx) {
        AppThemes.ThemeDef t = currentTheme(ctx);
        boolean d = t.forceDark || resolveDark(ctx);
        return t.id + "|" + d;
    }

    private static void migrateLegacyNightTheme(Context ctx) {
        if (AppThemes.isLegacyNightTheme(Prefs.getString(ctx, KEY_THEME, AppThemes.ID_SKY))) {
            Prefs.putString(ctx, KEY_THEME, AppThemes.ID_SKY);
            Prefs.putInt(ctx, KEY_NIGHT_MODE, NIGHT_DARK);
        }
    }

    public static void apply(Context ctx) {
        migrateLegacyNightTheme(ctx);
        AppThemes.ThemeDef theme = currentTheme(ctx);
        themeId = theme.id;
        themeName = theme.name;
        dark = theme.forceDark || resolveDark(ctx);

        AppThemes.Palette p = dark ? theme.dark : theme.light;
        bg = p.bg;
        surface = p.surface;
        surfaceAlt = p.surfaceAlt;
        textPrimary = p.textPrimary;
        textSecondary = p.textSecondary;
        textTertiary = p.textTertiary;
        divider = p.divider;
        accent = p.accent;
        accentSoft = p.accentSoft;
        danger = p.danger;
        coverFallback = p.coverFallback;
        cardStroke = p.cardStroke;
        glassTint = p.glassTint;

        GlassHelper.customTint = p.glassTint;
        GlassHelper.tabSelectedColor = p.tabSelected != 0 ? p.tabSelected : p.accent;
        GlassHelper.tabUnselectedColor = p.tabUnselected != 0 ? p.tabUnselected : p.textSecondary;
        GlassHelper.tabIndicatorTint = p.tabIndicator;
    }

    public static int[] coverGradient(String seed) {
        int h = seed == null ? 0 : seed.hashCode();
        float hue = ((h % 360) + 360) % 360;

        int c1 = Color.HSVToColor(new float[]{hue, 0.55f, dark ? 0.40f : 0.52f});
        int c2 = Color.HSVToColor(new float[]{(hue + 40) % 360, 0.65f, dark ? 0.26f : 0.38f});
        return new int[]{c1, c2};
    }
}
