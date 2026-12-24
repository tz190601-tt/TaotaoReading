package com.taotao.wanxiang.video;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.taotao.wanxiang.MainActivity;
import com.taotao.wanxiang.R;
import com.taotao.wanxiang.ui.AggregateImportUi;
import com.taotao.wanxiang.ui.Design;
import com.taotao.wanxiang.ui.GlassDialog;
import com.taotao.wanxiang.ui.Icons;
import com.taotao.wanxiang.ui.Widgets;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;

import com.taotao.wanxiang.util.UiCopy;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class VideoSourcesActivity extends Activity {

    private VideoRepository repository;
    private LinearLayout listRoot;
    private LinearLayout header;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Design.apply(this);
        setTheme(Design.dark ? R.style.AppTheme_Dark : R.style.AppTheme);
        super.onCreate(savedInstanceState);
        repository = new VideoRepository(this);
        buildUi();
        setupEdgeToEdge();
        reload();
    }

    private void setupEdgeToEdge() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            w.getDecorView();
            if (w.getInsetsController() != null) {
                int light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                w.getInsetsController().setSystemBarsAppearance(
                        Design.dark ? 0 : light, light);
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
        root.setBackground(Widgets.fogBackground(this, "影视源"));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        int padH = Dimen.dp(this, Design.SPACE_PAGE);
        header.setPadding(padH, Dimen.dp(this, Design.HEADER_TOP), padH,
                Dimen.dp(this, Design.HEADER_BOTTOM));
        ImageView back = new ImageView(this);
        back.setImageDrawable(Icons.of(this, Icons.BACK, Design.textPrimary, 24));
        back.setContentDescription("返回");
        int backSize = Dimen.dp(this, 40);
        back.setLayoutParams(new LinearLayout.LayoutParams(backSize, backSize));
        back.setPadding(Dimen.dp(this, 8), Dimen.dp(this, 8), Dimen.dp(this, 8), Dimen.dp(this, 8));
        back.setBackground(Widgets.glassPillBg(this));
        back.setClickable(true);
        back.setFocusable(true);
        back.setOnClickListener(v -> finish());
        header.addView(back);
        TextView title = Widgets.text(this, "影视源管理", Design.TEXT_HEADING,
                Design.textPrimary, true);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = Dimen.dp(this, Design.SPACE_ITEM);
        header.addView(title, titleLp);
        TextView recheck = Widgets.ghostButton(this, "重新检测");
        recheck.setOnClickListener(v -> recheckSites());
        header.addView(recheck);
        TextView importBtn = Widgets.primaryButton(this, "导入配置");
        LinearLayout.LayoutParams importLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        importLp.leftMargin = Dimen.dp(this, Design.SPACE_SM);
        importBtn.setLayoutParams(importLp);
        importBtn.setOnClickListener(v -> showImportMenu());
        header.addView(importBtn);
        content.addView(header);

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        content.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        listRoot = new LinearLayout(this);
        listRoot.setOrientation(LinearLayout.VERTICAL);
        listRoot.setPadding(padH, Dimen.dp(this, Design.SPACE_SM), padH,
                Dimen.dp(this, Design.SPACE_SECTION));
        scroll.addView(listRoot, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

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
            header.setPadding(padH, top + Dimen.dp(this, Design.HEADER_TOP), padH,
                    Dimen.dp(this, Design.HEADER_BOTTOM));
            listRoot.setPadding(padH, Dimen.dp(this, Design.SPACE_SM), padH,
                    bottom + Dimen.dp(this, Design.SPACE_SECTION));
            return insets;
        });
        root.requestApplyInsets();
    }

    public static String sourceLabel(String source) {
        if (source == null) return "";
        switch (source) {
            case "aggregate": return "聚合源";
            case "file": return "文件导入";
            case "url": return "链接导入";
            case "paste": return "粘贴导入";
            case "builtin": return "内置";
            default: return "导入";
        }
    }

    private void reload() {
        App.io().execute(() -> {
            repository.removeBuiltinOnce();
            List<VideoConfig> configs = repository.dao().listConfigs();
            List<VideoSite> all = repository.sites();
            App.onMain(() -> {
                if (isFinishing() || isDestroyed()) return;
                render(configs, all);
            });
        });
    }

    private void render(List<VideoConfig> configs, List<VideoSite> all) {
        listRoot.removeAllViews();
        if (configs.isEmpty()) {
            listRoot.addView(Widgets.emptyState(this, Icons.TAB_VIDEO,
                    "暂无影视配置", "点右上角导入配置"));
            return;
        }
        for (VideoConfig config : configs) {
            LinearLayout card = Widgets.groupCard(this);
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            cardLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
            listRoot.addView(card, cardLp);

            LinearLayout configRow = new LinearLayout(this);
            configRow.setOrientation(LinearLayout.HORIZONTAL);
            configRow.setGravity(Gravity.CENTER_VERTICAL);
            configRow.setPadding(Dimen.dp(this, Design.SPACE_ITEM),
                    Dimen.dp(this, Design.SPACE_ITEM),
                    Dimen.dp(this, Design.SPACE_ITEM),
                    Dimen.dp(this, Design.SPACE_SM));
            LinearLayout configTexts = new LinearLayout(this);
            configTexts.setOrientation(LinearLayout.VERTICAL);
            TextView configName = Widgets.text(this, config.name, Design.TEXT_BODY,
                    Design.textPrimary, true);
            configName.setSingleLine(true);
            configName.setEllipsize(android.text.TextUtils.TruncateAt.END);
            configTexts.addView(configName);
            if (config.source != null && !config.source.isEmpty()) {
                TextView configSource = Widgets.text(this, sourceLabel(config.source), Design.TEXT_CAPTION,
                        Design.textTertiary, false);
                configSource.setSingleLine(true);
                configSource.setEllipsize(android.text.TextUtils.TruncateAt.END);
                configTexts.addView(configSource);
            }
            configRow.addView(configTexts, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            TextView deleteBtn = Widgets.ghostButton(this, "删除");
            deleteBtn.setOnClickListener(v -> GlassDialog.confirmDanger(this, "删除配置",
                    "删除「" + config.name + "」及其站点？", "删除", () -> {
                        App.io().execute(() -> {
                            repository.dao().deleteConfig(config.id);
                            App.onMain(() -> {
                                Widgets.toast(this, "已删除");
                                reload();
                            });
                        });
                    }));
            configRow.addView(deleteBtn);
            card.addView(configRow);

            boolean first = true;
            for (VideoSite site : all) {
                if (site.configId != config.id) continue;
                if (!first) card.addView(Widgets.insetDivider(this));
                first = false;
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Dimen.dp(this, Design.SPACE_ITEM),
                        Dimen.dp(this, Design.SPACE_SM),
                        Dimen.dp(this, Design.SPACE_ITEM),
                        Dimen.dp(this, Design.SPACE_SM));
                LinearLayout texts = new LinearLayout(this);
                texts.setOrientation(LinearLayout.VERTICAL);
                TextView siteName = Widgets.text(this, site.displayName(), Design.TEXT_BODY,
                        Design.textPrimary, false);
                siteName.setSingleLine(true);
                siteName.setEllipsize(android.text.TextUtils.TruncateAt.END);
                texts.addView(siteName);
                TextView siteStatus = Widgets.text(this, siteStatusText(site), Design.TEXT_CAPTION,
                        Design.textTertiary, false);
                siteStatus.setSingleLine(true);
                siteStatus.setEllipsize(android.text.TextUtils.TruncateAt.END);
                texts.addView(siteStatus);
                row.addView(texts, new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                android.widget.Switch toggle = Widgets.modernSwitch(this);
                toggle.setChecked(site.enabled);
                toggle.setContentDescription(site.displayName() + " 启用开关");
                toggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
                    App.io().execute(() -> repository.dao().setSiteEnabled(site, isChecked));
                });
                row.addView(toggle);
                card.addView(row);
            }
        }
    }

    private String siteStatusText(VideoSite site) {
        if (site.httpsState == VideoSite.HTTPS_DROPPED) {
            return "已丢弃（仅 http，https 探活失败）";
        }
        if (site.healthStatus == 1 && site.healthMs >= 0) {
            return "正常 · " + site.healthMs + "ms";
        }
        if (site.healthStatus == 2) {
            return "失效";
        }
        return "未检测";
    }

    private void recheckSites() {
        Widgets.toast(this, "检测中");
        App.io().execute(() -> {
            List<VideoSite> all = repository.sites();
            for (VideoSite site : all) {
                if (site.enabled && site.isCms()) {
                    repository.probeSite(site);
                }
            }
            App.onMain(() -> {
                if (isFinishing() || isDestroyed()) return;
                reload();
                Widgets.toast(this, "检测完成");
            });
        });
    }

    private void showImportMenu() {
        new GlassDialog.Builder(this)
                .title("导入配置")
                .items(new String[]{"从文件导入", "从链接导入", "粘贴导入"}, index -> {
                    switch (index) {
                        case 0:
                            startFileImport();
                            break;
                        case 1:
                            showUrlImportDialog();
                            break;
                        case 2:
                            showPasteImportDialog();
                            break;
                        default:
                            break;
                    }
                })
                .show();
    }

    private void startFileImport() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"application/json", "text/plain", "text/*"});
        try {
            startActivityForResult(intent, MainActivity.REQ_IMPORT_VIDEO);
        } catch (ActivityNotFoundException e) {
            Widgets.toastLong(this, "这台设备没有文件选择器，无法打开导入");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode == MainActivity.REQ_IMPORT_VIDEO) {
            handleImportResult(data.getData());
        }
    }

    private void handleImportResult(Uri uri) {
        App.io().execute(() -> {
            try {
                String text;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) {
                        throw new Exception("无法打开文件");
                    }
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    long total = 0;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > 20 * 1024 * 1024) {
                            throw new Exception("文件过大");
                        }
                        bos.write(buf, 0, n);
                    }
                    text = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                }
                if (com.taotao.wanxiang.data.AggregateImporter.isAggregate(text)) {
                    App.onMain(() -> AggregateImportUi.tryHandle(
                            this, text, this::reload));
                    return;
                }
                VideoRepository.ImportReport report =
                        repository.importFromText("导入配置", "file", text);
                App.onMain(() -> {
                    showImportReport(report);
                    reload();
                });
            } catch (VideoException e) {
                App.onMain(() -> Widgets.toastLong(this, UiCopy.fail("导入", e)));
            } catch (Exception e) {
                App.onMain(() -> Widgets.toastLong(this,
                        UiCopy.fail("导入", e)));
            }
        });
    }

    private void showUrlImportDialog() {
        EditText input = dialogInput("https 配置地址");
        input.setSingleLine(true);
        new GlassDialog.Builder(this)
                .title("链接导入")
                .content(input)
                .negative("取消", null)
                .positive("导入", () -> {
                    String url = input.getText() == null ? "" : input.getText().toString();
                    App.io().execute(() -> {
                        try {
                            String fetched = repository.fetchConfigText(url);
                            if (com.taotao.wanxiang.data.AggregateImporter
                                    .isAggregate(fetched)) {
                                App.onMain(() -> AggregateImportUi.tryHandle(
                                        this, fetched, this::reload));
                                return;
                            }
                            VideoRepository.ImportReport report =
                                    repository.importFromText(
                                            "导入配置", "url", fetched);
                            App.onMain(() -> {
                                showImportReport(report);
                                reload();
                            });
                        } catch (VideoException e) {
                            App.onMain(() -> Widgets.toastLong(this, UiCopy.fail("导入", e)));
                        }
                    });
                })
                .show();
    }

    private void showPasteImportDialog() {
        EditText input = dialogInput("粘贴 TVBox 配置或聚合源 JSON");
        input.setMinLines(6);
        input.setGravity(Gravity.TOP | Gravity.START);
        new GlassDialog.Builder(this)
                .title("粘贴导入")
                .content(input)
                .negative("取消", null)
                .positive("导入", () -> {
                    String text = input.getText() == null ? "" : input.getText().toString();
                    if (AggregateImportUi.tryHandle(this, text, this::reload)) {
                        return;
                    }
                    App.io().execute(() -> {
                        try {
                            VideoRepository.ImportReport report =
                                    repository.importFromText("导入配置", "paste", text);
                            App.onMain(() -> {
                                showImportReport(report);
                                reload();
                            });
                        } catch (VideoException e) {
                            App.onMain(() -> Widgets.toastLong(this, UiCopy.fail("导入", e)));
                        }
                    });
                })
                .show();
    }

    private EditText dialogInput(String hint) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setTextSize(Design.TEXT_SUB);
        input.setTextColor(Design.textPrimary);
        input.setHintTextColor(Design.textTertiary);
        input.setBackground(Widgets.roundedBg(Design.surfaceAlt, Design.RADIUS_BUTTON, this));
        int pad = Dimen.dp(this, Design.SPACE_ITEM);
        input.setPadding(pad, pad, pad, pad);
        return input;
    }

    private void showImportReport(VideoRepository.ImportReport report) {
        StringBuilder sb = new StringBuilder();
        sb.append("导入 ").append(report.accepted).append(" 个 CMS 站点");
        if (report.skippedSpider > 0) {
            sb.append("\n跳过蜘蛛源 ").append(report.skippedSpider).append(" 个（不支持）");
        }
        if (report.skippedUnknown > 0) {
            sb.append("\n跳过未知站点 ").append(report.skippedUnknown).append(" 个");
        }
        if (report.skippedInvalid > 0) {
            sb.append("\n跳过无效站点 ").append(report.skippedInvalid).append(" 个");
        }
        if (report.duplicateKeys > 0) {
            sb.append("\n重复站点 ").append(report.duplicateKeys).append(" 个（已忽略）");
        }
        if (report.httpSites > 0) {
            sb.append("\n其中 http 站 ").append(report.httpSites)
                    .append(" 个，首次使用时探活 https");
        }
        GlassDialog.info(this, "导入完成", sb.toString());
    }
}
