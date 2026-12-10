package com.taotao.reading.ui;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.taotao.reading.util.Dimen;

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

    public static TextView comicBadge(Context ctx) {
        TextView t = text(ctx, "漫画", Design.TEXT_CAPTION, 0xFFFFFFFF, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(roundedBg(Design.accent, Design.RADIUS_PILL, ctx));
        int ph = Dimen.dp(ctx, 7);
        int pv = Dimen.dp(ctx, 2);
        t.setPadding(ph, pv, ph, pv);
        t.setSingleLine(true);
        return t;
    }

    public static TextView pageTitle(Context ctx, String s) {
        TextView t = text(ctx, s, Design.TEXT_TITLE, Design.textPrimary, true);
        t.setPadding(0, Dimen.dp(ctx, Design.SPACE_XS), 0, Dimen.dp(ctx, Design.SPACE_XS));
        return t;
    }

    public static TextView sectionTitle(Context ctx, String s) {
        return text(ctx, s, Design.TEXT_HEADING, Design.textPrimary, true);
    }

    public static GradientDrawable roundedBg(int color, float radiusDp, Context ctx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(Dimen.dp(ctx, radiusDp));
        if (Design.cardStroke != 0 && radiusDp >= 8f) {
            d.setStroke(Math.max(1, Dimen.dp(ctx, 1f)), Design.cardStroke);
        }
        return d;
    }

    public static RippleDrawable pressBg(Context ctx, int color, float radiusDp) {
        GradientDrawable bg = roundedBg(color, radiusDp, ctx);
        int ripple = Design.dark ? 0x33FFFFFF : 0x1A000000;
        return new RippleDrawable(ColorStateList.valueOf(ripple), bg, bg);
    }

    public static android.graphics.drawable.LayerDrawable cardBg(Context ctx, int color) {
        GradientDrawable shadow = new GradientDrawable();
        shadow.setColor(Design.cardShadowColor());
        shadow.setCornerRadius(Dimen.dp(ctx, Design.RADIUS_CARD));
        RippleDrawable top = pressBg(ctx, color, Design.RADIUS_CARD);
        android.graphics.drawable.LayerDrawable ld =
                new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[]{shadow, top});
        ld.setLayerInset(1, 0, 0, 0, Dimen.dp(ctx, 2));
        return ld;
    }

    public static LinearLayout groupCard(Context ctx) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardBg(ctx, Design.surface));
        try {
            card.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
            card.setClipToOutline(true);
        } catch (Throwable ignored) {

        }
        return card;
    }

    public static View insetDivider(Context ctx) {
        View v = new View(ctx);
        v.setBackgroundColor(Design.divider);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Dimen.dp(ctx, 0.6f)));
        lp.leftMargin = Dimen.dp(ctx, Design.SPACE_PAGE);
        v.setLayoutParams(lp);
        return v;
    }

    public static android.widget.Switch modernSwitch(Context ctx) {
        android.widget.Switch sw = new android.widget.Switch(ctx);
        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked},
                new int[]{-android.R.attr.state_checked}};
        sw.setTrackTintList(new ColorStateList(states,
                new int[]{Design.accent, Design.surfaceAlt}));
        sw.setThumbTintList(new ColorStateList(states,
                new int[]{0xFFFFFFFF, Design.textSecondary}));
        return sw;
    }

    public static TextView primaryButton(Context ctx, String label) {
        TextView b = text(ctx, label, Design.TEXT_BODY, 0xFFFFFFFF, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(pressBg(ctx, Design.accent, Design.RADIUS_PILL));
        b.setPadding(Dimen.dp(ctx, Design.BTN_PAD_H), Dimen.dp(ctx, Design.BTN_PAD_V),
                Dimen.dp(ctx, Design.BTN_PAD_H), Dimen.dp(ctx, Design.BTN_PAD_V));
        b.setClickable(true);
        return b;
    }

    public static TextView ghostButton(Context ctx, String label) {
        TextView b = text(ctx, label, Design.TEXT_BODY, Design.textPrimary, false);
        b.setGravity(Gravity.CENTER);
        b.setBackground(pressBg(ctx, Design.surfaceAlt, Design.RADIUS_PILL));
        b.setPadding(Dimen.dp(ctx, Design.BTN_PAD_H), Dimen.dp(ctx, Design.BTN_PAD_V),
                Dimen.dp(ctx, Design.BTN_PAD_H), Dimen.dp(ctx, Design.BTN_PAD_V));
        b.setClickable(true);
        return b;
    }

    public static LinearLayout settingRow(Context ctx, String title, String subtitle) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(pressBg(ctx, Design.surface, 0));
        int padH = Dimen.dp(ctx, Design.SPACE_PAGE);
        int padV = Dimen.dp(ctx, Design.ROW_PAD_V);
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
        if (sub != null && !sub.isEmpty()) {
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
        inAppToast(ctx, msg, 1800, Toast.LENGTH_SHORT);
    }

    public static void toastLong(Context ctx, String msg) {
        inAppToast(ctx, msg, 3000, Toast.LENGTH_LONG);
    }

    private static final String IN_APP_TOAST_TAG = "widgets_in_app_toast";

    private static void inAppToast(final Context ctx, final String msg,
                                   final long stayMs, final int fallbackLength) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            new Handler(Looper.getMainLooper()).post(() -> inAppToast(ctx, msg, stayMs, fallbackLength));
            return;
        }
        try {
            Activity activity = findActivity(ctx);
            if (activity == null || activity.isFinishing()) {
                throw new IllegalStateException("no foreground activity");
            }
            View decor = activity.getWindow().getDecorView();
            if (!(decor instanceof FrameLayout)) {
                throw new IllegalStateException("decor view is not a FrameLayout");
            }
            final FrameLayout frame = (FrameLayout) decor;

            View old = frame.findViewWithTag(IN_APP_TOAST_TAG);
            if (old != null) {
                old.animate().cancel();
                frame.removeView(old);
            }

            final TextView tip = text(ctx, msg, Design.TEXT_SUB,
                    Design.dark ? 0xFF16202E : 0xFFEDF2F7, false);
            tip.setTag(IN_APP_TOAST_TAG);
            tip.setGravity(Gravity.CENTER);
            tip.setBackground(roundedBg(Design.dark ? 0xF2EDF2F7 : 0xF216202E, Design.RADIUS_PILL, ctx));
            tip.setPadding(Dimen.dp(ctx, 16), Dimen.dp(ctx, 9), Dimen.dp(ctx, 16), Dimen.dp(ctx, 9));
            tip.setMaxWidth(Math.round(ctx.getResources().getDisplayMetrics().widthPixels * 0.86f));

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            lp.bottomMargin = Dimen.dp(ctx, 96);
            frame.addView(tip, lp);

            tip.setAlpha(0f);
            tip.setTranslationY(Dimen.dp(ctx, 12));
            tip.animate().alpha(1f).translationY(0f)
                    .setDuration(200).setInterpolator(new DecelerateInterpolator()).start();
            tip.postDelayed(() -> {

                if (!tip.isAttachedToWindow()) return;
                try {
                    tip.animate().alpha(0f).setDuration(200)
                            .withEndAction(() -> frame.removeView(tip)).start();
                } catch (Throwable ignored) {
                    frame.removeView(tip);
                }
            }, stayMs);
        } catch (Throwable e) {
            try {
                Toast.makeText(ctx, msg, fallbackLength).show();
            } catch (Throwable ignored) {
            }
        }
    }

    private static Activity findActivity(Context ctx) {
        Context c = ctx;
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) return (Activity) c;
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    public static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

}
