package com.taotao.wanxiang.music;

import android.app.Activity;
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
import android.widget.Switch;
import android.widget.TextView;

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

public class MusicSourcesActivity extends Activity {

    private static final int REQ_IMPORT_FILE = 4101;

    private MusicDao dao;
    private LinearLayout listRoot;
    private LinearLayout header;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Design.apply(this);
        setTheme(Design.dark ? R.style.AppTheme_Dark : R.style.AppTheme);
        super.onCreate(savedInstanceState);
        dao = new MusicDao(this);
        buildUi();
        setupEdgeToEdge();
        reload();
    }

    private void setupEdgeToEdge() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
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
        root.setBackground(Widgets.fogBackground(this, "音乐源"));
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
        back.setPadding(Dimen.dp(this, 8), Dimen.dp(this, 8),
                Dimen.dp(this, 8), Dimen.dp(this, 8));
        back.setBackground(Widgets.glassPillBg(this));
        back.setClickable(true);
        back.setFocusable(true);
        back.setOnClickListener(v -> finish());
        header.addView(back);
        TextView title = Widgets.text(this, "音乐源管理", Design.TEXT_HEADING,
                Design.textPrimary, true);
        title.setSingleLine(true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = Dimen.dp(this, Design.SPACE_ITEM);
        header.addView(title, titleLp);
        TextView importBtn = Widgets.primaryButton(this, "导入配置");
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
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top;
            if (Build.VERSION.SDK_INT >= 30) {
                top = insets.getInsets(WindowInsets.Type.statusBars()).top;
            } else {
                top = insets.getSystemWindowInsetTop();
            }
            header.setPadding(padH, top + Dimen.dp(this, Design.HEADER_TOP), padH,
                    Dimen.dp(this, Design.HEADER_BOTTOM));
            return insets;
        });
        root.requestApplyInsets();
    }

    private void reload() {
        App.io().execute(() -> {
            List<MusicSource> sources = dao.listSources();
            App.onMain(() -> render(sources));
        });
    }

    private void render(List<MusicSource> sources) {
        listRoot.removeAllViews();
        if (sources.isEmpty()) {
            LinearLayout empty = Widgets.emptyState(this, Icons.TAB_MUSIC,
                    "暂无音乐源", "");
            listRoot.addView(empty);
            TextView sample = Widgets.ghostButton(this, "查看配置格式");
            sample.setOnClickListener(v -> GlassDialog.info(this, "音乐源配置格式",
                    MusicSourceParser.sampleConfig()));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            listRoot.addView(sample, lp);
            return;
        }
        LinearLayout card = Widgets.groupCard(this);
        listRoot.addView(card);
        for (int i = 0; i < sources.size(); i++) {
            MusicSource source = sources.get(i);
            card.addView(sourceRow(source));
            if (i < sources.size() - 1) card.addView(Widgets.insetDivider(this));
        }
    }

    private LinearLayout sourceRow(MusicSource source) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Dimen.dp(this, Design.SPACE_PAGE), Dimen.dp(this, 10),
                Dimen.dp(this, Design.SPACE_SM), Dimen.dp(this, 10));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        row.addView(texts, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView name = Widgets.text(this, source.name, Design.TEXT_BODY,
                Design.textPrimary, false);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(name);
        TextView sub = Widgets.text(this,
                source.host() + " · " + MusicProvider.healthLabel(source.healthStatus),
                Design.TEXT_SUB, Design.textSecondary, false);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(sub);

        Switch toggle = Widgets.modernSwitch(this);
        toggle.setChecked(source.enabled);
        toggle.setContentDescription(source.name + "启用");
        toggle.setOnCheckedChangeListener((btn, checked) -> {
            App.io().execute(() -> dao.setSourceEnabled(source.id, checked));
            if (!checked) {
                MusicPlayer.pauseIfSource(this, source.id);
            }
        });
        row.addView(toggle);
        ImageView more = MusicUi.iconButton(this, Icons.MORE, source.name + "更多", 48);
        more.setOnClickListener(v -> showSourceMenu(source));
        row.addView(more);
        return row;
    }

    private void showSourceMenu(MusicSource source) {
        String[] items = source.configUrl != null && !source.configUrl.isEmpty()
                ? new String[]{"检测", "编辑", "刷新链接配置", "上移", "下移", "删除"}
                : new String[]{"检测", "编辑", "上移", "下移", "删除"};
        GlassDialog.menu(this, source.name, items, which -> {
            String item = items[which];
            switch (item) {
                case "检测":
                    checkSource(source);
                    break;
                case "编辑":
                    editSource(source);
                    break;
                case "刷新链接配置":
                    refreshFromLink(source);
                    break;
                case "上移":
                    App.io().execute(() -> {
                        dao.moveSource(source.id, -1);
                        App.onMain(this::reload);
                    });
                    break;
                case "下移":
                    App.io().execute(() -> {
                        dao.moveSource(source.id, 1);
                        App.onMain(this::reload);
                    });
                    break;
                case "删除":
                    GlassDialog.confirmDanger(this, "删除音乐源",
                            "删除「" + source.name + "」？收藏、歌单与历史保留，"
                                    + "重新导入同源后可恢复。",
                            "删除", () -> {
                                MusicPlayer.pauseIfSource(this, source.id);
                                App.io().execute(() -> {
                                dao.deleteSource(source.id);
                                App.onMain(this::reload);
                                });
                            });
                    break;
                default:
                    break;
            }
        });
    }

    private void checkSource(MusicSource source) {
        EditText wordInput = input("测试词", MusicProvider.DEFAULT_TEST_WORD);
        new GlassDialog.Builder(this)
                .title("检测音乐源")
                .content(wordInput)
                .positive("检测", () -> {
                    String word = wordInput.getText().toString().trim();
                    Widgets.toast(this, "检测中…");
                    App.io().execute(() -> {
                        MusicProvider.CheckResult check =
                                MusicProvider.checkSource(source, word);
                        if (check.countsAsHealth) {
                            dao.updateSourceHealth(source.id, check.status);
                        }
                        App.onMain(() -> {
                            Widgets.toastLong(this,
                                    source.name + "：" + check.message);
                            reload();
                        });
                    });
                })
                .negative("取消", null)
                .show();
    }

    private void editSource(MusicSource source) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        EditText nameInput = input("名称", source.name);
        EditText baseInput = input("https://", source.baseUrl);
        EditText searchInput = input("/tracks?q={query}&page={page}", source.search);
        EditText playInput = input("/tracks/{id}/stream", source.play);
        form.addView(nameInput);
        form.addView(baseInput);
        form.addView(searchInput);
        form.addView(playInput);
        new GlassDialog.Builder(this)
                .title("编辑音乐源")
                .content(form)
                .positive("保存", () -> {
                    MusicSource edited = source.copy();
                    edited.name = nameInput.getText().toString().trim();
                    edited.baseUrl = baseInput.getText().toString().trim();
                    edited.search = searchInput.getText().toString().trim();
                    edited.play = playInput.getText().toString().trim();
                    String error = MusicSourceParser.validate(edited);
                    if (error != null) {
                        Widgets.toast(this, error);
                        return;
                    }
                    App.io().execute(() -> {
                        dao.updateSourceConfig(edited);
                        App.onMain(this::reload);
                    });
                })
                .negative("取消", null)
                .show();
    }

    private EditText input(String hint, String value) {
        EditText edit = new EditText(this);
        edit.setHint(hint);
        edit.setText(value);
        edit.setSingleLine(true);
        edit.setTextSize(Design.TEXT_BODY);
        edit.setTextColor(Design.textPrimary);
        edit.setHintTextColor(Design.textTertiary);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Dimen.dp(this, Design.SPACE_SM);
        edit.setLayoutParams(lp);
        return edit;
    }

    private void showImportMenu() {
        GlassDialog.menu(this, "导入配置",
                new String[]{"从文件导入", "从链接导入", "粘贴导入"}, which -> {
                    if (which == 0) {
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("*/*");
                        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                                new String[]{"application/json", "text/plain", "*/*"});
                        try {
                            startActivityForResult(intent, REQ_IMPORT_FILE);
                        } catch (Exception e) {
                            Widgets.toast(this, "无法打开文件选择器");
                        }
                    } else if (which == 1) {
                        showLinkImport();
                    } else {
                        showPasteImport();
                    }
                });
    }

    private void showLinkImport() {
        EditText edit = input("https://", "");
        new GlassDialog.Builder(this)
                .title("从链接导入")
                .content(edit)
                .positive("拉取", () -> {
                    String url = edit.getText().toString().trim();
                    if (url.isEmpty()) return;
                    Widgets.toast(this, "拉取中…");
                    App.io().execute(() -> {
                        try {
                            String text = MusicProvider.fetchConfig(url);
                            App.onMain(() -> previewImport(text, url));
                        } catch (Exception e) {
                            App.onMain(() -> Widgets.toast(this,
                                    UiCopy.fail("拉取", e)));
                        }
                    });
                })
                .negative("取消", null)
                .show();
    }

    private void refreshFromLink(MusicSource source) {
        Widgets.toast(this, "刷新中…");
        App.io().execute(() -> {
            try {
                String text = MusicProvider.fetchConfig(source.configUrl);
                App.onMain(() -> previewImport(text, source.configUrl));
            } catch (Exception e) {
                App.onMain(() -> Widgets.toast(this, UiCopy.fail("刷新", e)));
            }
        });
    }

    private void showPasteImport() {
        EditText edit = new EditText(this);
        edit.setHint("粘贴音乐源或聚合源 JSON");
        edit.setMinLines(6);
        edit.setTextSize(Design.TEXT_BODY);
        edit.setTextColor(Design.textPrimary);
        edit.setHintTextColor(Design.textTertiary);
        new GlassDialog.Builder(this)
                .title("粘贴导入")
                .content(edit)
                .positive("预览", () -> previewImport(
                        edit.getText().toString(), ""))
                .negative("取消", null)
                .show();
    }

    private void previewImport(String text, String configUrl) {
        if (AggregateImportUi.tryHandle(this, text, this::reload)) {
            return;
        }
        MusicSourceParser.Result parsed = MusicSourceParser.parseConfig(text);
        if (!parsed.ok()) {
            String message = parsed.errors.isEmpty()
                    ? "没有可导入的音乐源" : String.join("\n", parsed.errors);
            GlassDialog.info(this, "导入失败", message);
            return;
        }
        App.io().execute(() -> {
            List<MusicSource> existing = dao.listSources();
            int added = 0;
            int updated = 0;
            StringBuilder domains = new StringBuilder();
            for (MusicSource s : parsed.sources) {
                boolean found = false;
                for (MusicSource e : existing) {
                    if (e.id.equals(s.id)) found = true;
                }
                if (found) updated++;
                else added++;
                if (domains.length() > 0) domains.append("、");
                domains.append(s.host());
            }
            StringBuilder message = new StringBuilder();
            message.append("来源：").append(domains);
            for (MusicSource s : parsed.sources) {
                message.append("\n").append(s.name)
                        .append(" v").append(s.protocolVersion);
                String operations = MusicV3.describeOperations(s);
                if (!operations.isEmpty()) {
                    message.append(" ").append(operations);
                }
                message.append(" 媒体域名：");
                if (s.mediaHosts.isEmpty()) {
                    message.append(s.host());
                } else {
                    for (int i = 0; i < s.mediaHosts.size(); i++) {
                        if (i > 0) message.append("、");
                        String host = s.mediaHosts.get(i);
                        message.append("*".equals(host) ? "任意 HTTPS 域名" : host);
                    }
                }
            }
            message.append("\n新增 ").append(added).append("，覆盖 ").append(updated);
            if (!parsed.errors.isEmpty()) {
                message.append("\n错误：").append(String.join("；", parsed.errors));
            }
            App.onMain(() -> new GlassDialog.Builder(this)
                    .title("导入音乐源")
                    .message(message.toString())
                    .positive("导入", () -> App.io().execute(() -> {
                        MusicDao.ImportOutcome outcome =
                                dao.importSources(parsed.sources, configUrl);
                        App.onMain(() -> {
                            StringBuilder done = new StringBuilder();
                            done.append("新增 ").append(outcome.added)
                                    .append("，更新 ").append(outcome.updated);
                            if (!outcome.conflicts.isEmpty()) {
                                done.append("\n").append(
                                        String.join("\n", outcome.conflicts));
                            }
                            Widgets.toastLong(this, done.toString());
                            reload();
                        });
                    }))
                    .negative("取消", null)
                    .show());
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_IMPORT_FILE || resultCode != RESULT_OK
                || data == null || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        App.io().execute(() -> {
            try {
                String text = readText(uri);
                App.onMain(() -> previewImport(text, ""));
            } catch (Exception e) {
                App.onMain(() -> Widgets.toast(this, "文件读取失败"));
            }
        });
    }

    private String readText(Uri uri) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IllegalStateException("无法打开文件");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
                if (out.size() > 20 * 1024 * 1024) {
                    throw new IllegalStateException("配置超过 20 MiB 上限");
                }
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
