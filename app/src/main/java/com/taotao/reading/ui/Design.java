package com.taotao.reading.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;

import com.taotao.reading.glass.GlassHelper;
import com.taotao.reading.util.Prefs;

/**
 * 全局设计规范：颜色 / 字号阶梯 / 间距 / 圆角统一在此定义，程序化创建的 View 一律取这里的值，
 * 保证全 App 视觉一致。
 *
 * <p>主题架构：{@link #apply(Context)} 先按 {@link #KEY_THEME} 取当前主题
 * （{@link AppThemes}），再决定明暗——主题自带日夜两套色板，明暗一律由
 * 夜间模式设置解析（v1.2.0 起不再有恒深色的「夜间」主题，存量用户在
 * apply 时迁移）。解析出的色板写入下方语义色静态字段，全 App 旧代码
 * 无感；同时把玻璃 tint / 底栏选色写入 {@link GlassHelper} 静态覆盖，让底栏、玻璃条、
 * 弹窗模糊跟随主题。Activity 在 onCreate 调用 apply 后再建 UI；切换主题/日夜后
 * 各 Activity 在 onResume 用自己实例保存的指纹与 {@link #currentStamp} 比对、
 * 不一致时自动 recreate 生效。</p>
 */
public final class Design {

    // 夜间模式取值
    public static final int NIGHT_FOLLOW = 0;
    public static final int NIGHT_LIGHT = 1;
    public static final int NIGHT_DARK = 2;
    public static final String KEY_NIGHT_MODE = "night_mode";

    // 主题
    public static final String KEY_THEME = "app_theme";

    public static boolean dark;

    // ---- 当前主题（apply 时赋值） ----
    public static String themeId = AppThemes.ID_SKY;
    public static String themeName = "晴空";
    /** 卡片描边色；0 = 不描边。 */
    public static int cardStroke;
    /** 当前明暗下解析出的玻璃 tint；0 = 用 GlassHelper 定版 tint。 */
    public static int glassTint;
    /**
     * 主题指纹的用法（1.0 修正）：不再用全局静态记录「最近一次 apply 的指纹」——
     * 任何子 Activity 的 onCreate 调 apply() 都会刷新全局值，导致 MainActivity
     * onResume 时误判「已是最新」而永不重建（换主题回主界面不变装）。
     * 正确做法：每个 Activity 在自己 onCreate 里把 {@link #currentStamp} 存到
     * 实例字段，onResume 时拿实例字段与 currentStamp 比对，不一致才 recreate。
     */

    // ---- 语义色（apply 时按主题+明暗赋值） ----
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
    public static final float TEXT_TITLE = 22f;    // 页标题（大标题）
    public static final float TEXT_HEADING = 17f;  // 区块标题
    public static final float TEXT_BODY = 15f;     // 正文
    public static final float TEXT_SUB = 13f;      // 辅助
    public static final float TEXT_META = 12.5f;   // 次级信息（分组标签/状态行，配 textSecondary）
    public static final float TEXT_CAPTION = 11.5f;// 弱提示

    // ---- 间距（dp）：全 App 只用这组节奏值，禁止页面自写魔法数 ----
    public static final int SPACE_XS = 4;      // 最小间隔（标题与副标题之间等）
    public static final int SPACE_SM = 8;      // 小间隔（行内元素、列表行距）
    public static final int SPACE_ITEM = 12;   // 列表项内距 / 常规间隔
    public static final int SPACE_PAGE = 16;   // 页面左右边距 / 卡片内边距
    public static final int SPACE_SECTION = 24;// 区块间距
    public static final int HEADER_TOP = 10;   // 页头上内距（不含状态栏避让）
    public static final int HEADER_BOTTOM = 6; // 页头下内距
    public static final int ROW_PAD_V = 13;    // 设置行上下内距
    public static final int BTN_PAD_H = 18;    // 按钮左右内距
    public static final int BTN_PAD_V = 11;    // 按钮上下内距
    public static final int DIALOG_PAD_H = 20; // 弹窗卡片左右内距

    // ---- 圆角（dp）：v2.0.0 现代化阶梯——卡片 16 / 小元素 10 / 胶囊全圆角 / 弹窗 24 ----
    public static final int RADIUS_CARD = 16;
    public static final int RADIUS_BUTTON = 12;
    public static final int RADIUS_SMALL = 10;   // 小元素（封面、缩略块）
    public static final int RADIUS_COVER = 10;
    public static final int RADIUS_PILL = 100;   // 胶囊：远超控件半高即视觉全圆角
    public static final int RADIUS_DIALOG = 24;  // 弹窗与底部面板（sheet 时仅顶部两角）
    public static final int DIALOG_PAD_V = 20;   // 弹窗卡片上下内距

    /** 卡片微阴影色（Widgets.cardBg 的底层）：深色主题压黑、浅色主题淡灰，均为低透明度。 */
    public static int cardShadowColor() {
        return dark ? 0x59000000 : 0x14000000;
    }

    private Design() {}

    /** 当前选中的主题定义。 */
    public static AppThemes.ThemeDef currentTheme(Context ctx) {
        return AppThemes.byId(Prefs.getString(ctx, KEY_THEME, AppThemes.ID_SKY));
    }

    /** 解析当前应使用的明暗模式：true=深色（不含主题 forceDark，见 currentStamp）。 */
    public static boolean resolveDark(Context ctx) {
        int mode = Prefs.getInt(ctx, KEY_NIGHT_MODE, NIGHT_FOLLOW);
        if (mode == NIGHT_DARK) return true;
        if (mode == NIGHT_LIGHT) return false;
        int uiMode = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return uiMode == Configuration.UI_MODE_NIGHT_YES;
    }

    /** 按当前 Prefs 计算主题指纹（不改任何状态）：主题 id + 最终明暗。 */
    public static String currentStamp(Context ctx) {
        AppThemes.ThemeDef t = currentTheme(ctx);
        boolean d = t.forceDark || resolveDark(ctx);
        return t.id + "|" + d;
    }

    /**
     * 存量迁移（v1.2.0）：旧版选中已下架「夜间」主题的用户，改存为
     * 默认主题 + 夜间模式深色——视觉结果（恒深色）不变，但此后明暗
     * 只由夜间模式一处控制。apply 是所有 Activity 建 UI 前的必经
     * 入口，在这里迁移保证任何入口冷启都先完成迁移再解析色板。
     */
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

        // 玻璃层覆盖：底栏 / 玻璃条 / 弹窗 tint 与底栏选色跟随主题（0 = 组件定版值）
        GlassHelper.customTint = p.glassTint;
        GlassHelper.tabSelectedColor = p.tabSelected;
        GlassHelper.tabUnselectedColor = p.tabUnselected;
        GlassHelper.tabIndicatorTint = p.tabIndicator;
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
