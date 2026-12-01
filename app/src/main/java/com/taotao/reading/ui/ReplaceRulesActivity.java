package com.taotao.reading.ui;

import android.app.Activity;
import android.app.Dialog;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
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

import com.taotao.reading.R;
import com.taotao.reading.data.ReplaceDao;
import com.taotao.reading.data.ReplaceRule;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Dimen;

import java.util.List;
import java.util.regex.Pattern;

/** 全局净化规则管理：列表 / 启停 / 添加 / 编辑 / 删除。规则按列表顺序在正文显示前执行。 */
public class ReplaceRulesActivity extends Activity {

    private ReplaceDao dao;
    private LinearLayout listBox;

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

        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lblp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lblp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        // 列表抵到页面边距外侧，与设置行（自带页面内边距）对齐
        lblp.leftMargin = -padH;
        lblp.rightMargin = -padH;
        content.addView(listBox, lblp);

        TextView addBtn = Widgets.primaryButton(this, "添加规则");
        addBtn.setOnClickListener(v -> showEdit(null));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Dimen.dp(this, Design.SPACE_SECTION);
        content.addView(addBtn, alp);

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

    // ------------------------------------------------------------------ 列表

    private void reload() {
        App.io().execute(() -> {
            final List<ReplaceRule> rules = dao.listAll();
            App.onMain(() -> {
                if (!isFinishing()) render(rules);
            });
        });
    }

    private void render(List<ReplaceRule> rules) {
        listBox.removeAllViews();
        if (rules == null || rules.isEmpty()) {
            listBox.addView(Widgets.emptyState(this, Icons.LIST,
                    "还没有净化规则", "添加规则后，正文中的广告与杂质会被自动替换"));
            return;
        }
        for (int i = 0; i < rules.size(); i++) {
            final ReplaceRule r = rules.get(i);
            String summary = summaryOf(r);
            LinearLayout row = Widgets.settingRow(this,
                    r.name == null || r.name.isEmpty() ? "未命名规则" : r.name, summary);

            TextView toggle = Widgets.text(this, r.enabled ? "已启用" : "已停用",
                    Design.TEXT_SUB, r.enabled ? Design.accent : Design.textTertiary, true);
            toggle.setGravity(Gravity.CENTER);
            toggle.setBackground(Widgets.pressBg(this,
                    r.enabled ? Design.accentSoft : Design.surfaceAlt, Design.RADIUS_BUTTON));
            toggle.setPadding(Dimen.dp(this, 12), Dimen.dp(this, 7), Dimen.dp(this, 12), Dimen.dp(this, 7));
            toggle.setClickable(true);
            toggle.setOnClickListener(v -> toggleEnabled(r));
            row.addView(toggle);

            row.setOnClickListener(v -> showEdit(r));
            listBox.addView(row);
            if (i < rules.size() - 1) {
                listBox.addView(Widgets.divider(this));
            }
        }
    }

    private static String summaryOf(ReplaceRule r) {
        String p = r.pattern == null ? "" : r.pattern;
        String rep = r.replacement == null ? "" : r.replacement;
        String s = p + "  →  " + (rep.isEmpty() ? "（删除）" : rep);
        return s.length() > 60 ? s.substring(0, 60) + "…" : s;
    }

    private void toggleEnabled(final ReplaceRule r) {
        r.enabled = !r.enabled;
        App.io().execute(() -> {
            dao.update(r);
            App.onMain(() -> {
                if (!isFinishing()) reload();
            });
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
        box.addView(withTopMargin(patternEt, 10));
        box.addView(withTopMargin(replacementEt, 10));

        final Dialog[] holder = new Dialog[1];
        if (!isNew) {
            TextView del = Widgets.text(this, "删除这条规则", Design.TEXT_BODY, Design.danger, true);
            del.setGravity(Gravity.CENTER);
            del.setMinimumHeight(Dimen.dp(this, 40));
            del.setBackground(Widgets.pressBg(this, android.graphics.Color.TRANSPARENT,
                    Design.RADIUS_BUTTON));
            del.setClickable(true);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = Dimen.dp(this, 12);
            box.addView(del, dlp);
            del.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                confirmDelete(rule);
            });
        }

        Dialog d = new GlassDialog.Builder(this)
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
            if (isNew) {
                dao.insert(r);
            } else {
                dao.update(r);
            }
            App.onMain(() -> {
                if (isFinishing()) return;
                Widgets.toast(this, "已保存");
                reload();
            });
        });
    }

    private void confirmDelete(final ReplaceRule rule) {
        String label = rule.name == null || rule.name.isEmpty() ? "这条规则" : "「" + rule.name + "」";
        GlassDialog.confirmDanger(this, "删除规则",
                "确定删除" + label + "吗？删除后正文将不再应用它。",
                "删除", () -> App.io().execute(() -> {
                    dao.delete(rule.id);
                    App.onMain(() -> {
                        if (isFinishing()) return;
                        Widgets.toast(this, "已删除");
                        reload();
                    });
                }));
    }

    // ------------------------------------------------------------------ 小工具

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
        int padH = Dimen.dp(this, 12);
        int padV = Dimen.dp(this, 10);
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
