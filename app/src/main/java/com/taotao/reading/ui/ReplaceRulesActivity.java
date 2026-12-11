package com.taotao.reading.ui;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.taotao.reading.R;
import com.taotao.reading.data.ReplaceDao;
import com.taotao.reading.data.ReplaceRule;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Dimen;
import com.taotao.reading.util.ReplaceRuleImport;
import com.taotao.reading.util.RuleDisplay;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

public class ReplaceRulesActivity extends Activity {

    private static final int REQ_IMPORT_RULES = 0x51;
    private static final int REQ_EXPORT_RULES = 0x52;

    private ReplaceDao dao;

    private final List<ReplaceRule> rules = new ArrayList<>();
    private final List<Object> items = new ArrayList<>();
    private ListView ruleList;
    private View emptyView;
    private TextView emptyTitle;
    private LinearLayout chipRow;
    private String selectedGroup = "全部";
    private String query = "";
    private RuleAdapter adapter;
    private int reloadSeq;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Design.apply(this);
        setTheme(Design.dark ? R.style.AppTheme_Dark : R.style.AppTheme);
        super.onCreate(savedInstanceState);
        setupEdgeToEdge();
        dao = new ReplaceDao(this);
        buildUi();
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

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int padH = Dimen.dp(this, Design.SPACE_PAGE);
        content.setPadding(padH, Dimen.dp(this, Design.SPACE_ITEM), padH, Dimen.dp(this, 32));
        root.addView(content, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(padH, Dimen.dp(this, Design.SPACE_SM), padH, Dimen.dp(this, Design.SPACE_SM));
        ImageView back = new ImageView(this);
        back.setImageDrawable(Icons.of(this, Icons.BACK, Design.textPrimary, 22));
        back.setBackground(Widgets.pressBg(this, Design.surfaceAlt, Design.RADIUS_PILL));
        int bp = Dimen.dp(this, 9);
        back.setPadding(bp, bp, bp, bp);
        back.setClickable(true);
        back.setOnClickListener(v -> finish());
        topBar.addView(back, new LinearLayout.LayoutParams(Dimen.dp(this, 40), Dimen.dp(this, 40)));
        TextView title = Widgets.text(this, "净化规则", Design.TEXT_HEADING, Design.textPrimary, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Dimen.dp(this, Design.SPACE_ITEM);
        topBar.addView(title, tlp);
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        topLp.gravity = Gravity.TOP;
        root.addView(topBar, topLp);

        EditText searchEt = new EditText(this);
        searchEt.setHint("搜索规则");
        searchEt.setSingleLine(true);
        searchEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        searchEt.setTextSize(Design.TEXT_BODY);
        searchEt.setTextColor(Design.textPrimary);
        searchEt.setHintTextColor(Design.textTertiary);
        searchEt.setBackground(Widgets.roundedBg(Design.surfaceAlt, Design.RADIUS_PILL, this));
        int searchPadH = Dimen.dp(this, Design.SPACE_SECTION);
        int searchPadV = Dimen.dp(this, Design.HEADER_TOP);
        searchEt.setPadding(searchPadH, searchPadV, searchPadH, searchPadV);
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        searchLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        content.addView(searchEt, searchLp);
        searchEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence cs, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence cs, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) {
                query = e == null ? "" : e.toString();
                applyFilter();
            }
        });

        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipScroll.addView(chipRow);
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        chipLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        chipLp.leftMargin = -padH;
        chipLp.rightMargin = -padH;
        chipRow.setPadding(padH, 0, padH, 0);
        content.addView(chipScroll, chipLp);

        emptyView = Widgets.emptyState(this, Icons.LIST, "还没有净化规则", null);
        emptyTitle = (TextView) ((LinearLayout) emptyView).getChildAt(1);
        emptyView.setVisibility(View.GONE);
        LinearLayout.LayoutParams evlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        evlp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        content.addView(emptyView, evlp);

        ruleList = new ListView(this);
        ruleList.setDivider(new ColorDrawable(Design.divider));
        ruleList.setDividerHeight(Math.max(1, Dimen.dp(this, 0.6f)));
        ruleList.setSelector(android.R.color.transparent);
        adapter = new RuleAdapter();
        ruleList.setAdapter(adapter);
        LinearLayout.LayoutParams lblp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        lblp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);

        lblp.leftMargin = -padH;
        lblp.rightMargin = -padH;
        content.addView(ruleList, lblp);

        TextView addBtn = Widgets.primaryButton(this, "添加规则");
        addBtn.setOnClickListener(v -> showEdit(null));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Dimen.dp(this, Design.SPACE_SECTION);
        content.addView(addBtn, alp);

        LinearLayout ioRow = new LinearLayout(this);
        ioRow.setOrientation(LinearLayout.HORIZONTAL);
        int ioBtnH = Dimen.dp(this, 48);
        TextView fileBtn = ioButton("从文件导入");
        fileBtn.setOnClickListener(v -> startFileImport());
        TextView pasteBtn = ioButton("粘贴导入");
        pasteBtn.setOnClickListener(v -> showPasteImportDialog());
        TextView exportBtn = ioButton("导出");
        exportBtn.setOnClickListener(v -> startExport());
        ioRow.addView(fileBtn, new LinearLayout.LayoutParams(0, ioBtnH, 1f));
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0, ioBtnH, 1f);
        midLp.leftMargin = Dimen.dp(this, Design.HEADER_TOP);
        ioRow.addView(pasteBtn, midLp);
        LinearLayout.LayoutParams expLp = new LinearLayout.LayoutParams(0, ioBtnH, 1f);
        expLp.leftMargin = Dimen.dp(this, Design.HEADER_TOP);
        ioRow.addView(exportBtn, expLp);
        LinearLayout.LayoutParams iolp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        iolp.topMargin = Dimen.dp(this, Design.HEADER_TOP);
        content.addView(ioRow, iolp);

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
            topBar.setPadding(padH, top + Dimen.dp(this, Design.SPACE_SM), padH, Dimen.dp(this, Design.SPACE_SM));
            content.setPadding(padH, top + Dimen.dp(this, 64), padH, Dimen.dp(this, 32) + bottom);
            return insets;
        });
        root.requestApplyInsets();
    }

    private void reload() {
        final int seq = ++reloadSeq;
        App.io().execute(() -> {
            final List<ReplaceRule> loaded = dao.listAll();
            App.onMain(() -> {

                if (isFinishing() || isDestroyed() || seq != reloadSeq) return;
                rules.clear();
                if (loaded != null) rules.addAll(loaded);
                rebuildChips();
                applyFilter();
            });
        });
    }

    private void rebuildChips() {
        LinkedHashSet<String> groups = new LinkedHashSet<>();
        List<ReplaceRule> sorted = new ArrayList<>(rules);
        Collections.sort(sorted, Comparator.comparingInt(r -> RuleDisplay.groupRank(r.group)));
        for (ReplaceRule r : sorted) groups.add(RuleDisplay.groupLabel(r.group));
        if (!"全部".equals(selectedGroup) && !groups.contains(selectedGroup)) {
            selectedGroup = "全部";
        }
        chipRow.removeAllViews();
        chipRow.addView(chip("全部"));
        for (String g : groups) chipRow.addView(chip(g));
    }

    private TextView chip(final String label) {
        boolean selected = label.equals(selectedGroup);
        TextView c = Widgets.text(this, label, Design.TEXT_SUB,
                selected ? 0xFFFFFFFF : Design.textPrimary, selected);
        c.setGravity(Gravity.CENTER);
        c.setSingleLine(true);
        c.setBackground(Widgets.pressBg(this,
                selected ? Design.accent : Design.surfaceAlt, Design.RADIUS_PILL));
        int padH = Dimen.dp(this, Design.SPACE_SECTION);
        int padV = Dimen.dp(this, Design.SPACE_SM);
        c.setPadding(padH, padV, padH, padV);
        c.setClickable(true);
        c.setOnClickListener(v -> {
            selectedGroup = label;
            rebuildChips();
            applyFilter();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Dimen.dp(this, Design.SPACE_SM);
        c.setLayoutParams(lp);
        return c;
    }

    private void applyFilter() {
        List<ReplaceRule> filtered = new ArrayList<>();
        for (ReplaceRule r : rules) {
            if (!"全部".equals(selectedGroup)
                    && !selectedGroup.equals(RuleDisplay.groupLabel(r.group))) {
                continue;
            }
            if (!RuleDisplay.matches(r.name, r.group, r.pattern, r.replacement, query)) {
                continue;
            }
            filtered.add(r);
        }
        Collections.sort(filtered,
                Comparator.comparingInt(r -> RuleDisplay.groupRank(r.group)));
        items.clear();
        boolean withHeaders = query.trim().isEmpty() && "全部".equals(selectedGroup);
        String lastGroup = null;
        for (ReplaceRule r : filtered) {
            String g = RuleDisplay.groupLabel(r.group);
            if (withHeaders && !g.equals(lastGroup)) {
                items.add(g);
                lastGroup = g;
            }
            items.add(r);
        }
        boolean empty = items.isEmpty();
        emptyTitle.setText(rules.isEmpty() ? "还没有净化规则" : "没有匹配的规则");
        emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
        ruleList.setVisibility(empty ? View.GONE : View.VISIBLE);
        adapter.notifyDataSetChanged();
    }

    private class RuleAdapter extends BaseAdapter {
        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int position) {
            return items.get(position) instanceof String ? 1 : 0;
        }
        @Override public boolean isEnabled(int position) {
            return !(items.get(position) instanceof String);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Object item = items.get(position);
            if (item instanceof String) {
                TextView header;
                if (convertView == null) {
                    header = Widgets.text(ReplaceRulesActivity.this, "",
                            Design.TEXT_SUB, Design.textTertiary, true);
                    int padH = Dimen.dp(ReplaceRulesActivity.this, Design.SPACE_PAGE);
                    header.setPadding(padH, Dimen.dp(ReplaceRulesActivity.this, Design.SPACE_SECTION),
                            padH, Dimen.dp(ReplaceRulesActivity.this, Design.SPACE_SM));
                    header.setBackgroundColor(Design.bg);
                } else {
                    header = (TextView) convertView;
                }
                header.setText((String) item);
                return header;
            }
            RowHolder h;
            if (convertView == null) {

                LinearLayout row = Widgets.settingRow(ReplaceRulesActivity.this, " ", " ");
                LinearLayout texts = (LinearLayout) row.getChildAt(0);
                h = new RowHolder();
                h.row = row;
                h.title = (TextView) texts.getChildAt(0);
                h.summary = (TextView) texts.getChildAt(1);
                h.toggle = Widgets.modernSwitch(ReplaceRulesActivity.this);
                row.addView(h.toggle);
                row.setTag(h);
            } else {
                h = (RowHolder) convertView.getTag();
            }
            final ReplaceRule r = (ReplaceRule) item;
            h.title.setText(RuleDisplay.displayName(r.name, r.pattern, r.group));
            h.summary.setText(RuleDisplay.summary(r.group, r.replacement));

            h.toggle.setOnCheckedChangeListener(null);
            h.toggle.setChecked(r.enabled);
            h.toggle.setOnCheckedChangeListener((btn, checked) -> toggleEnabled(r, checked));
            h.row.setOnClickListener(v -> showEdit(r));
            return h.row;
        }
    }

    private static class RowHolder {
        LinearLayout row;
        TextView title;
        TextView summary;
        android.widget.Switch toggle;
    }

    private void toggleEnabled(final ReplaceRule r, final boolean checked) {

        r.enabled = checked;
        App.io().execute(() -> {
            boolean ok = dao.update(r);
            if (!ok) {
                App.onMain(() -> {
                    if (isFinishing()) return;
                    r.enabled = !checked;
                    adapter.notifyDataSetChanged();
                    Widgets.toast(ReplaceRulesActivity.this, "保存失败，已还原");
                });
            }
        });
    }

    private void showEdit(final ReplaceRule rule) {
        final boolean isNew = rule == null;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        final EditText nameEt = field("名称（可空）", isNew ? "" : nn(rule.name));
        final EditText patternEt = field("正则表达式", isNew ? "" : nn(rule.pattern));
        final EditText replacementEt = field("替换为（可空，支持 $1 分组引用）",
                isNew ? "" : nn(rule.replacement));
        final EditText groupEt = field("分组（可空）", isNew ? "" : nn(rule.group));
        box.addView(nameEt);
        box.addView(withTopMargin(patternEt, Design.HEADER_TOP));
        box.addView(withTopMargin(replacementEt, Design.HEADER_TOP));
        box.addView(withTopMargin(groupEt, Design.HEADER_TOP));

        final GlassDialog.Handle[] holder = new GlassDialog.Handle[1];
        if (!isNew) {
            TextView del = Widgets.text(this, "删除这条规则", Design.TEXT_BODY, Design.danger, true);
            del.setGravity(Gravity.CENTER);
            del.setMinimumHeight(Dimen.dp(this, 40));
            del.setBackground(Widgets.pressBg(this, android.graphics.Color.TRANSPARENT,
                    Design.RADIUS_BUTTON));
            del.setClickable(true);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
            box.addView(del, dlp);
            del.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                confirmDelete(rule);
            });
        }

        GlassDialog.Handle d = new GlassDialog.Builder(this)
                .title(isNew ? "添加规则" : "编辑规则")
                .content(box)
                .negative("取消", null)
                .positive("保存", () -> saveRule(rule, isNew,
                        nameEt.getText().toString(),
                        patternEt.getText().toString(),
                        replacementEt.getText().toString(),
                        groupEt.getText().toString()))
                .build();
        holder[0] = d;
        d.show();
    }

    private void saveRule(ReplaceRule existing, boolean isNew,
                          String name, String pattern, String replacement, String group) {
        String p = pattern == null ? "" : pattern.trim();
        if (p.isEmpty()) {
            Widgets.toast(this, "正则表达式不能为空");
            return;
        }
        try {
            Pattern.compile(p);
        } catch (Exception e) {
            Widgets.toast(this, "正则表达式不合法，未保存");
            return;
        }
        final ReplaceRule r = isNew ? new ReplaceRule() : existing;
        String n = name == null ? "" : name.trim();
        r.name = n.isEmpty() ? p : n;
        r.pattern = p;
        r.replacement = replacement == null ? "" : replacement;
        r.group = group == null ? "" : group.trim();
        if (isNew) {
            r.enabled = true;
        }
        App.io().execute(() -> {

            final boolean ok = isNew ? dao.insert(r) > 0 : dao.update(r);
            App.onMain(() -> {
                if (isFinishing()) return;
                if (ok) {
                    Widgets.toast(this, "已保存");
                    reload();
                } else {
                    Widgets.toast(this, "保存失败，请重试");
                }
            });
        });
    }

    private void confirmDelete(final ReplaceRule rule) {
        String label = rule.name == null || rule.name.isEmpty() ? "这条规则" : "「" + rule.name + "」";
        GlassDialog.confirmDanger(this, "删除规则",
                "确定删除" + label + "吗？删除后正文将不再应用它。",
                "删除", () -> App.io().execute(() -> {

                    final boolean ok = dao.delete(rule.id);
                    App.onMain(() -> {
                        if (isFinishing()) return;
                        if (ok) {
                            Widgets.toast(this, "已删除");
                            reload();
                        } else {
                            Widgets.toast(this, "删除失败，请重试");
                        }
                    });
                }));
    }

    private void startFileImport() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"application/json", "text/plain", "text/*"});
        try {
            startActivityForResult(intent, REQ_IMPORT_RULES);
        } catch (ActivityNotFoundException e) {

            Widgets.toastLong(this, "这台设备没有文件选择器，无法打开导入");
        }
    }

    private void startExport() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, "replace_rules.json");
        try {
            startActivityForResult(intent, REQ_EXPORT_RULES);
        } catch (ActivityNotFoundException e) {
            Widgets.toastLong(this, "这台设备没有文件选择器，无法打开导出");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        if (requestCode == REQ_IMPORT_RULES) {
            App.io().execute(() -> {
                try {
                    importText(readText(uri));
                } catch (Exception e) {
                    String msg = e.getMessage() == null ? "未知错误" : e.getMessage();
                    App.onMain(() -> {
                        if (!isFinishing()) Widgets.toastLong(this, "导入失败：" + msg);
                    });
                }
            });
        } else if (requestCode == REQ_EXPORT_RULES) {
            App.io().execute(() -> {
                try {
                    String json = ReplaceRuleImport.toLegadoJson(dao.listAll());
                    try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                        if (out == null) throw new Exception("无法写入文件");
                        out.write(json.getBytes(StandardCharsets.UTF_8));
                    }
                    App.onMain(() -> {
                        if (!isFinishing()) Widgets.toast(this, "已导出净化规则");
                    });
                } catch (Exception e) {
                    String msg = e.getMessage() == null ? "未知错误" : e.getMessage();
                    App.onMain(() -> {
                        if (!isFinishing()) Widgets.toastLong(this, "导出失败：" + msg);
                    });
                }
            });
        }
    }

    private String readText(Uri uri) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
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
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private void showPasteImportDialog() {
        EditText input = new EditText(this);
        input.setHint("粘贴净化规则 JSON（Legado 格式，单个对象或数组）");
        input.setTextSize(Design.TEXT_SUB);
        input.setTextColor(Design.textPrimary);
        input.setHintTextColor(Design.textTertiary);
        input.setMinLines(6);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setBackground(Widgets.roundedBg(Design.surfaceAlt, Design.RADIUS_BUTTON, this));
        int pad = Dimen.dp(this, Design.SPACE_ITEM);
        input.setPadding(pad, pad, pad, pad);
        new GlassDialog.Builder(this)
                .title("粘贴导入净化规则")
                .content(input)
                .negative("取消", null)
                .positive("导入", () -> {
                    String text = input.getText() == null ? "" : input.getText().toString();
                    App.io().execute(() -> importText(text));
                })
                .show();
    }

    private void importText(String text) {
        ReplaceRuleImport.Result res = ReplaceRuleImport.parse(text);

        ReplaceRuleImport.dedupe(res, dao.listAll());
        ReplaceDao.InsertResult inserted = dao.insertAllWithResult(res.rules);
        final int okCount = inserted.ok;
        final int failed = inserted.failed;
        final int skipped = res.skippedInvalid + res.skippedScoped + res.skippedDuplicate;
        final int invalid = res.skippedInvalid;
        final int scoped = res.skippedScoped;
        final int dup = res.skippedDuplicate;
        App.onMain(() -> {
            if (isFinishing()) return;
            if (okCount == 0 && skipped == 0 && failed == 0) {
                Widgets.toastLong(this, "没有解析到有效净化规则，检查 JSON 格式");
            } else {
                StringBuilder msg = new StringBuilder("导入成功 " + okCount + " 条");
                if (skipped > 0) {
                    msg.append("，跳过 ").append(skipped)
                            .append(" 条（非法 ").append(invalid)
                            .append(" 条，带作用范围 ").append(scoped)
                            .append(" 条，重复 ").append(dup).append(" 条）");
                }
                if (failed > 0) {
                    msg.append("，写入失败 ").append(failed).append(" 条");
                }
                if (skipped == 0 && failed == 0) {
                    Widgets.toast(this, msg.toString());
                } else {
                    Widgets.toastLong(this, msg.toString());
                }
            }
            reload();
        });
    }

    private TextView ioButton(String label) {
        TextView b = Widgets.ghostButton(this, label);
        b.setSingleLine(true);
        b.setPadding(Dimen.dp(this, 6), 0, Dimen.dp(this, 6), 0);
        return b;
    }

    private EditText field(String hint, String value) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(value);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        et.setTextSize(Design.TEXT_BODY);
        et.setTextColor(Design.textPrimary);
        et.setHintTextColor(Design.textTertiary);
        et.setBackground(Widgets.roundedBg(Design.surfaceAlt, Design.RADIUS_BUTTON, this));
        int padH = Dimen.dp(this, Design.SPACE_ITEM);
        int padV = Dimen.dp(this, Design.HEADER_TOP);
        et.setPadding(padH, padV, padH, padV);
        et.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return et;
    }

    private View withTopMargin(View v, int dp) {
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) v.getLayoutParams();
        if (lp == null) {
            lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        }
        lp.topMargin = Dimen.dp(this, dp);
        v.setLayoutParams(lp);
        return v;
    }

    private static String nn(String s) {
        return s == null ? "" : s;
    }
}
