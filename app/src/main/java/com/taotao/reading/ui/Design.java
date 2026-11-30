package com.taotao.reading.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;

import com.taotao.reading.util.Prefs;

/**
 * 全局设计规范：颜色 / 字号阶梯 / 间距 / 圆角统一在此定义，程序化创建的 View 一律取这里的值，
 * 保证全 App 视觉一致。日/夜由 {@link #apply(Context)} 按设置（跟随系统/浅色/深色）解析一次，
 * Activity 在 onCreate 调用 apply 后再建 UI；切换主题时 recreate 生效。
 */
public final class Design {

    // 夜间模式取值
    public static final int NIGHT_FOLLOW = 0;
    public static final int NIGHT_LIGHT = 1;
    public static final int NIGHT_DARK = 2;
    public static final String KEY_NIGHT_MODE = "night_mode";
    public static final String KEY_MATERIAL = "glass_material"; // 0=背景模糊 1=半透明
    public static final int MATERIAL_BLUR = 0;
    public static final int MATERIAL_TRANSLUCENT = 1;

    public static boolean dark;

    // ---- 语义色（apply 时按明暗赋值） ----
    public static int bg;            // 页面背景
    public static int surface;       // 卡片/条面
    public static int surfaceAlt;    // 次级面（输入框、未选中块）
    public static int textPrimary;   // 主文字
    public static int textSecondary; // 次文字
    public static int textTertiary;  // 弱文字
    public static int divider;       // 分隔线
    public static int accent;        // 品牌色
    public static int accentSoft;    // 品牌色浅底
    public static int danger;        // 危险操作
    public static int coverFallback; // 封面占位基色

    // ---- 字号阶梯（sp） ----
    public static final float TEXT_TITLE = 22f;    // 页标题
    public static final float TEXT_HEADING = 17f;  // 区块标题
    public static final float TEXT_BODY = 15f;     // 正文
    public static final float TEXT_SUB = 13f;      // 辅助
    public static final float TEXT_CAPTION = 11.5f;// 弱提示

    // ---- 间距（dp） ----
    public static final int SPACE_PAGE = 16;   // 页面左右边距
    public static final int SPACE_ITEM = 12;   // 列表项内距
    public static final int SPACE_SECTION = 24;// 区块间距

    // ---- 圆角（dp） ----
    public static final int RADIUS_CARD = 14;
    public static final int RADIUS_BUTTON = 12;
    public static final int RADIUS_COVER = 6;

    private Design() {}

    /** 解析当前应使用的明暗模式：true=深色。 */
    public static boolean resolveDark(Context ctx) {
        int mode = Prefs.getInt(ctx, KEY_NIGHT_MODE, NIGHT_FOLLOW);
        if (mode == NIGHT_DARK) return true;
        if (mode == NIGHT_LIGHT) return false;
        int uiMode = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return uiMode == Configuration.UI_MODE_NIGHT_YES;
    }

    public static void apply(Context ctx) {
        dark = resolveDark(ctx);
        if (dark) {
            bg = Color.rgb(0x0E, 0x14, 0x20);
            surface = Color.rgb(0x17, 0x20, 0x30);
            surfaceAlt = Color.rgb(0x1F, 0x2A, 0x3D);
            textPrimary = Color.rgb(0xE9, 0xEF, 0xF7);
            textSecondary = Color.rgb(0xA7, 0xB4, 0xC6);
            textTertiary = Color.rgb(0x6E, 0x7E, 0x94);
            divider = Color.argb(0x22, 0xFF, 0xFF, 0xFF);
            accent = Color.rgb(0x4F, 0xC3, 0xE8);
            accentSoft = Color.argb(0x2E, 0x4F, 0xC3, 0xE8);
            danger = Color.rgb(0xFF, 0x7A, 0x72);
            coverFallback = Color.rgb(0x24, 0x33, 0x4D);
        } else {
            bg = Color.rgb(0xF7, 0xF8, 0xFA);
            surface = Color.WHITE;
            textPrimary = Color.rgb(0x16, 0x20, 0x2E);
            surfaceAlt = Color.rgb(0xEE, 0xF1, 0xF5);
            textSecondary = Color.rgb(0x5A, 0x6A, 0x7E);
            textTertiary = Color.rgb(0x9A, 0xA7, 0xB8);
            divider = Color.argb(0x14, 0x10, 0x20, 0x40);
            accent = Color.rgb(0x0B, 0x84, 0xC6);
            accentSoft = Color.argb(0x1F, 0x0B, 0x84, 0xC6);
            danger = Color.rgb(0xD9, 0x3A, 0x31);
            coverFallback = Color.rgb(0xDD, 0xE6, 0xF0);
        }
    }

    public static boolean materialBlur(Context ctx) {
        return Prefs.getInt(ctx, KEY_MATERIAL, MATERIAL_BLUR) == MATERIAL_BLUR;
    }

    /** 给定种子字符串生成稳定的封面渐变色对（占位封面用）。 */
    public static int[] coverGradient(String seed) {
        int h = seed == null ? 0 : seed.hashCode();
        float hue = ((h % 360) + 360) % 360;
        // 避开过艳的纯红，整体压低明度显高级
        int c1 = Color.HSVToColor(new float[]{hue, 0.45f, dark ? 0.42f : 0.62f});
        int c2 = Color.HSVToColor(new float[]{(hue + 40) % 360, 0.55f, dark ? 0.28f : 0.45f});
        return new int[]{c1, c2};
    }
}
