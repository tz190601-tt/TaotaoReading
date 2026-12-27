package com.taotao.wanxiang.ui;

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

import com.taotao.wanxiang.util.Dimen;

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

    public static TextView mediaBadge(Context ctx, boolean comic) {
        TextView t = text(ctx, comic ? "漫画" : "书本", Design.TEXT_CAPTION, 0xFFFFFFFF, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(roundedBg(Design.accent, Design.RADIUS_PILL, ctx));
        int ph = Dimen.dp(ctx, 7);
        int pv = Dimen.dp(ctx, 2);
        t.setPadding(ph, pv, ph, pv);
        t.setSingleLine(true);
        return t;
    }

    public static TextView comicBadge(Context ctx) {
        return mediaBadge(ctx, true);
    }

    public static TextView pageTitle(Context ctx, String s) {
        TextView t = text(ctx, s, Design.TEXT_TITLE, Design.textPrimary, true);
        t.setLetterSpacing(0.02f);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setPadding(0, Dimen.dp(ctx, Design.SPACE_XS), 0, Dimen.dp(ctx, Design.SPACE_XS));
        return t;
    }

    public static android.widget.ImageView headerAction(Context ctx, int iconType,
                                                       String description) {
        android.widget.ImageView iv = new android.widget.ImageView(ctx);
        iv.setImageDrawable(Icons.of(ctx, iconType, Design.textPrimary,
                Design.HEADER_ACTION_ICON));
        iv.setContentDescription(description);
        iv.setBackground(glassPillBg(ctx));
        iv.setClickable(true);
        iv.setFocusable(true);
        int size = Dimen.dp(ctx, Design.HEADER_ACTION);
        int pad = Dimen.dp(ctx, (Design.HEADER_ACTION - Design.HEADER_ACTION_ICON) / 2);
        iv.setPadding(pad, pad, pad, pad);
        iv.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return iv;
    }

    public static TextView sectionTitle(Context ctx, String s) {
        TextView t = text(ctx, s, Design.TEXT_HEADING, Design.textPrimary, true);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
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
        GradientDrawable face = roundedBg(color, Design.RADIUS_CARD, ctx);
        if (android.graphics.Color.alpha(color) < 255) {
            face.setOrientation(GradientDrawable.Orientation.TL_BR);
            face.setColors(new int[]{color, (color & 0x00FFFFFF)
                    | ((android.graphics.Color.alpha(color) * 3 / 4) << 24), color});
            face.setStroke(Math.max(1, Dimen.dp(ctx, 0.5f)),
                    Design.dark ? 0x36FFFFFF : 0xBBFFFFFF);
        }
        RippleDrawable top = new RippleDrawable(ColorStateList.valueOf(
                Design.dark ? 0x33FFFFFF : 0x1A000000), face, null);
        android.graphics.drawable.LayerDrawable ld =
                new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[]{shadow, top});
        ld.setLayerInset(1, 0, 0, 0, Dimen.dp(ctx, 1));
        return ld;
    }

    public static GradientDrawable chipBg(Context ctx, boolean emphasized) {
        GradientDrawable d = new GradientDrawable();
        int hue = Design.accent & 0x00FFFFFF;
        d.setOrientation(GradientDrawable.Orientation.TL_BR);
        d.setColors(emphasized
                ? new int[]{hue | (Design.dark ? 0x47000000 : 0x30000000), Design.accentSoft,
                        hue | (Design.dark ? 0x32000000 : 0x21000000)}
                : Design.dark ? new int[]{0x21FFFFFF, 0x0FFFFFFF, 0x19FFFFFF}
                : new int[]{0x88FFFFFF, 0x0B617392, 0x4DFFFFFF});
        d.setCornerRadius(Dimen.dp(ctx, Design.RADIUS_PILL));
        int stroke = emphasized
                ? android.graphics.Color.argb(0x59, android.graphics.Color.red(Design.accent),
                        android.graphics.Color.green(Design.accent),
                        android.graphics.Color.blue(Design.accent))
                : Design.cardStroke;
        if (stroke != 0) {
            d.setStroke(Math.max(1, Dimen.dp(ctx, 1f)), stroke);
        }
        return d;
    }

    public static android.widget.EditText searchInput(Context ctx, String hint) {
        android.widget.EditText input = new android.widget.EditText(ctx);
        input.setHint(hint);
        input.setSingleLine(true);
        input.setTextSize(Design.TEXT_BODY);
        input.setTextColor(Design.textPrimary);
        input.setHintTextColor(Design.textTertiary);
        input.setBackground(chipBg(ctx, false));
        input.setMinHeight(Dimen.dp(ctx, 46));
        input.setPadding(Dimen.dp(ctx, 14), Dimen.dp(ctx, 10),
                Dimen.dp(ctx, 14), Dimen.dp(ctx, 10));
        android.graphics.drawable.Drawable icon =
                Icons.of(ctx, Icons.SEARCH, Design.textTertiary, 20);
        int iconSize = Dimen.dp(ctx, 20);
        icon.setBounds(0, 0, iconSize, iconSize);
        input.setCompoundDrawables(icon, null, null, null);
        input.setCompoundDrawablePadding(Dimen.dp(ctx, 8));
        return input;
    }

    public static android.widget.FrameLayout iconTile(Context ctx, int iconType,
                                                      int iconColor, int tileColor,
                                                      int sizeDp, int iconDp) {
        android.widget.FrameLayout tile = new android.widget.FrameLayout(ctx);
        tile.setBackground(roundedBg(tileColor, Math.max(10, sizeDp / 3), ctx));
        android.widget.ImageView icon = new android.widget.ImageView(ctx);
        icon.setImageDrawable(Icons.of(ctx, iconType, iconColor, iconDp));
        int iconSize = Dimen.dp(ctx, iconDp);
        android.widget.FrameLayout.LayoutParams lp =
                new android.widget.FrameLayout.LayoutParams(iconSize, iconSize);
        lp.gravity = Gravity.CENTER;
        tile.addView(icon, lp);
        int size = Dimen.dp(ctx, sizeDp);
        tile.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return tile;
    }

    public static int translucentSurface() {
        return android.graphics.Color.argb(Design.dark ? 0xBC : 0x98,
                android.graphics.Color.red(Design.surface),
                android.graphics.Color.green(Design.surface),
                android.graphics.Color.blue(Design.surface));
    }

    public static TextView chip(Context ctx, String s, boolean emphasized) {
        TextView t = text(ctx, s, Design.TEXT_SUB,
                emphasized ? Design.accent : Design.textSecondary, emphasized);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setMaxWidth(Dimen.dp(ctx, 160));
        t.setBackground(chipBg(ctx, emphasized));
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(Dimen.dp(ctx, Design.CHIP_MIN_HEIGHT));
        t.setFocusable(true);
        t.setPadding(Dimen.dp(ctx, 12), Dimen.dp(ctx, 7),
                Dimen.dp(ctx, 12), Dimen.dp(ctx, 7));
        return t;
    }

    public static void styleFilterChip(TextView t, boolean selected) {
        Context ctx = t.getContext();
        t.setBackground(chipBg(ctx, selected));
        t.setTextColor(selected ? Design.accent : Design.textSecondary);
        t.setTypeface(selected ? android.graphics.Typeface.DEFAULT_BOLD
                : android.graphics.Typeface.DEFAULT);
    }

    public static RippleDrawable glassPillBg(Context ctx) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Design.dark ? 0x1AFFFFFF : 0x0F000000);
        bg.setCornerRadius(Dimen.dp(ctx, Design.RADIUS_PILL));
        if (Design.cardStroke != 0) {
            bg.setStroke(Math.max(1, Dimen.dp(ctx, 1f)), Design.cardStroke);
        }
        int ripple = Design.dark ? 0x33FFFFFF : 0x1A000000;
        return new RippleDrawable(ColorStateList.valueOf(ripple), bg, bg);
    }

    public static TextView circleArrow(Context ctx) {
        TextView t = text(ctx, "→", 16, Design.textPrimary, false);
        t.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Design.dark ? 0x1AFFFFFF : 0x0F000000);
        if (Design.cardStroke != 0) {
            bg.setStroke(Math.max(1, Dimen.dp(ctx, 1f)), Design.cardStroke);
        }
        t.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Design.dark ? 0x33FFFFFF : 0x1A000000), bg, bg));
        t.setClickable(true);
        return t;
    }

    public static android.graphics.drawable.Drawable fogBackground(Context ctx, String seed) {
        return new FogDrawable(seed);
    }

    private static final class FogDrawable extends android.graphics.drawable.Drawable {
        private final int c1;
        private final int c2;
        private final int c3;
        private final android.graphics.Paint paint =
                new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private int lastW = -1;
        private int lastH = -1;
        private android.graphics.Shader s1;
        private android.graphics.Shader s2;
        private android.graphics.Shader s3;

        FogDrawable(String seed) {
            int[] g = Design.coverGradient(seed);
            c1 = g[0];
            c2 = g[1];
            int h = seed == null ? 0 : seed.hashCode();
            float hue = (((h % 360) + 360) % 360 + 150) % 360;
            c3 = android.graphics.Color.HSVToColor(
                    new float[]{hue, 0.35f, Design.dark ? 0.4f : 0.8f});
        }

        private int withAlpha(int color, int alpha) {
            return android.graphics.Color.argb(alpha,
                    android.graphics.Color.red(color),
                    android.graphics.Color.green(color),
                    android.graphics.Color.blue(color));
        }

        private void ensureShaders(int w, int h) {
            if (w == lastW && h == lastH) return;
            lastW = w;
            lastH = h;
            int a1 = Design.dark ? 0x22 : 0x30;
            int a2 = Design.dark ? 0x1C : 0x26;
            int a3 = Design.dark ? 0x1A : 0x24;
            s1 = new android.graphics.RadialGradient(w * 0.85f, h * 0.06f, w * 0.8f,
                    withAlpha(c1, a1), withAlpha(c1, 0), android.graphics.Shader.TileMode.CLAMP);
            s2 = new android.graphics.RadialGradient(w * 0.08f, h * 0.42f, w * 0.85f,
                    withAlpha(c2, a2), withAlpha(c2, 0), android.graphics.Shader.TileMode.CLAMP);
            s3 = new android.graphics.RadialGradient(w * 0.72f, h * 1.02f, w * 0.95f,
                    withAlpha(c3, a3), withAlpha(c3, 0), android.graphics.Shader.TileMode.CLAMP);
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            ensureShaders(b.width(), b.height());
            paint.setShader(null);
            paint.setColor(Design.bg);
            canvas.drawRect(b, paint);
            int save = canvas.save();
            canvas.translate(b.left, b.top);
            paint.setShader(s1);
            canvas.drawRect(0, 0, b.width(), b.height(), paint);
            paint.setShader(s2);
            canvas.drawRect(0, 0, b.width(), b.height(), paint);
            paint.setShader(s3);
            canvas.drawRect(0, 0, b.width(), b.height(), paint);
            canvas.restoreToCount(save);
        }

        @Override public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override public void setColorFilter(android.graphics.ColorFilter cf) {
            paint.setColorFilter(cf);
            invalidateSelf();
        }

        @Deprecated
        @Override public int getOpacity() {
            return android.graphics.PixelFormat.OPAQUE;
        }
    }

    public static LinearLayout groupCard(Context ctx) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardBg(ctx, translucentSurface()));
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

    public static View insetDivider(Context ctx, int leftDp) {
        View v = insetDivider(ctx);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) v.getLayoutParams();
        lp.leftMargin = Dimen.dp(ctx, leftDp);
        lp.rightMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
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

    public static int onAccentColor() {
        int c = Design.accent;
        double r = android.graphics.Color.red(c) / 255.0;
        double g = android.graphics.Color.green(c) / 255.0;
        double b = android.graphics.Color.blue(c) / 255.0;
        r = r <= 0.03928 ? r / 12.92 : Math.pow((r + 0.055) / 1.055, 2.4);
        g = g <= 0.03928 ? g / 12.92 : Math.pow((g + 0.055) / 1.055, 2.4);
        b = b <= 0.03928 ? b / 12.92 : Math.pow((b + 0.055) / 1.055, 2.4);
        double luminance = 0.2126 * r + 0.7152 * g + 0.0722 * b;
        return luminance > 0.2 ? 0xFF101820 : 0xFFFFFFFF;
    }

    public static TextView primaryButton(Context ctx, String label) {
        TextView b = text(ctx, label, Design.TEXT_BODY, onAccentColor(), true);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setMinHeight(Dimen.dp(ctx, 48));
        b.setBackground(pressBg(ctx, Design.accent, Design.RADIUS_PILL));
        b.setPadding(Dimen.dp(ctx, Design.BTN_PAD_H), Dimen.dp(ctx, Design.BTN_PAD_V),
                Dimen.dp(ctx, Design.BTN_PAD_H), Dimen.dp(ctx, Design.BTN_PAD_V));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    public static TextView ghostButton(Context ctx, String label) {
        TextView b = text(ctx, label, Design.TEXT_BODY, Design.textPrimary, false);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setMinHeight(Dimen.dp(ctx, 48));
        b.setBackground(glassPillBg(ctx));
        b.setPadding(Dimen.dp(ctx, Design.BTN_PAD_H), Dimen.dp(ctx, Design.BTN_PAD_V),
                Dimen.dp(ctx, Design.BTN_PAD_H), Dimen.dp(ctx, Design.BTN_PAD_V));
        b.setClickable(true);
        b.setFocusable(true);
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
        TextView titleView = text(ctx, title, Design.TEXT_BODY, Design.textPrimary, false);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(titleView);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = text(ctx, subtitle, Design.TEXT_SUB, Design.textSecondary, false);
            sub.setSingleLine(true);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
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
        v.setSingleLine(true);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        v.setMaxWidth(Dimen.dp(ctx, 140));
        v.setGravity(Gravity.END);
        row.addView(v);
        TextView arrow = text(ctx, "›", 18, Design.textTertiary, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Dimen.dp(ctx, 4);
        row.addView(arrow, lp);
        return v;
    }

    public static LinearLayout emptyState(Context ctx, int iconType, String main, String sub) {
        return emptyState(ctx, iconType, main, sub, null, null);
    }

    public static LinearLayout emptyState(Context ctx, int iconType, String main, String sub,
                                          String actionLabel, View.OnClickListener action) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        int pad = Dimen.dp(ctx, 32);
        box.setPadding(pad, Dimen.dp(ctx, 40), pad, Dimen.dp(ctx, 24));

        android.widget.FrameLayout badge = new android.widget.FrameLayout(ctx);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(Design.accentSoft);
        if (Design.cardStroke != 0) {
            badgeBg.setStroke(Math.max(1, Dimen.dp(ctx, 1f)), Design.cardStroke);
        }
        badge.setBackground(badgeBg);
        android.widget.ImageView iv = new android.widget.ImageView(ctx);
        iv.setImageDrawable(Icons.of(ctx, iconType, Design.accent, 36));
        int iconSize = Dimen.dp(ctx, 36);
        FrameLayout.LayoutParams iconLp =
                new FrameLayout.LayoutParams(iconSize, iconSize);
        iconLp.gravity = Gravity.CENTER;
        badge.addView(iv, iconLp);
        int badgeSize = Dimen.dp(ctx, 84);
        LinearLayout.LayoutParams badgeLp =
                new LinearLayout.LayoutParams(badgeSize, badgeSize);
        badgeLp.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(badge, badgeLp);

        TextView m = text(ctx, main, 17f, Design.textPrimary, true);
        m.setGravity(Gravity.CENTER);
        m.setMaxWidth(Dimen.dp(ctx, 320));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Dimen.dp(ctx, 20);
        mlp.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(m, mlp);
        if (sub != null && !sub.isEmpty()) {
            TextView sv = text(ctx, sub, Design.TEXT_SUB, Design.textSecondary, false);
            sv.setGravity(Gravity.CENTER);
            sv.setMaxWidth(Dimen.dp(ctx, 320));
            sv.setLineSpacing(0, 1.25f);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            slp.topMargin = Dimen.dp(ctx, 8);
            slp.gravity = Gravity.CENTER_HORIZONTAL;
            box.addView(sv, slp);
        }
        if (actionLabel != null && action != null) {
            TextView btn = primaryButton(ctx, actionLabel);
            btn.setOnClickListener(action);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            blp.topMargin = Dimen.dp(ctx, 22);
            blp.gravity = Gravity.CENTER_HORIZONTAL;
            box.addView(btn, blp);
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
