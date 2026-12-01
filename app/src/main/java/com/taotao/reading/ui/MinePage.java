package com.taotao.reading.ui;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.taotao.reading.data.ContentCache;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Dimen;
import com.taotao.reading.util.Prefs;

/** 我的：夜间模式、玻璃材质、清除缓存、关于。 */
public class MinePage extends PageView {

    private TextView themeValue;
    private TextView nightValue;
    private TextView materialValue;
    private TextView cacheValue;
    private LinearLayout header;
    private final ContentCache cache;

    public MinePage(Context context) {
        super(context);
        cache = new ContentCache(context);
        buildUi(context);
    }

    private void buildUi(Context ctx) {
        ScrollView scroll = new ScrollView(ctx);
        scroll.setFillViewport(true);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(root, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        int padH = Dimen.dp(ctx, Design.SPACE_PAGE);

        header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(padH, Dimen.dp(ctx, Design.HEADER_TOP), padH, Dimen.dp(ctx, Design.HEADER_BOTTOM));
        header.addView(Widgets.pageTitle(ctx, "我的"));
        root.addView(header);

        root.addView(sectionLabel(ctx, "外观"));
        LinearLayout themeRow = Widgets.settingRow(ctx, "主题", "全局配色与装饰风格");
        themeValue = Widgets.rowValue(ctx, themeRow, Design.currentTheme(ctx).name);
        themeRow.setOnClickListener(v -> ctx.startActivity(
                new android.content.Intent(ctx, ThemeActivity.class)));
        root.addView(themeRow);
        root.addView(Widgets.divider(ctx));

        LinearLayout nightRow = Widgets.settingRow(ctx, "夜间模式", "跟随系统 / 浅色 / 深色");
        nightValue = Widgets.rowValue(ctx, nightRow, nightLabel());
        nightRow.setOnClickListener(v -> chooseNightMode());
        root.addView(nightRow);
        root.addView(Widgets.divider(ctx));

        LinearLayout materialRow = Widgets.settingRow(ctx, "玻璃材质", "底栏与阅读菜单的材质效果");
        materialValue = Widgets.rowValue(ctx, materialRow, materialLabel());
        materialRow.setOnClickListener(v -> chooseMaterial());
        root.addView(materialRow);

        root.addView(sectionLabel(ctx, "阅读"));
        LinearLayout replaceRow = Widgets.settingRow(ctx, "净化规则", "替换正文中的广告与杂质");
        Widgets.rowValue(ctx, replaceRow, "");
        replaceRow.setOnClickListener(v -> {
            android.content.Intent intent =
                    new android.content.Intent(ctx, ReplaceRulesActivity.class);
            ctx.startActivity(intent);
        });
        root.addView(replaceRow);

        root.addView(sectionLabel(ctx, "存储"));
        LinearLayout cacheRow = Widgets.settingRow(ctx, "清除缓存", "在线书籍正文缓存");
        cacheValue = Widgets.rowValue(ctx, cacheRow, "计算中…");
        cacheRow.setOnClickListener(v -> confirmClearCache());
        root.addView(cacheRow);

        root.addView(sectionLabel(ctx, "关于"));
        LinearLayout aboutRow = Widgets.settingRow(ctx, "关于涛涛阅读", "版本与说明");
        Widgets.rowValue(ctx, aboutRow, versionName());
        aboutRow.setOnClickListener(v -> showAbout());
        root.addView(aboutRow);

        TextView foot = Widgets.text(ctx, "涛涛阅读 · 为你一个人做的阅读器",
                Design.TEXT_CAPTION, Design.textTertiary, false);
        foot.setGravity(android.view.Gravity.CENTER);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        flp.topMargin = Dimen.dp(ctx, 36);
        root.addView(foot, flp);
    }

    private TextView sectionLabel(Context ctx, String s) {
        TextView t = Widgets.text(ctx, s, Design.TEXT_SUB, Design.textSecondary, true);
        int padH = Dimen.dp(ctx, Design.SPACE_PAGE);
        t.setPadding(padH, Dimen.dp(ctx, Design.SPACE_SECTION), padH, Dimen.dp(ctx, Design.SPACE_SM));
        return t;
    }

    @Override
    public void onInsetsChanged(int topInsetPx, int bottomSpacePx) {
        super.onInsetsChanged(topInsetPx, bottomSpacePx);
        if (header != null) {
            header.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE),
                    topInsetPx + Dimen.dp(getContext(), Design.HEADER_TOP),
                    Dimen.dp(getContext(), Design.SPACE_PAGE), Dimen.dp(getContext(), Design.HEADER_BOTTOM));
        }
        setPadding(0, 0, 0, 0);
        // ScrollView 内容底部避让：给根布局加底部 padding 由 scroll 的子 view 承担
        if (getChildAt(0) instanceof ScrollView) {
            ScrollView sv = (ScrollView) getChildAt(0);
            if (sv.getChildAt(0) != null) {
                sv.getChildAt(0).setPadding(0, 0, 0, bottomSpacePx);
            }
        }
    }

    @Override
    public void onShown() {
        refreshCacheSize();
        if (themeValue != null) themeValue.setText(Design.currentTheme(getContext()).name);
        if (nightValue != null) nightValue.setText(nightLabel());
        if (materialValue != null) materialValue.setText(materialLabel());
    }

    private String nightLabel() {
        int mode = Prefs.getInt(getContext(), Design.KEY_NIGHT_MODE, Design.NIGHT_FOLLOW);
        return mode == Design.NIGHT_DARK ? "深色" : mode == Design.NIGHT_LIGHT ? "浅色" : "跟随系统";
    }

    private String materialLabel() {
        return Design.materialBlur(getContext()) ? "背景模糊" : "半透明";
    }

    private void chooseNightMode() {
        Context ctx = getContext();
        String[] items = {"跟随系统", "浅色", "深色"};
        int current = Prefs.getInt(ctx, Design.KEY_NIGHT_MODE, Design.NIGHT_FOLLOW);
        new GlassDialog.Builder(ctx)
                .title("夜间模式")
                .singleChoice(items, current, which -> {
                    Prefs.putInt(ctx, Design.KEY_NIGHT_MODE, which);
                    if (ctx instanceof Activity) ((Activity) ctx).recreate();
                })
                .negative("取消", null)
                .show();
    }

    private void chooseMaterial() {
        Context ctx = getContext();
        String[] items = {"背景模糊（实时玻璃）", "半透明（更省电）"};
        int current = Design.materialBlur(ctx) ? 0 : 1;
        new GlassDialog.Builder(ctx)
                .title("玻璃材质")
                .singleChoice(items, current, which -> {
                    Prefs.putInt(ctx, Design.KEY_MATERIAL, which);
                    if (ctx instanceof Activity) ((Activity) ctx).recreate();
                })
                .negative("取消", null)
                .show();
    }

    private void refreshCacheSize() {
        App.io().execute(() -> {
            long bytes = cache.approxSizeBytes();
            App.onMain(() -> {
                if (isAttachedToWindow() && cacheValue != null) {
                    cacheValue.setText(formatSize(bytes));
                }
            });
        });
    }

    private void confirmClearCache() {
        Context ctx = getContext();
        GlassDialog.confirmDanger(ctx, "清除缓存",
                "将删除全部在线书籍的正文缓存，下次阅读时会重新下载。确定清除吗？",
                "清除", () -> {
                    App.io().execute(() -> {
                        cache.clear();
                        App.onMain(() -> {
                            Widgets.toast(ctx, "缓存已清除");
                            refreshCacheSize();
                        });
                    });
                });
    }

    private void showAbout() {
        Context ctx = getContext();
        String msg = "涛涛阅读 v" + versionName() + "\n\n"
                + "一款为你个人打造的阅读工具：本地 TXT 导入阅读 + 自定义书源在线阅读，"
                + "界面采用液态玻璃设计语言。\n\n"
                + "说明：本应用不内置任何书源，也不提供任何书籍内容；"
                + "书源由用户自行导入，内容版权归原作者与来源站点所有。";
        GlassDialog.info(ctx, "关于涛涛阅读", msg);
    }

    private String versionName() {
        try {
            PackageInfo pi = getContext().getPackageManager()
                    .getPackageInfo(getContext().getPackageName(), 0);
            return pi.versionName == null ? "0.1" : pi.versionName;
        } catch (Exception e) {
            return "0.1";
        }
    }

    private static String formatSize(long bytes) {
        if (bytes <= 0) return "0 KB";
        if (bytes < 1024 * 1024) return Math.max(1, bytes / 1024) + " KB";
        return String.format(java.util.Locale.getDefault(), "%.1f MB", bytes / 1048576f);
    }
}
