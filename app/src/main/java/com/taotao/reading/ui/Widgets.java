package com.taotao.reading.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.taotao.reading.util.Dimen;

/** 通用小组件工厂：保证各页标题、按钮、空状态等样式统一。 */
public final class Widgets {
    private Widgets() {}

    public static TextView text(Context ctx, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    public static TextView pageTitle(Context ctx, String s) {
        TextView t = text(ctx, s, Design.TEXT_TITLE, Design.textPrimary, true);
        t.setPadding(0, Dimen.dp(ctx, 6), 0, Dimen.dp(ctx, 2));
        return t;
    }

    public static TextView sectionTitle(Context ctx, String s) {
        return text(ctx, s, Design.TEXT_HEADING, Design.textPrimary, true);
    }

    /** 圆角填充背景。 */
    public static GradientDrawable roundedBg(int color, float radiusDp, Context ctx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(Dimen.dp(ctx, radiusDp));
        return d;
    }

    /** 带按压波纹的圆角背景（卡片/按钮）。 */
    public static RippleDrawable pressBg(Context ctx, int color, float radiusDp) {
        GradientDrawable bg = roundedBg(color, radiusDp, ctx);
        int ripple = Design.dark ? 0x33FFFFFF : 0x1A000000;
        return new RippleDrawable(ColorStateList.valueOf(ripple), bg, bg);
    }

    /** 主按钮（品牌色填充、白字、圆角）。 */
    public static TextView primaryButton(Context ctx, String label) {
        TextView b = text(ctx, label, Design.TEXT_BODY, 0xFFFFFFFF, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(pressBg(ctx, Design.accent, Design.RADIUS_BUTTON));
        b.setPadding(Dimen.dp(ctx, 18), Dimen.dp(ctx, 11), Dimen.dp(ctx, 18), Dimen.dp(ctx, 11));
        b.setClickable(true);
        return b;
    }

    /** 次按钮（浅底、主文字）。 */
    public static TextView ghostButton(Context ctx, String label) {
        TextView b = text(ctx, label, Design.TEXT_BODY, Design.textPrimary, false);
        b.setGravity(Gravity.CENTER);
        b.setBackground(pressBg(ctx, Design.surfaceAlt, Design.RADIUS_BUTTON));
        b.setPadding(Dimen.dp(ctx, 18), Dimen.dp(ctx, 11), Dimen.dp(ctx, 18), Dimen.dp(ctx, 11));
        b.setClickable(true);
        return b;
    }

    /** 设置行：左标题（+副标题），右值/箭头，整行可点带波纹。 */
    public static LinearLayout settingRow(Context ctx, String title, String subtitle) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(pressBg(ctx, Design.surface, 0));
        int padH = Dimen.dp(ctx, Design.SPACE_PAGE);
        int padV = Dimen.dp(ctx, 13);
        row.setPadding(padH, padV, padH, padV);
        row.setClickable(true);

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(ctx, title, Design.TEXT_BODY, Design.textPrimary, false));
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = text(ctx, subtitle, Design.TEXT_SUB, Design.textSecondary, false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Dimen.dp(ctx, 2);
            texts.addView(sub, lp);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    /** 在设置行右侧追加一个值文本（tag="value" 便于后续更新）。 */
    public static TextView rowValue(Context ctx, LinearLayout row, String value) {
        TextView v = text(ctx, value, Design.TEXT_SUB, Design.textSecondary, false);
        v.setTag("value");
        row.addView(v);
        TextView arrow = text(ctx, "›", 18, Design.textTertiary, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Dimen.dp(ctx, 4);
        row.addView(arrow, lp);
        return v;
    }

    /** 空状态：图标 + 主文案 + 副文案，居中。 */
    public static LinearLayout emptyState(Context ctx, int iconType, String main, String sub) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Dimen.dp(ctx, 32);
        box.setPadding(pad, Dimen.dp(ctx, 64), pad, pad);

        android.widget.ImageView iv = new android.widget.ImageView(ctx);
        iv.setImageDrawable(Icons.of(ctx, iconType, Design.textTertiary, 56));
        box.addView(iv, new LinearLayout.LayoutParams(Dimen.dp(ctx, 56), Dimen.dp(ctx, 56)));

        TextView m = text(ctx, main, Design.TEXT_HEADING, Design.textSecondary, true);
        m.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Dimen.dp(ctx, 14);
        box.addView(m, mlp);
        if (sub != null) {
            TextView s = text(ctx, sub, Design.TEXT_SUB, Design.textTertiary, false);
            s.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            slp.topMargin = Dimen.dp(ctx, 6);
            box.addView(s, slp);
        }
        return box;
    }

    public static void toast(Context ctx, String msg) {
        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show();
    }

    public static void toastLong(Context ctx, String msg) {
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show();
    }

    public static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    public static View divider(Context ctx) {
        View v = new View(ctx);
        v.setBackgroundColor(Design.divider);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Dimen.dp(ctx, 0.6f))));
        return v;
    }
}
