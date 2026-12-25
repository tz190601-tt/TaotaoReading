package com.taotao.wanxiang.ui;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.taotao.wanxiang.MainActivity;
import com.taotao.wanxiang.data.BackupLogic;
import com.taotao.wanxiang.data.BackupStore;
import com.taotao.wanxiang.data.BookDownloader;
import com.taotao.wanxiang.data.ContentCache;
import com.taotao.wanxiang.data.OnlineFallbackFetcher;
import com.taotao.wanxiang.util.AdaptiveLayout;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;
import com.taotao.wanxiang.util.Prefs;
import com.taotao.wanxiang.util.UiCopy;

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
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        header.setPadding(padH, Dimen.dp(ctx, Design.HEADER_TOP), padH, Dimen.dp(ctx, Design.HEADER_BOTTOM));
        header.addView(Widgets.pageTitle(ctx, "我的"), new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        View actionSlot = new View(ctx);
        int slot = Dimen.dp(ctx, Design.HEADER_ACTION);
        header.addView(actionSlot, new LinearLayout.LayoutParams(slot, slot));
        root.addView(header);

        LinearLayout records = addGroup(ctx, root, "记录");
        LinearLayout statsRow = cardRow(ctx, Icons.OVERVIEW, "阅读统计", 0xFF3B82C4);
        Widgets.rowValue(ctx, statsRow, "");
        statsRow.setOnClickListener(v -> ctx.startActivity(
                new android.content.Intent(ctx, ReadingStatsActivity.class)));
        records.addView(statsRow);
        records.addView(Widgets.insetDivider(ctx, 66));

        LinearLayout readRecordRow = cardRow(ctx, Icons.BOOK_OPEN, "阅读记录", 0xFF2E9E7B);
        Widgets.rowValue(ctx, readRecordRow, "");
        readRecordRow.setOnClickListener(v -> {
            android.content.Intent intent =
                    new android.content.Intent(ctx, RecordsActivity.class);
            intent.putExtra(RecordsActivity.EXTRA_KIND, RecordsActivity.KIND_READ);
            ctx.startActivity(intent);
        });
        records.addView(readRecordRow);
        records.addView(Widgets.insetDivider(ctx, 66));

        LinearLayout watchRecordRow = cardRow(ctx, Icons.TAB_VIDEO, "播放记录", 0xFF8B5CF6);
        Widgets.rowValue(ctx, watchRecordRow, "");
        watchRecordRow.setOnClickListener(v -> {
            android.content.Intent intent =
                    new android.content.Intent(ctx, RecordsActivity.class);
            intent.putExtra(RecordsActivity.EXTRA_KIND, RecordsActivity.KIND_WATCH);
            ctx.startActivity(intent);
        });
        records.addView(watchRecordRow);

        LinearLayout sourceGroup = addGroup(ctx, root, "源管理");
        LinearLayout aggregateRow = cardRow(ctx, Icons.IMPORT_FILE, "聚合源导入", 0xFF3B82C4);
        Widgets.rowValue(ctx, aggregateRow, "");
        aggregateRow.setOnClickListener(v -> startAggregateImport());
        sourceGroup.addView(aggregateRow);
        sourceGroup.addView(Widgets.insetDivider(ctx, 62));
        LinearLayout health = cardRow(ctx, Icons.REFRESH, "源健康", 0xFF219887);
        Widgets.rowValue(ctx, health, "");
        health.setOnClickListener(SourceOverview::show);
        sourceGroup.addView(health);

        LinearLayout appearance = addGroup(ctx, root, "外观");
        LinearLayout themeRow = cardRow(ctx, Icons.SUN, "主题", 0xFFE8A13A);
        themeValue = Widgets.rowValue(ctx, themeRow, Design.currentTheme(ctx).name);
        themeRow.setOnClickListener(v -> ctx.startActivity(
                new android.content.Intent(ctx, ThemeActivity.class)));
        appearance.addView(themeRow);
        appearance.addView(Widgets.insetDivider(ctx, 66));

        LinearLayout nightRow = cardRow(ctx, Icons.MOON, "夜间模式", 0xFF5B6ABF);
        nightValue = Widgets.rowValue(ctx, nightRow, nightLabel());
        nightRow.setOnClickListener(v -> chooseNightMode());
        appearance.addView(nightRow);
        appearance.addView(Widgets.insetDivider(ctx, 66));

        LinearLayout startPageRow = cardRow(ctx, Icons.TAB_HOME, "启动页", 0xFF3B82C4);
        startPageValue = Widgets.rowValue(ctx, startPageRow, startPageLabel());
        startPageRow.setOnClickListener(v -> chooseStartPage());
        appearance.addView(startPageRow);

        LinearLayout reading = addGroup(ctx, root, "阅读");
        LinearLayout replaceRow = cardRow(ctx, Icons.EDIT, "净化规则", 0xFF2E9E7B);
        Widgets.rowValue(ctx, replaceRow, "");
        replaceRow.setOnClickListener(v -> {
            android.content.Intent intent =
                    new android.content.Intent(ctx, ReplaceRulesActivity.class);
            ctx.startActivity(intent);
        });
        reading.addView(replaceRow);

        LinearLayout download = addGroup(ctx, root, "下载");
        LinearLayout crossRow = cardRow(ctx, Icons.CHECK, "多源交叉校验", 0xFF3B82C4);
        crossCheckSwitch = Widgets.modernSwitch(ctx);
        crossCheckSwitch.setChecked(Prefs.getBool(ctx, BookDownloader.PREF_KEY_CROSS_CHECK, true));
        crossCheckSwitch.setOnCheckedChangeListener((btn, checked) ->
                Prefs.putBool(ctx, BookDownloader.PREF_KEY_CROSS_CHECK, checked));
        crossRow.addView(crossCheckSwitch);
        crossRow.setOnClickListener(v -> crossCheckSwitch.toggle());
        download.addView(crossRow);
        download.addView(Widgets.insetDivider(ctx, 66));

        LinearLayout fallbackRow = cardRow(ctx, Icons.REFRESH, "在线章节质量兜底", 0xFF2E9E7B);
        onlineFallbackSwitch = Widgets.modernSwitch(ctx);
        onlineFallbackSwitch.setChecked(Prefs.getBool(ctx, OnlineFallbackFetcher.PREF_KEY_ONLINE_FALLBACK, true));
        onlineFallbackSwitch.setOnCheckedChangeListener((btn, checked) ->
                Prefs.putBool(ctx, OnlineFallbackFetcher.PREF_KEY_ONLINE_FALLBACK, checked));
        fallbackRow.addView(onlineFallbackSwitch);
        fallbackRow.setOnClickListener(v -> onlineFallbackSwitch.toggle());
        download.addView(fallbackRow);

        LinearLayout storage = addGroup(ctx, root, "存储");
        LinearLayout cacheRow = cardRow(ctx, Icons.TRASH, "清除缓存", 0xFFD9534F);
        cacheValue = Widgets.rowValue(ctx, cacheRow, "计算中…");
        cacheRow.setOnClickListener(v -> confirmClearCache());
        storage.addView(cacheRow);

        LinearLayout data = addGroup(ctx, root, "数据");
        LinearLayout exportRow = cardRow(ctx, Icons.IMPORT_FILE, "导出备份", 0xFF3B82C4);
        Widgets.rowValue(ctx, exportRow, "");
        exportRow.setOnClickListener(v -> startBackupExport());
        data.addView(exportRow);
        data.addView(Widgets.insetDivider(ctx, 66));

        LinearLayout importRow = cardRow(ctx, Icons.REFRESH, "导入备份", 0xFF2E9E7B);
        Widgets.rowValue(ctx, importRow, "");
        importRow.setOnClickListener(v -> startBackupImport());
        data.addView(importRow);

        LinearLayout about = addGroup(ctx, root, "关于");
        LinearLayout aboutRow = cardRow(ctx, Icons.INFO, "关于涛涛万象", 0xFF7A8699);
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

    private LinearLayout cardRow(Context ctx, int iconType, String title) {
        return cardRow(ctx, iconType, title, Design.accent);
    }

    private LinearLayout cardRow(Context ctx, int iconType, String title, int color) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(Dimen.dp(ctx, 14), Dimen.dp(ctx, 10),
                Dimen.dp(ctx, Design.SPACE_PAGE), Dimen.dp(ctx, 10));
        row.setBackground(Widgets.pressBg(ctx, android.graphics.Color.TRANSPARENT, 0));
        row.setClickable(true);
        int tileColor = android.graphics.Color.argb(Design.dark ? 0x33 : 0x24,
                android.graphics.Color.red(color),
                android.graphics.Color.green(color),
                android.graphics.Color.blue(color));
        if (iconType == Icons.INFO) {
            android.widget.ImageView logo = new android.widget.ImageView(ctx);
            logo.setImageDrawable(ctx.getApplicationInfo().loadIcon(ctx.getPackageManager()));
            int side = Dimen.dp(ctx, Design.ICON_TILE);
            row.addView(logo, new LinearLayout.LayoutParams(side, side));
        } else {
            row.addView(Widgets.iconTile(ctx, iconType, color,
                    tileColor, Design.ICON_TILE, 22));
        }
        TextView label = Widgets.text(ctx, title, Design.TEXT_BODY,
                Design.textPrimary, false);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        labelLp.leftMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
        row.addView(label, labelLp);
        return row;
    }

    private TextView sectionLabel(Context ctx, String s) {

        TextView t = Widgets.text(ctx, s, Design.TEXT_SUB, Design.textSecondary, true);
        t.setLetterSpacing(0.06f);
        int padH = Dimen.dp(ctx, Design.SPACE_PAGE);
        t.setPadding(padH, Dimen.dp(ctx, 18), padH, Dimen.dp(ctx, Design.SPACE_SM));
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
                sv.getChildAt(0).setPadding(0, 0, 0, bottomSpacePx
                        + Dimen.dp(getContext(), Design.BOTTOM_CLEARANCE));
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
        return PageKeys.TITLES[index >= 0 ? index : PageKeys.indexOf(PageKeys.HOME)];
    }

    private void chooseStartPage() {
        Context ctx = getContext();
        String key = Prefs.getString(ctx, PageKeys.PREF_START_PAGE, "");
        int current = PageKeys.indexOf(key);
        if (current < 0) current = PageKeys.indexOf(PageKeys.HOME);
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

    private void startAggregateImport() {
        Context ctx = getContext();
        if (!(ctx instanceof Activity)) return;
        android.content.Intent intent =
                new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(android.content.Intent.EXTRA_MIME_TYPES,
                new String[]{"application/json", "text/plain", "text/*"});
        try {
            ((Activity) ctx).startActivityForResult(intent,
                    MainActivity.REQ_AGGREGATE_IMPORT);
        } catch (android.content.ActivityNotFoundException e) {
            Widgets.toastLong(ctx, "这台设备没有文件选择器，无法导入");
        }
    }

    public void handleAggregateImportResult(android.net.Uri uri) {
        if (uri == null) return;
        Context ctx = getContext();
        Widgets.toast(ctx, "正在读取聚合源…");
        App.io().execute(() -> {
            try {
                String text = readBackupText(ctx, uri);
                App.onMain(() -> {
                    if (!AggregateImportUi.tryHandle(ctx, text, null)) {
                        GlassDialog.info(ctx, "导入失败",
                                "所选文件不是聚合源文件");
                    }
                });
            } catch (Exception e) {
                App.onMain(() -> Widgets.toastLong(ctx, UiCopy.fail("导入", e)));
            }
        });
    }

    private void startBackupExport() {
        Context ctx = getContext();
        if (!(ctx instanceof Activity)) return;
        android.content.Intent intent =
                new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmm",
                java.util.Locale.getDefault()).format(new java.util.Date());
        intent.putExtra(android.content.Intent.EXTRA_TITLE,
                "涛涛万象备份-" + stamp + ".json");
        try {
            ((Activity) ctx).startActivityForResult(intent,
                    MainActivity.REQ_BACKUP_EXPORT);
        } catch (android.content.ActivityNotFoundException e) {
            Widgets.toastLong(ctx, "这台设备没有文件选择器，无法导出");
        }
    }

    private void startBackupImport() {
        Context ctx = getContext();
        if (!(ctx instanceof Activity)) return;
        android.content.Intent intent =
                new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(android.content.Intent.EXTRA_MIME_TYPES,
                new String[]{"application/json", "text/plain", "text/*"});
        try {
            ((Activity) ctx).startActivityForResult(intent,
                    MainActivity.REQ_BACKUP_IMPORT);
        } catch (android.content.ActivityNotFoundException e) {
            Widgets.toastLong(ctx, "这台设备没有文件选择器，无法导入");
        }
    }

    public void handleBackupExportResult(android.net.Uri uri) {
        if (uri == null) return;
        Context ctx = getContext();
        Widgets.toast(ctx, "正在导出备份…");
        App.io().execute(() -> {
            try {
                String json = BackupStore.exportJson(ctx, versionName());
                try (java.io.OutputStream out =
                             ctx.getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new Exception("无法写入所选文件");
                    out.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    out.flush();
                }
                App.onMain(() -> Widgets.toast(ctx, "备份已导出"));
            } catch (Exception e) {
                App.onMain(() -> Widgets.toastLong(ctx, UiCopy.fail("导出", e)));
            }
        });
    }

    public void handleBackupImportResult(android.net.Uri uri) {
        if (uri == null) return;
        Context ctx = getContext();
        Widgets.toast(ctx, "正在读取备份…");
        App.io().execute(() -> {
            try {
                String json = readBackupText(ctx, uri);
                BackupStore.Preview preview = BackupStore.preview(ctx, json);
                App.onMain(() -> confirmBackupImport(json, preview));
            } catch (Exception e) {
                App.onMain(() -> Widgets.toastLong(ctx, UiCopy.fail("导入", e)));
            }
        });
    }

    private static String readBackupText(Context ctx, android.net.Uri uri)
            throws Exception {
        try (java.io.InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new Exception("无法读取所选文件");
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > BackupLogic.MAX_BYTES) {
                    throw new Exception("备份文件过大");
                }
            }
            return new String(out.toByteArray(),
                    java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private void confirmBackupImport(String json, BackupStore.Preview preview) {
        Context ctx = getContext();
        StringBuilder sb = new StringBuilder();
        if (preview.exportedAt > 0) {
            sb.append("备份时间：").append(new java.text.SimpleDateFormat(
                    "yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
                    .format(new java.util.Date(preview.exportedAt))).append('\n');
        }
        sb.append(preview.summary);
        new GlassDialog.Builder(ctx)
                .title("导入备份")
                .message(sb.toString())
                .positive("导入", () -> App.io().execute(() -> {
                    try {
                        BackupStore.Result result = BackupStore.apply(ctx, json);
                        App.onMain(() -> {
                            Widgets.toastLong(ctx, result.summary());
                            if (ctx instanceof Activity) {
                                ((Activity) ctx).recreate();
                            }
                        });
                    } catch (Exception e) {
                        App.onMain(() -> Widgets.toastLong(ctx, UiCopy.fail("导入", e)));
                    }
                }))
                .negative("取消", null)
                .show();
    }

    private void showAbout() {
        Context ctx = getContext();
        String msg = "涛涛万象 v" + versionName();
        new GlassDialog.Builder(ctx).title("关于涛涛万象").message(msg)
                .negative("关闭", null)
                .positive("开源许可", () -> OpenSourceNotices.show(this))
                .show();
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
        if (bytes < 1024L * 1024 * 1024) {
            return String.format(java.util.Locale.ROOT, "%.1f MB",
                    bytes / 1048576f);
        }
        return String.format(java.util.Locale.ROOT, "%.1f GB",
                bytes / 1073741824f);
    }
}
