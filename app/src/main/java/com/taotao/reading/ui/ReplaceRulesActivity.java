package com.taotao.reading.ui;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.taotao.reading.R;
import com.taotao.reading.data.ReplaceDao;
import com.taotao.reading.data.ReplaceRule;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Dimen;
import com.taotao.reading.util.PatternPreview;
import com.taotao.reading.util.ReplaceRuleImport;
import com.taotao.reading.util.TextTruncate;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** 全局净化规则管理：列表 / 启停 / 添加 / 编辑 / 删除。规则按列表顺序在正文显示前执行。 */
public class ReplaceRulesActivity extends Activity {

    // 本 Activity 自己的请求码（独立 Activity，不与 MainActivity 的常量共用）
    private static final int REQ_IMPORT_RULES = 0x51;
    private static final int REQ_EXPORT_RULES = 0x52;

    private ReplaceDao dao;
    // 1.0 审查修复：原实现把全部规则行一次性建进 ScrollView，导入千条规则后
    // 每次渲染/切换开关都全量重建上千个 View（卡顿+内存）。改 ListView 回收：
    // 数据存 rules 列表，行视图按需复用，开关切换只刷新可见行
    private final List<ReplaceRule> rules = new ArrayList<>();
    private ListView ruleList;
    private View emptyView;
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

        // 内容列直接占满根布局：规则列表（ListView）用 weight 吃掉剩余高度滚动，
        // 不再整页 ScrollView（列表千行时 ScrollView 无法回收行视图）
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int padH = Dimen.dp(this, Design.SPACE_PAGE);
        content.setPadding(padH, Dimen.dp(this, Design.SPACE_ITEM), padH, Dimen.dp(this, 32));
        root.addView(content, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // 顶部栏：返回 + 标题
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

        TextView desc = Widgets.text(this, "应用于正文显示前，按列表顺序执行。点击规则可编辑，开关即时生效。",
                Design.TEXT_SUB, Design.textSecondary, false);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Dimen.dp(this, 2);
        content.addView(desc, dlp);

        emptyView = Widgets.emptyState(this, Icons.LIST,
                "还没有净化规则", "添加规则后，正文中的广告与杂质会被自动替换");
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
        // 列表抵到页面边距外侧，与设置行（自带页面内边距）对齐
        lblp.leftMargin = -padH;
        lblp.rightMargin = -padH;
        content.addView(ruleList, lblp);

        TextView addBtn = Widgets.primaryButton(this, "添加规则");
        addBtn.setOnClickListener(v -> showEdit(null));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Dimen.dp(this, Design.SPACE_SECTION);
        content.addView(addBtn, alp);

        // 导入/导出行：从文件导入 / 粘贴导入 / 导出（Legado 格式互通）
        // 1.0.1 对齐修复：原三按钮 WRAP_CONTENT 高度 + 默认横向内边距，
        // 「从文件导入」在等宽三等分下放不下而折行、按钮被撑高，整排不齐。
        // 改为三按钮统一固定高度、单行、收紧横向内边距，与上方主按钮同高同距。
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

    // ------------------------------------------------------------------ 列表

    private void reload() {
        final int seq = ++reloadSeq;
        App.io().execute(() -> {
            final List<ReplaceRule> loaded = dao.listAll();
            App.onMain(() -> {
                // v2.3.19 审查 M13：旧 reload 后到不覆盖新列表
                if (isFinishing() || isDestroyed() || seq != reloadSeq) return;
                rules.clear();
                if (loaded != null) rules.addAll(loaded);
                boolean empty = rules.isEmpty();
                emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
                ruleList.setVisibility(empty ? View.GONE : View.VISIBLE);
                adapter.notifyDataSetChanged();
            });
        });
    }

    /** 规则行回收适配器：行骨架与 Widgets.settingRow 一致，标题/摘要/开关按下标重绑。 */
    private class RuleAdapter extends BaseAdapter {
        @Override public int getCount() { return rules.size(); }
        @Override public Object getItem(int position) { return rules.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            RowHolder h;
            if (convertView == null) {
                // 用带占位摘要的 settingRow 建骨架，保证标题/摘要两行结构齐全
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
            final ReplaceRule r = rules.get(position);
            h.title.setText(r.name == null || r.name.isEmpty() ? "未命名规则" : r.name);
            h.summary.setText(summaryOf(r));
            // v2.0.1：开关换 modernSwitch（与书源页/我的页统一，此前是全 App
            // 唯一自制文字胶囊）；重绑先置空监听再 setChecked，防回收复用误触发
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

    private static String summaryOf(ReplaceRule r) {
        // 仅显示层转可读预览（\\uXXXX 解码、不可见字符占位），存储值不变；preview(null) 返回 ""
        String p = PatternPreview.preview(r.pattern);
        String rep = PatternPreview.preview(r.replacement);
        String s = p + "  →  " + (rep.isEmpty() ? "（删除）" : rep);
        // 截断必须代理安全：按 60 码元硬截断曾切断表情代理对产生孤代理
        // （坏字形 + 无障碍读取抛 Bad surrogate pair），统一走 TextTruncate
        return TextTruncate.ellipsize(s, 60);
    }

    private void toggleEnabled(final ReplaceRule r, final boolean checked) {
        // 先本地翻转，落库失败再回滚提示（与书源开关同模板）。
        // v2.0.1：dao.update 已改回返回成败——原 void 版内部吞异常，
        // 这里的 try/catch 永远等不到异常，回滚分支是死代码、失败假报成功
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

    // ------------------------------------------------------------------ 编辑

    /** rule 为 null 表示新建。 */
    private void showEdit(final ReplaceRule rule) {
        final boolean isNew = rule == null;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        final EditText nameEt = field("名称（可空）", isNew ? "" : nn(rule.name));
        final EditText patternEt = field("正则表达式", isNew ? "" : nn(rule.pattern));
        final EditText replacementEt = field("替换为（可空，支持 $1 分组引用）",
                isNew ? "" : nn(rule.replacement));
        box.addView(nameEt);
        box.addView(withTopMargin(patternEt, Design.HEADER_TOP));
        box.addView(withTopMargin(replacementEt, Design.HEADER_TOP));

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
                        replacementEt.getText().toString()))
                .build();
        holder[0] = d;
        d.show();
    }

    private void saveRule(ReplaceRule existing, boolean isNew,
                          String name, String pattern, String replacement) {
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
        if (isNew) {
            r.enabled = true;
        }
        App.io().execute(() -> {
            // v2.0.1：检查落库成败再提示——原先 insert 返回 -1 被丢弃、
            // update 无返回值，失败也无条件报「已保存」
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
                    // v2.0.1：检查删除成败再提示（dao.delete 已改回返回成败）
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

    // ------------------------------------------------------------------ 导入 / 导出

    private void startFileImport() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"application/json", "text/plain", "text/*"});
        try {
            startActivityForResult(intent, REQ_IMPORT_RULES);
        } catch (ActivityNotFoundException e) {
            // 无 DocumentsUI 的设备上没有文件选择器可调起，提示即可，绝不闪退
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

    /** 读文本文件（限 20MB，读法与 SourcesPage.handleImportResult 一致）。在后台线程调用。 */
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

    /** 解析并整批入库（在后台线程调用；v1.5.1 改单事务批量插入），完成后 toast 汇总并刷新列表。 */
    private void importText(String text) {
        ReplaceRuleImport.Result res = ReplaceRuleImport.parse(text);
        // v2.0.1：入库前判重（与存量/本批三元组全同的剔除），重复导入同一
        // 规则包不再整批重复入库
        ReplaceRuleImport.dedupe(res, dao.listAll());
        int ok = dao.insertAll(res.rules);
        final int okCount = ok;
        final int skipped = res.skippedInvalid + res.skippedScoped + res.skippedDuplicate;
        final int invalid = res.skippedInvalid;
        final int scoped = res.skippedScoped;
        final int dup = res.skippedDuplicate;
        App.onMain(() -> {
            if (isFinishing()) return;
            if (okCount == 0 && skipped == 0) {
                Widgets.toastLong(this, "没有解析到有效净化规则，检查 JSON 格式");
            } else if (skipped == 0) {
                Widgets.toast(this, "导入成功 " + okCount + " 条");
            } else {
                Widgets.toastLong(this, "导入成功 " + okCount + " 条，跳过 " + skipped
                        + " 条（非法 " + invalid + " 条，带作用范围 " + scoped
                        + " 条，重复 " + dup + " 条）");
            }
            reload();
        });
    }

    // ------------------------------------------------------------------ 小工具

    /** 导入/导出行专用次按钮：单行不折行、横向内边距收紧，高度由布局固定为与主按钮一致。 */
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
