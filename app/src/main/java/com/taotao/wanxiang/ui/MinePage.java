package com.taotao.wanxiang.ui;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.taotao.wanxiang.data.BookDownloader;
import com.taotao.wanxiang.data.ContentCache;
import com.taotao.wanxiang.data.OnlineFallbackFetcher;
import com.taotao.wanxiang.util.AdaptiveLayout;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;
import com.taotao.wanxiang.util.Prefs;

public class MinePage extends PageView {

    private TextView themeValue;
    private TextView nightValue;
    private TextView startPageValue;
    private TextView cacheValue;
    private Switch crossCheckSwitch;
    private Switch onlineFallbackSwitch;
    private LinearLayout header;
    private LinearLayout contentRoot;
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
        contentRoot = root;
        root.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(root, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        int padH = Dimen.dp(ctx, Design.SPACE_PAGE);

        header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(padH, Dimen.dp(ctx, Design.HEADER_TOP), padH, Dimen.dp(ctx, Design.HEADER_BOTTOM));
        header.addView(Widgets.pageTitle(ctx, "我的"));
        root.addView(header);

        LinearLayout records = addGroup(ctx, root, "记录");
        LinearLayout statsRow = cardRow(ctx, "阅读统计", "");
        Widgets.rowValue(ctx, statsRow, "");
        statsRow.setOnClickListener(v -> ctx.startActivity(
                new android.content.Intent(ctx, ReadingStatsActivity.class)));
        records.addView(statsRow);
        records.addView(Widgets.insetDivider(ctx));

        LinearLayout readRecordRow = cardRow(ctx, "阅读记录", "");
        Widgets.rowValue(ctx, readRecordRow, "");
        readRecordRow.setOnClickListener(v -> {
            android.content.Intent intent =
                    new android.content.Intent(ctx, RecordsActivity.class);
            intent.putExtra(RecordsActivity.EXTRA_KIND, RecordsActivity.KIND_READ);
            ctx.startActivity(intent);
        });
        records.addView(readRecordRow);
        records.addView(Widgets.insetDivider(ctx));

        LinearLayout watchRecordRow = cardRow(ctx, "播放记录", "");
        Widgets.rowValue(ctx, watchRecordRow, "");
        watchRecordRow.setOnClickListener(v -> {
            android.content.Intent intent =
                    new android.content.Intent(ctx, RecordsActivity.class);
            intent.putExtra(RecordsActivity.EXTRA_KIND, RecordsActivity.KIND_WATCH);
            ctx.startActivity(intent);
        });
        records.addView(watchRecordRow);

        LinearLayout sourceGroup = addGroup(ctx, root, "源管理");
        LinearLayout bookSourceRow = cardRow(ctx, "书源管理", "");
        Widgets.rowValue(ctx, bookSourceRow, "");
        bookSourceRow.setOnClickListener(v -> ctx.startActivity(
                new android.content.Intent(ctx, SourcesActivity.class)));
        sourceGroup.addView(bookSourceRow);
        sourceGroup.addView(Widgets.insetDivider(ctx));

        LinearLayout videoSourceRow = cardRow(ctx, "影视源管理", "");
        Widgets.rowValue(ctx, videoSourceRow, "");
        videoSourceRow.setOnClickListener(v -> ctx.startActivity(
                new android.content.Intent(ctx, com.taotao.wanxiang.video.VideoSourcesActivity.class)));
        sourceGroup.addView(videoSourceRow);
        sourceGroup.addView(Widgets.insetDivider(ctx));

        LinearLayout musicSourceRow = cardRow(ctx, "音乐源管理", "");
        Widgets.rowValue(ctx, musicSourceRow, "");
        musicSourceRow.setOnClickListener(v -> ctx.startActivity(
                new android.content.Intent(ctx,
                        com.taotao.wanxiang.music.MusicSourcesActivity.class)));
        sourceGroup.addView(musicSourceRow);

        LinearLayout appearance = addGroup(ctx, root, "外观");
        LinearLayout themeRow = cardRow(ctx, "主题", "");
        themeValue = Widgets.rowValue(ctx, themeRow, Design.currentTheme(ctx).name);
        themeRow.setOnClickListener(v -> ctx.startActivity(
                new android.content.Intent(ctx, ThemeActivity.class)));
        appearance.addView(themeRow);
        appearance.addView(Widgets.insetDivider(ctx));

        LinearLayout nightRow = cardRow(ctx, "夜间模式", "");
        nightValue = Widgets.rowValue(ctx, nightRow, nightLabel());
        nightRow.setOnClickListener(v -> chooseNightMode());
        appearance.addView(nightRow);
        appearance.addView(Widgets.insetDivider(ctx));

        LinearLayout startPageRow = cardRow(ctx, "启动页", "");
        startPageValue = Widgets.rowValue(ctx, startPageRow, startPageLabel());
        startPageRow.setOnClickListener(v -> chooseStartPage());
        appearance.addView(startPageRow);

        LinearLayout reading = addGroup(ctx, root, "阅读");
        LinearLayout replaceRow = cardRow(ctx, "净化规则", "");
        Widgets.rowValue(ctx, replaceRow, "");
        replaceRow.setOnClickListener(v -> {
            android.content.Intent intent =
                    new android.content.Intent(ctx, ReplaceRulesActivity.class);
            ctx.startActivity(intent);
        });
        reading.addView(replaceRow);

        LinearLayout download = addGroup(ctx, root, "下载");
        LinearLayout crossRow = cardRow(ctx, "多源交叉校验", "");
        crossCheckSwitch = Widgets.modernSwitch(ctx);
        crossCheckSwitch.setChecked(Prefs.getBool(ctx, BookDownloader.PREF_KEY_CROSS_CHECK, true));
        crossCheckSwitch.setOnCheckedChangeListener((btn, checked) ->
                Prefs.putBool(ctx, BookDownloader.PREF_KEY_CROSS_CHECK, checked));
        crossRow.addView(crossCheckSwitch);
        crossRow.setOnClickListener(v -> crossCheckSwitch.toggle());
        download.addView(crossRow);
        download.addView(Widgets.insetDivider(ctx));

        LinearLayout fallbackRow = cardRow(ctx, "在线章节质量兜底", "");
        onlineFallbackSwitch = Widgets.modernSwitch(ctx);
        onlineFallbackSwitch.setChecked(Prefs.getBool(ctx, OnlineFallbackFetcher.PREF_KEY_ONLINE_FALLBACK, true));
        onlineFallbackSwitch.setOnCheckedChangeListener((btn, checked) ->
                Prefs.putBool(ctx, OnlineFallbackFetcher.PREF_KEY_ONLINE_FALLBACK, checked));
        fallbackRow.addView(onlineFallbackSwitch);
        fallbackRow.setOnClickListener(v -> onlineFallbackSwitch.toggle());
        download.addView(fallbackRow);

        LinearLayout storage = addGroup(ctx, root, "存储");
        LinearLayout cacheRow = cardRow(ctx, "清除缓存", "");
        cacheValue = Widgets.rowValue(ctx, cacheRow, "计算中…");
        cacheRow.setOnClickListener(v -> confirmClearCache());
        storage.addView(cacheRow);

        LinearLayout about = addGroup(ctx, root, "关于");
        LinearLayout aboutRow = cardRow(ctx, "关于涛涛万象", "");
        Widgets.rowValue(ctx, aboutRow, versionName());
        aboutRow.setOnClickListener(v -> showAbout());
        about.addView(aboutRow);

    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (contentRoot == null || w <= 0) return;
        int width = AdaptiveLayout.sheetWidthPx(w,
                Dimen.dp(getContext(), AdaptiveLayout.MINE_MAX_WIDTH_DP));
        ScrollView.LayoutParams lp = new ScrollView.LayoutParams(
                width, ScrollView.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = (w - width) / 2;
        contentRoot.setLayoutParams(lp);
    }

    private LinearLayout addGroup(Context ctx, LinearLayout root, String label) {
        root.addView(sectionLabel(ctx, label));
        LinearLayout card = Widgets.groupCard(ctx);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Dimen.dp(ctx, Design.SPACE_PAGE);
        lp.rightMargin = Dimen.dp(ctx, Design.SPACE_PAGE);
        root.addView(card, lp);
        return card;
    }

    private LinearLayout cardRow(Context ctx, String title, String subtitle) {
        LinearLayout row = Widgets.settingRow(ctx, title, subtitle);
        row.setBackground(Widgets.pressBg(ctx, android.graphics.Color.TRANSPARENT, 0));
        return row;
    }

    private TextView sectionLabel(Context ctx, String s) {

        TextView t = Widgets.text(ctx, s, Design.TEXT_META, Design.textSecondary, true);
        t.setLetterSpacing(0.06f);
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
        if (startPageValue != null) startPageValue.setText(startPageLabel());
        if (crossCheckSwitch != null) {
            crossCheckSwitch.setChecked(
                    Prefs.getBool(getContext(), BookDownloader.PREF_KEY_CROSS_CHECK, true));
        }
        if (onlineFallbackSwitch != null) {
            onlineFallbackSwitch.setChecked(
                    Prefs.getBool(getContext(), OnlineFallbackFetcher.PREF_KEY_ONLINE_FALLBACK, true));
        }
    }

    private String nightLabel() {
        int mode = Prefs.getInt(getContext(), Design.KEY_NIGHT_MODE, Design.NIGHT_FOLLOW);
        return mode == Design.NIGHT_DARK ? "深色" : mode == Design.NIGHT_LIGHT ? "浅色" : "跟随系统";
    }

    private void chooseNightMode() {
        Context ctx = getContext();
        String[] items = {"跟随系统", "浅色", "深色"};
        int current = Prefs.getInt(ctx, Design.KEY_NIGHT_MODE, Design.NIGHT_FOLLOW);
        new GlassDialog.Builder(ctx)
                .title("夜间模式")
                .singleChoice(items, current, which -> {
                    Prefs.putIntSync(ctx, Design.KEY_NIGHT_MODE, which);
                    if (ctx instanceof Activity) ((Activity) ctx).recreate();
                })
                .negative("取消", null)
                .show();
    }

    private String startPageLabel() {
        String key = Prefs.getString(getContext(), PageKeys.PREF_START_PAGE, "");
        int index = PageKeys.indexOf(key);
        return PageKeys.TITLES[index >= 0 ? index : PageKeys.indexOf(PageKeys.BOOKS)];
    }

    private void chooseStartPage() {
        Context ctx = getContext();
        String key = Prefs.getString(ctx, PageKeys.PREF_START_PAGE, "");
        int current = PageKeys.indexOf(key);
        if (current < 0) current = PageKeys.indexOf(PageKeys.BOOKS);
        new GlassDialog.Builder(ctx)
                .title("启动页")
                .singleChoice(PageKeys.TITLES, current, which -> {
                    Prefs.putString(ctx, PageKeys.PREF_START_PAGE,
                            PageKeys.ORDER[which]);
                    if (startPageValue != null) {
                        startPageValue.setText(PageKeys.TITLES[which]);
                    }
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
        String msg = "涛涛万象 v" + versionName();
        GlassDialog.info(ctx, "关于涛涛万象", msg);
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
