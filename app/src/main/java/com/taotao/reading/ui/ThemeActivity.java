package com.taotao.reading.ui;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.taotao.reading.R;
import com.taotao.reading.util.Dimen;
import com.taotao.reading.util.Prefs;

/** 主题选择：三张主题预览卡，点选即写入 Prefs 并 recreate 立即换装。 */
public class ThemeActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Design.apply(this);
        setTheme(Design.dark ? R.style.AppTheme_Dark : R.style.AppTheme);
        super.onCreate(savedInstanceState);
        setupEdgeToEdge();
        buildUi();
    }

    private void setupEdgeToEdge() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            // 先强制安装 DecorView，避免 setContentView 前 getInsetsController 抛 NPE（同 BookDetailActivity）
            w.getDecorView();
            if (w.getInsetsController() != null) {
                int light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                w.getInsetsController().setSystemBarsAppearance(Design.dark ? 0 : light, light);
            }
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (!Design.dark) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            w.getDecorView().setSystemUiVisibility(flags);
        }
        w.setStatusBarColor(android.graphics.Color.TRANSPARENT);
        w.setNavigationBarColor(android.graphics.Color.TRANSPARENT);
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Design.bg);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int padH = Dimen.dp(this, Design.SPACE_PAGE);
        content.setPadding(padH, Dimen.dp(this, 12), padH, Dimen.dp(this, 32));
        scroll.addView(content);
        root.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // 顶部栏：返回 + 标题
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(padH, Dimen.dp(this, 8), padH, Dimen.dp(this, 8));
        ImageView back = new ImageView(this);
        back.setImageDrawable(Icons.of(this, Icons.BACK, Design.textPrimary, 22));
        back.setBackground(Widgets.pressBg(this, Design.surfaceAlt, 20));
        int bp = Dimen.dp(this, 9);
        back.setPadding(bp, bp, bp, bp);
        back.setClickable(true);
        back.setOnClickListener(v -> finish());
        topBar.addView(back, new LinearLayout.LayoutParams(Dimen.dp(this, 40), Dimen.dp(this, 40)));
        TextView title = Widgets.text(this, "主题", Design.TEXT_HEADING, Design.textPrimary, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Dimen.dp(this, Design.SPACE_ITEM);
        topBar.addView(title, tlp);
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        topLp.gravity = Gravity.TOP;
        root.addView(topBar, topLp);

        TextView desc = Widgets.text(this, "选择全局配色与装饰，立即生效",
                Design.TEXT_SUB, Design.textSecondary, false);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Dimen.dp(this, 2);
        content.addView(desc, dlp);

        // 主题卡列表：抵到页面边距外侧，卡片自带 SPACE_PAGE 左右边距
        LinearLayout cardsBox = new LinearLayout(this);
        cardsBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cblp.leftMargin = -padH;
        cblp.rightMargin = -padH;
        content.addView(cardsBox, cblp);

        String currentId = Design.currentTheme(this).id;
        for (AppThemes.ThemeDef def : AppThemes.ALL) {
            cardsBox.addView(themeCard(def, def.id.equals(currentId)));
        }

        setContentView(root);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                top = insets.getInsets(WindowInsets.Type.statusBars()).top;
                bottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            topBar.setPadding(padH, top + Dimen.dp(this, 8), padH, Dimen.dp(this, 8));
            content.setPadding(padH, top + Dimen.dp(this, 64), padH, Dimen.dp(this, 32) + bottom);
            return insets;
        });
        root.requestApplyInsets();
    }

    // ------------------------------------------------------------------ 主题卡

    private LinearLayout themeCard(final AppThemes.ThemeDef def, final boolean current) {
        AppThemes.Palette palette = def.preview(Design.dark);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Widgets.pressBg(this, Design.surface, Design.RADIUS_CARD));
        int pad = Dimen.dp(this, Design.SPACE_PAGE);
        card.setPadding(pad, pad, pad, pad);
        card.setClickable(true);
        card.setOnClickListener(v -> {
            if (current) {
                Widgets.toast(this, "已是当前主题");
            } else {
                Prefs.putString(this, Design.KEY_THEME, def.id);
                Widgets.toast(this, "已切换到「" + def.name + "」");
                recreate();
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = Dimen.dp(this, Design.SPACE_PAGE);
        clp.rightMargin = Dimen.dp(this, Design.SPACE_PAGE);
        clp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        card.setLayoutParams(clp);

        card.addView(previewArea(def, palette));

        // 名称行：（Kitty 卡先放新版猫脸小图，与空状态插图同一造型）+ 名称 + 当前主题的选中标记
        LinearLayout nameRow = new LinearLayout(this);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        if (def.deco == Design.DECO_KITTY) {
            ImageView cat = new ImageView(this);
            cat.setImageDrawable(DecoArt.catFace(this, 30));
            LinearLayout.LayoutParams catLp = new LinearLayout.LayoutParams(
                    Dimen.dp(this, 30), Dimen.dp(this, 30));
            catLp.rightMargin = Dimen.dp(this, Design.SPACE_SM);
            nameRow.addView(cat, catLp);
        }
        TextView name = Widgets.text(this, def.name, Design.TEXT_HEADING, Design.textPrimary, true);
        nameRow.addView(name, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (current) {
            nameRow.addView(checkBadge());
        }
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        card.addView(nameRow, nlp);

        TextView desc = Widgets.text(this, def.desc, Design.TEXT_SUB, Design.textSecondary, false);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Dimen.dp(this, Design.SPACE_XS);
        card.addView(desc, dlp);
        return card;
    }

    /** 选中标记：accent 色圆底 + 白色对勾。 */
    private FrameLayout checkBadge() {
        FrameLayout badge = new FrameLayout(this);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Design.accent);
        badge.setBackground(circle);
        ImageView check = new ImageView(this);
        check.setImageDrawable(Icons.of(this, Icons.CHECK, Color.WHITE, 12));
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(
                Dimen.dp(this, 12), Dimen.dp(this, 12));
        ilp.gravity = Gravity.CENTER;
        badge.addView(check, ilp);
        badge.setLayoutParams(new LinearLayout.LayoutParams(Dimen.dp(this, 20), Dimen.dp(this, 20)));
        return badge;
    }

    // ------------------------------------------------------------------ 预览区

    private FrameLayout previewArea(AppThemes.ThemeDef def, AppThemes.Palette palette) {
        FrameLayout preview = new FrameLayout(this);
        preview.setBackground(Widgets.roundedBg(palette.bg, 10, this));
        preview.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Dimen.dp(this, 96)));

        // 预览区实际宽度 = 屏幕宽 - 页面边距*2 - 卡片内边距*2，据此算迷你卡与文字条的相对宽度
        int previewW = getResources().getDisplayMetrics().widthPixels
                - Dimen.dp(this, Design.SPACE_PAGE) * 4;
        int inset = Dimen.dp(this, Design.SPACE_ITEM);
        int miniW = Math.round(previewW * 0.62f);
        int miniInnerW = miniW - Dimen.dp(this, Design.SPACE_ITEM) * 2;

        // 迷你卡片：文字条 + 胶囊按钮，模拟一页内容的缩影
        LinearLayout mini = new LinearLayout(this);
        mini.setOrientation(LinearLayout.VERTICAL);
        mini.setBackground(shape(palette.surface, 8, 0));
        int mp = Dimen.dp(this, Design.SPACE_ITEM);
        mini.setPadding(mp, mp, mp, mp);
        View bar1 = new View(this);
        bar1.setBackground(shape(palette.textPrimary, 4, 0));
        mini.addView(bar1, new LinearLayout.LayoutParams(
                Math.round(miniInnerW * 0.45f), Dimen.dp(this, 8)));
        View bar2 = new View(this);
        bar2.setBackground(shape(palette.textSecondary, 3, 0));
        LinearLayout.LayoutParams b2lp = new LinearLayout.LayoutParams(
                Math.round(miniInnerW * 0.65f), Dimen.dp(this, 6));
        b2lp.topMargin = Dimen.dp(this, Design.SPACE_SM);
        mini.addView(bar2, b2lp);
        View capsule = new View(this);
        capsule.setBackground(shape(palette.accent, 9, 0));
        LinearLayout.LayoutParams caplp = new LinearLayout.LayoutParams(
                Dimen.dp(this, 52), Dimen.dp(this, 18));
        caplp.topMargin = Dimen.dp(this, Design.SPACE_SM);
        mini.addView(capsule, caplp);
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(miniW,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        mlp.gravity = Gravity.TOP | Gravity.START;
        mlp.leftMargin = inset;
        mlp.topMargin = inset;
        preview.addView(mini, mlp);

        // 右下色板圆点：accent / surface / bg / textPrimary
        LinearLayout dots = new LinearLayout(this);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        int[] dotColors = {palette.accent, palette.surface, palette.bg, palette.textPrimary};
        for (int i = 0; i < dotColors.length; i++) {
            View dot = new View(this);
            int stroke = isLight(dotColors[i]) ? palette.divider : 0;
            dot.setBackground(shape(dotColors[i], 8, stroke));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    Dimen.dp(this, 16), Dimen.dp(this, 16));
            if (i > 0) dlp.leftMargin = Dimen.dp(this, Design.SPACE_XS);
            dots.addView(dot, dlp);
        }
        FrameLayout.LayoutParams dotsLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        dotsLp.gravity = Gravity.BOTTOM | Gravity.END;
        dotsLp.rightMargin = inset;
        dotsLp.bottomMargin = inset;
        preview.addView(dots, dotsLp);

        // Kitty 主题：右上角叠一枚蝴蝶结（造型与猫脸上的蝴蝶结同一套 DecoArt 绘制）
        if (def.deco == Design.DECO_KITTY) {
            ImageView bow = new ImageView(this);
            bow.setImageDrawable(DecoArt.bow(this, 30));
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                    Dimen.dp(this, 30), Dimen.dp(this, 30));
            blp.gravity = Gravity.TOP | Gravity.END;
            blp.rightMargin = Dimen.dp(this, Design.SPACE_SM);
            blp.topMargin = Dimen.dp(this, Design.SPACE_SM);
            preview.addView(bow, blp);
        }
        return preview;
    }

    // ------------------------------------------------------------------ 小工具

    /** 圆角纯色形状；strokeColor 非 0 时加 1dp 描边（圆点传全圆角半径即成圆形）。 */
    private GradientDrawable shape(int color, float radiusDp, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(Dimen.dp(this, radiusDp));
        if (strokeColor != 0) {
            d.setStroke(Math.max(1, Dimen.dp(this, 1f)), strokeColor);
        }
        return d;
    }

    /** 粗略亮度判断：浅色圆点需要描边才看得见。 */
    private static boolean isLight(int color) {
        int luminance = (Color.red(color) * 299 + Color.green(color) * 587
                + Color.blue(color) * 114) / 1000;
        return luminance > 200;
    }
}
