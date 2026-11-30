package com.taotao.reading.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;

import com.taotao.reading.MainActivity;
import com.taotao.reading.data.SourceDao;
import com.taotao.reading.source.BookSource;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Dimen;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** 书源页：导入（文件/粘贴）、启用停用、删除。本应用不内置任何书源。 */
public class SourcesPage extends PageView {

    private final SourceDao sourceDao;
    private final List<SourceDao.SourceRow> rows = new ArrayList<>();
    private ListView list;
    private SourceAdapter adapter;
    private LinearLayout emptyView;
    private TextView countText;
    private LinearLayout header;

    public SourcesPage(Context context) {
        super(context);
        sourceDao = new SourceDao(context);
        buildUi(context);
        reload();
    }

    private void buildUi(Context ctx) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        int padH = Dimen.dp(ctx, Design.SPACE_PAGE);

        header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(padH, Dimen.dp(ctx, 10), padH, Dimen.dp(ctx, 2));
        header.addView(Widgets.pageTitle(ctx, "书源"));
        countText = Widgets.text(ctx, "", Design.TEXT_SUB, Design.textSecondary, false);
        header.addView(countText);
        header.addView(Widgets.text(ctx, "本应用不内置任何书源，导入你信任的 Legado 格式书源 JSON 即可使用。",
                Design.TEXT_CAPTION, Design.textTertiary, false));
        root.addView(header);

        LinearLayout buttons = new LinearLayout(ctx);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(padH, Dimen.dp(ctx, 10), padH, Dimen.dp(ctx, 6));
        TextView fileBtn = Widgets.primaryButton(ctx, "从文件导入");
        fileBtn.setOnClickListener(v -> startFileImport());
        TextView pasteBtn = Widgets.ghostButton(ctx, "粘贴导入");
        pasteBtn.setOnClickListener(v -> showPasteDialog());
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        b2.leftMargin = Dimen.dp(ctx, 10);
        buttons.addView(fileBtn, b1);
        buttons.addView(pasteBtn, b2);
        root.addView(buttons);

        list = new ListView(ctx);
        list.setDivider(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        list.setDividerHeight(Dimen.dp(ctx, 10));
        list.setPadding(padH, Dimen.dp(ctx, 6), padH, Dimen.dp(ctx, 24));
        list.setClipToPadding(false);
        adapter = new SourceAdapter(ctx);
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        emptyView = Widgets.emptyState(ctx, Icons.TAB_SOURCE, "还没有书源",
                "导入书源后，就能在「发现」里搜书了");
        emptyView.setVisibility(GONE);
        addView(emptyView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    @Override
    public void onInsetsChanged(int topInsetPx, int bottomSpacePx) {
        super.onInsetsChanged(topInsetPx, bottomSpacePx);
        if (header != null) {
            header.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE),
                    topInsetPx + Dimen.dp(getContext(), 10),
                    Dimen.dp(getContext(), Design.SPACE_PAGE), Dimen.dp(getContext(), 2));
        }
        if (list != null) {
            list.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE), Dimen.dp(getContext(), 6),
                    Dimen.dp(getContext(), Design.SPACE_PAGE), bottomSpacePx);
        }
    }

    @Override
    public void onShown() {
        reload();
    }

    public void reload() {
        App.io().execute(() -> {
            List<SourceDao.SourceRow> all = sourceDao.listAll();
            App.onMain(() -> {
                rows.clear();
                rows.addAll(all);
                adapter.notifyDataSetChanged();
                long enabled = all.stream().filter(r -> r.enabled).count();
                countText.setText(all.isEmpty() ? "尚未导入书源"
                        : "共 " + all.size() + " 个，已启用 " + enabled + " 个");
                emptyView.setVisibility(all.isEmpty() ? VISIBLE : GONE);
                list.setVisibility(all.isEmpty() ? GONE : VISIBLE);
            });
        });
    }

    // ---------- 导入 ----------

    private void startFileImport() {
        Context ctx = getContext();
        if (!(ctx instanceof Activity)) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"application/json", "text/plain", "text/*"});
        ((Activity) ctx).startActivityForResult(intent, MainActivity.REQ_IMPORT_SOURCE);
    }

    public void handleImportResult(Uri uri) {
        Context ctx = getContext();
        App.io().execute(() -> {
            try {
                String text;
                try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new Exception("无法打开文件");
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    long total = 0;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > 20 * 1024 * 1024) throw new Exception("文件过大");
                        bos.write(buf, 0, n);
                    }
                    text = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                }
                int count = importJson(text);
                App.onMain(() -> {
                    Widgets.toast(ctx, count > 0 ? "成功导入 " + count + " 个书源" : "没有解析到有效书源");
                    reload();
                });
            } catch (Exception e) {
                String msg = e.getMessage() == null ? "未知错误" : e.getMessage();
                App.onMain(() -> Widgets.toastLong(ctx, "导入失败：" + msg));
            }
        });
    }

    private void showPasteDialog() {
        Context ctx = getContext();
        EditText input = new EditText(ctx);
        input.setHint("粘贴书源 JSON（单个对象或数组）");
        input.setTextSize(Design.TEXT_SUB);
        input.setTextColor(Design.textPrimary);
        input.setMinLines(6);
        input.setGravity(Gravity.TOP | Gravity.START);
        int pad = Dimen.dp(ctx, 20);
        LinearLayout box = new LinearLayout(ctx);
        box.setPadding(pad, Dimen.dp(ctx, 8), pad, 0);
        box.addView(input, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(ctx)
                .setTitle("粘贴导入书源")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("导入", (d, w) -> {
                    String text = input.getText() == null ? "" : input.getText().toString();
                    App.io().execute(() -> {
                        int count = importJson(text);
                        App.onMain(() -> {
                            Widgets.toast(ctx, count > 0
                                    ? "成功导入 " + count + " 个书源" : "没有解析到有效书源，检查 JSON 格式");
                            reload();
                        });
                    });
                })
                .show();
    }

    /** 解析并入库，返回成功条数。坏条目跳过不影响整体。 */
    private int importJson(String text) {
        if (text == null || text.trim().isEmpty()) return 0;
        List<BookSource> sources;
        try {
            sources = BookSource.parseArray(text);
        } catch (Exception e) {
            return 0;
        }
        int ok = 0;
        for (BookSource s : sources) {
            try {
                SourceDao.SourceRow row = new SourceDao.SourceRow();
                row.url = s.bookSourceUrl;
                row.name = s.bookSourceName;
                row.group = s.bookSourceGroup;
                row.enabled = s.enabled;
                row.rawJson = s.rawJson;
                sourceDao.upsert(row);
                ok++;
            } catch (Exception ignored) {
            }
        }
        return ok;
    }

    private void confirmDelete(SourceDao.SourceRow row) {
        Context ctx = getContext();
        new AlertDialog.Builder(ctx)
                .setTitle("删除书源")
                .setMessage("确定要删除书源「" + (row.name == null ? row.url : row.name) + "」吗？")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (d, w) -> {
                    App.io().execute(() -> {
                        sourceDao.delete(row.url);
                        App.onMain(() -> {
                            Widgets.toast(ctx, "已删除");
                            reload();
                        });
                    });
                })
                .show();
    }

    // ---------- 列表 ----------

    private class SourceAdapter extends BaseAdapter {
        private final Context ctx;

        SourceAdapter(Context ctx) { this.ctx = ctx; }

        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int position) { return rows.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            TextView name, url;
            Switch toggle;
            if (convertView == null) {
                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(Widgets.pressBg(ctx, Design.surface, Design.RADIUS_CARD));
                int p = Dimen.dp(ctx, 12);
                row.setPadding(p, p, Dimen.dp(ctx, 8), p);
                row.setLayoutParams(new android.widget.AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                LinearLayout texts = new LinearLayout(ctx);
                texts.setOrientation(LinearLayout.VERTICAL);
                name = Widgets.text(ctx, "", Design.TEXT_BODY, Design.textPrimary, true);
                name.setMaxLines(1);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                name.setTag("name");
                url = Widgets.text(ctx, "", Design.TEXT_CAPTION, Design.textTertiary, false);
                url.setMaxLines(1);
                url.setEllipsize(android.text.TextUtils.TruncateAt.END);
                url.setTag("url");
                texts.addView(name);
                texts.addView(url);
                row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                toggle = new Switch(ctx);
                toggle.setTag("toggle");
                row.addView(toggle);

                TextView del = Widgets.text(ctx, "", Design.TEXT_BODY, Design.danger, false);
                del.setTag("del");
                android.widget.ImageView delIcon = new android.widget.ImageView(ctx);
                delIcon.setImageDrawable(Icons.of(ctx, Icons.TRASH, Design.danger, 20));
                delIcon.setTag("delIcon");
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        Dimen.dp(ctx, 36), Dimen.dp(ctx, 36));
                delIcon.setPadding(Dimen.dp(ctx, 8), Dimen.dp(ctx, 8), Dimen.dp(ctx, 8), Dimen.dp(ctx, 8));
                row.addView(delIcon, dlp);
            } else {
                row = (LinearLayout) convertView;
                name = (TextView) row.findViewWithTag("name");
                url = (TextView) row.findViewWithTag("url");
                toggle = (Switch) row.findViewWithTag("toggle");
            }
            SourceDao.SourceRow r = rows.get(position);
            name.setText(r.name == null || r.name.isEmpty() ? "(未命名书源)" : r.name);
            url.setText(r.url == null ? "" : r.url);
            toggle.setOnCheckedChangeListener(null);
            toggle.setChecked(r.enabled);
            toggle.setOnCheckedChangeListener((btn, checked) -> {
                r.enabled = checked;
                App.io().execute(() -> sourceDao.setEnabled(r.url, checked));
                Widgets.toast(ctx, checked ? "已启用" : "已停用");
            });
            android.widget.ImageView delIcon =
                    (android.widget.ImageView) row.findViewWithTag("delIcon");
            delIcon.setOnClickListener(v -> confirmDelete(r));
            return row;
        }
    }
}
