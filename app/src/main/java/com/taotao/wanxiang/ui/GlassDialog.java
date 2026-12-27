package com.taotao.wanxiang.ui;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.taotao.wanxiang.glass.GlassHelper;
import com.taotao.wanxiang.glass.GlassPanelView;
import com.taotao.wanxiang.util.AdaptiveLayout;
import com.taotao.wanxiang.util.Dimen;

public final class GlassDialog {

    public interface ItemListener { void onItem(int index); }

    public interface ButtonListener { void onClick(); }

    private GlassDialog() {}

    public static class Builder {
        private final Context ctx;
        private String title;
        private String message;
        private View contentView;
        private String[] items;
        private ItemListener itemListener;
        private int dangerItemIndex = -1;
        private boolean singleChoice;
        private int checkedIndex = -1;
        private String positiveText;
        private ButtonListener positiveListener;
        private boolean positiveIsDanger;
        private String negativeText;
        private ButtonListener negativeListener;
        private boolean cancelable = true;
        private boolean bottomSheet;
        private boolean hasColors;
        private int cSurface, cPrimary, cSecondary, cAccent;

        public Builder(Context ctx) { this.ctx = ctx; }

        public Builder title(String t) { this.title = t; return this; }

        public Builder message(String m) { this.message = m; return this; }

        public Builder content(View v) { this.contentView = v; return this; }

        public Builder items(String[] items, ItemListener l) {
            this.items = items;
            this.itemListener = l;
            this.singleChoice = false;
            return this;
        }

        public Builder dangerItem(int index) {
            this.dangerItemIndex = index;
            return this;
        }

        public Builder singleChoice(String[] items, int checked, ItemListener l) {
            this.items = items;
            this.checkedIndex = checked;
            this.itemListener = l;
            this.singleChoice = true;
            return this;
        }

        public Builder positive(String text, ButtonListener l) {
            this.positiveText = text;
            this.positiveListener = l;
            this.positiveIsDanger = false;
            return this;
        }

        public Builder positiveDanger(String text, ButtonListener l) {
            this.positiveText = text;
            this.positiveListener = l;
            this.positiveIsDanger = true;
            return this;
        }

        public Builder negative(String text, ButtonListener l) {
            this.negativeText = text;
            this.negativeListener = l;
            return this;
        }

        public Builder cancelable(boolean c) { this.cancelable = c; return this; }

        public Builder bottomSheet(boolean b) { this.bottomSheet = b; return this; }

        public Builder colors(int surface, int primary, int secondary, int accent) {
            this.hasColors = true;
            this.cSurface = surface;
            this.cPrimary = primary;
            this.cSecondary = secondary;
            this.cAccent = accent;
            return this;
        }

        private int surface() { return hasColors ? cSurface : Design.surface; }
        private int primary() { return hasColors ? cPrimary : Design.textPrimary; }
        private int secondary() { return hasColors ? cSecondary : Design.textSecondary; }
        private int accent() { return hasColors ? cAccent : Design.accent; }
        private int dividerColor() {
            if (!hasColors) return Design.divider;
            int p = primary();
            return Color.argb(0x22, Color.red(p), Color.green(p), Color.blue(p));
        }

        public Handle build() {
            final Handle handle = new Handle(ctx, bottomSheet, cancelable);
            int padH = Dimen.dp(ctx, Design.DIALOG_PAD_H);
            int radiusPx = Dimen.dp(ctx, Design.RADIUS_DIALOG);

            GlassPanelView panel = new GlassPanelView(ctx);
            panel.setDarkMode(Design.dark);
            panel.setCornerRadiusPx(radiusPx);
            int s = surface();

            int tintAlpha = panel.hasGlassCapture()
                    ? (Design.dark
                            ? GlassHelper.DIALOG_DARK_BACKING_ALPHA
                            : GlassHelper.DIALOG_MIN_BACKING_ALPHA)
                    : (Design.dark ? 0xE8 : 0xF0);
            int strokeColor;
            float strokeWidth;
            if (!hasColors && Design.cardStroke != 0) {
                strokeColor = Design.cardStroke;
                strokeWidth = Dimen.dp(ctx, 1f);
            } else {
                strokeColor = Design.dark ? 0x2EFFFFFF : 0x12000000;
                strokeWidth = 1f;
            }
            panel.setTint(Color.argb(tintAlpha, Color.red(s), Color.green(s), Color.blue(s)),
                    strokeColor, strokeWidth);

            panel.setFallbackBacking(Color.argb(Design.dark ? 0xE8 : 0xF0,
                    Color.red(s), Color.green(s), Color.blue(s)));
            handle.panel = panel;

            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);

            int padBottom = Dimen.dp(ctx, Design.SPACE_PAGE) + (bottomSheet ? radiusPx : 0);
            card.setPadding(padH, Dimen.dp(ctx, Design.DIALOG_PAD_V), padH, padBottom);
            panel.addView(card, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT));
            handle.card = card;

            boolean hasHeader = false;
            if (title != null) {
                TextView t = Widgets.text(ctx, title, Design.TEXT_HEADING, primary(), true);
                card.addView(t, matchWrap());
                hasHeader = true;
            }
            if (contentView != null) {

                if (contentView instanceof EditText) {
                    capInputHeight((EditText) contentView);
                }
                LinearLayout.LayoutParams lp = matchWrap();
                if (contentView instanceof android.widget.ScrollView) lp.weight = 1f;
                if (hasHeader) lp.topMargin = Dimen.dp(ctx, 10);
                if (contentView.getParent() instanceof android.view.ViewGroup) {
                    ((android.view.ViewGroup) contentView.getParent()).removeView(contentView);
                }
                int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
                MaxHeightScrollView contentScroll =
                        new MaxHeightScrollView(ctx, Math.round(screenH * 0.62f));
                contentScroll.addView(contentView, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT));
                card.addView(contentScroll, lp);
                hasHeader = true;
            } else if (message != null) {
                TextView m = Widgets.text(ctx, message, Design.TEXT_BODY, secondary(), false);
                m.setLineSpacing(0, 1.3f);

                int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
                MaxHeightScrollView msgScroll =
                        new MaxHeightScrollView(ctx, Math.round(screenH * 0.5f));
                msgScroll.addView(m, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT));
                LinearLayout.LayoutParams lp = matchWrap();
                if (hasHeader) lp.topMargin = Dimen.dp(ctx, 8);
                card.addView(msgScroll, lp);
                hasHeader = true;
            }

            if (items != null) {
                LinearLayout list = new LinearLayout(ctx);
                list.setOrientation(LinearLayout.VERTICAL);
                for (int i = 0; i < items.length; i++) {
                    list.addView(dividerView());
                    list.addView(itemRow(handle, i));
                }

                int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
                MaxHeightScrollView listScroll =
                        new MaxHeightScrollView(ctx, Math.round(screenH * 0.6f));
                listScroll.addView(list, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT));
                LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

                listLp.leftMargin = -padH;
                listLp.rightMargin = -padH;
                listLp.topMargin = Dimen.dp(ctx, hasHeader ? 10 : 2);
                listLp.weight = 1f;
                card.addView(listScroll, listLp);
            }

            if (positiveText != null || negativeText != null) {
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams rowLp = matchWrap();

                rowLp.topMargin = Dimen.dp(ctx, items != null ? 8 : 14);
                card.addView(row, rowLp);
                if (negativeText != null) {
                    row.addView(button(handle, negativeText, secondary(), false, negativeListener));
                }
                if (positiveText != null) {
                    int color = positiveIsDanger ? Design.danger : accent();
                    TextView b = button(handle, positiveText, color, true, positiveListener);
                    if (negativeText != null) {
                        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) b.getLayoutParams();
                        lp.leftMargin = Dimen.dp(ctx, 8);
                    }
                    row.addView(b);
                }
            }

            int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
            android.app.Activity host = findActivity(ctx);
            if (host != null && host.getWindow() != null
                    && host.getWindow().getDecorView().getWidth() > 0) {
                screenW = host.getWindow().getDecorView().getWidth();
            }
            FrameLayout.LayoutParams plp;
            if (bottomSheet) {
                plp = new FrameLayout.LayoutParams(
                        AdaptiveLayout.sheetWidthPx(screenW,
                                Dimen.dp(ctx, AdaptiveLayout.SHEET_MAX_WIDTH_DP)),
                        FrameLayout.LayoutParams.WRAP_CONTENT);
                plp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                plp.bottomMargin = -radiusPx;
            } else {
                plp = new FrameLayout.LayoutParams(
                        Math.min(Math.round(screenW * 0.88f), Dimen.dp(ctx, 360)),
                        FrameLayout.LayoutParams.WRAP_CONTENT);
                plp.gravity = Gravity.CENTER;
                plp.topMargin = plp.bottomMargin = Dimen.dp(ctx, 36);
            }
            android.view.WindowInsets insets = host == null || host.getWindow() == null
                    ? null : host.getWindow().getDecorView().getRootWindowInsets();
            int statusBarPx = insets == null ? Dimen.dp(ctx, 24)
                    : android.os.Build.VERSION.SDK_INT >= 30
                    ? insets.getInsets(android.view.WindowInsets.Type.statusBars()
                            | android.view.WindowInsets.Type.displayCutout()).top
                    : insets.getSystemWindowInsetTop();
            plp.topMargin = statusBarPx + Dimen.dp(ctx, 16);
            if (!bottomSheet) plp.bottomMargin = Dimen.dp(ctx, 16);
            handle.panelLayoutParams = plp;
            return handle;
        }

        public Handle show() {
            Handle h = build();

            Activity a = findActivity(ctx);
            if (a != null && (a.isFinishing() || a.isDestroyed())) {
                return h;
            }
            h.show();
            return h;
        }

        private void capInputHeight(EditText et) {
            try {
                if (et.getMaxLines() == 1) return;
                int maxH = Math.round(ctx.getResources().getDisplayMetrics().heightPixels * 0.4f);
                et.setMaxHeight(maxH);
                et.setVerticalScrollBarEnabled(true);
                et.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
                et.setMovementMethod(
                        android.text.method.ScrollingMovementMethod.getInstance());
            } catch (Throwable ignored) {

            }
        }

        private View dividerView() {
            View v = new View(ctx);
            v.setBackgroundColor(dividerColor());

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Dimen.dp(ctx, 0.6f)));
            lp.leftMargin = Dimen.dp(ctx, Design.DIALOG_PAD_H);
            v.setLayoutParams(lp);
            return v;
        }

        private View itemRow(final Handle handle, final int index) {
            boolean checked = singleChoice && index == checkedIndex;
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(Dimen.dp(ctx, 50));
            int padH = Dimen.dp(ctx, Design.DIALOG_PAD_H);
            row.setPadding(padH, Dimen.dp(ctx, 8), padH, Dimen.dp(ctx, 8));
            row.setBackground(Widgets.pressBg(ctx, Color.TRANSPARENT, 0));
            row.setClickable(true);

            int labelColor = checked ? accent()
                    : (!singleChoice && index == dangerItemIndex) ? Design.danger : primary();
            TextView label = Widgets.text(ctx, items[index], Design.TEXT_BODY,
                    labelColor, false);
            row.addView(label, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            if (checked) {
                ImageView check = new ImageView(ctx);
                check.setImageDrawable(Icons.of(ctx, Icons.CHECK, accent(), 20));
                int size = Dimen.dp(ctx, 20);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
                lp.leftMargin = Dimen.dp(ctx, 8);
                row.addView(check, lp);
            }
            row.setOnClickListener(v -> {
                ItemListener l = itemListener;
                dismissNow(handle);
                if (l != null) l.onItem(index);
            });
            return row;
        }

        private TextView button(final Handle handle, String text, int color, boolean bold,
                                final ButtonListener listener) {
            TextView b = Widgets.text(ctx, text, Design.TEXT_BODY, color, bold);
            b.setGravity(Gravity.CENTER);
            b.setMinimumHeight(Dimen.dp(ctx, 42));
            int padH = Dimen.dp(ctx, 16);
            b.setPadding(padH, 0, padH, 0);
            b.setBackground(Widgets.glassPillBg(ctx));
            b.setClickable(true);
            b.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            b.setOnClickListener(v -> {
                dismissNow(handle);
                if (listener != null) listener.onClick();
            });
            return b;
        }

        private static LinearLayout.LayoutParams matchWrap() {
            return new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        }

        private static void dismissNow(Handle handle) {
            if (handle != null) {
                handle.dismissImmediately();
            }
        }
    }

    private static final class MaxHeightScrollView extends android.widget.ScrollView {
        private final int maxHeightPx;

        MaxHeightScrollView(Context context, int maxHeightPx) {
            super(context);
            this.maxHeightPx = maxHeightPx;
            setFillViewport(false);
            setVerticalScrollBarEnabled(true);
            setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            int bounded = Math.min(getMeasuredHeight(), maxHeightPx);
            setMeasuredDimension(getMeasuredWidth(), bounded);
        }
    }

    public static Handle confirmDanger(Context ctx, String title, String message, String positive,
                                       ButtonListener onPos) {
        return new Builder(ctx).title(title).message(message)
                .negative("取消", null)
                .positiveDanger(positive, onPos)
                .show();
    }

    public static Handle info(Context ctx, String title, String message) {
        return new Builder(ctx).title(title).message(message)
                .positive("知道了", null)
                .show();
    }

    public static Handle menu(Context ctx, String title, String[] items, ItemListener l) {
        return new Builder(ctx).title(title).items(items, l).show();
    }

    public static Handle menuDanger(Context ctx, String title, String[] items, int dangerIndex,
                                    ItemListener l) {
        return new Builder(ctx).title(title).items(items, l).dangerItem(dangerIndex).show();
    }

    static Activity findActivity(Context ctx) {
        Context c = ctx;
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) {
                return (Activity) c;
            }
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    public static final class Handle {
        private final Context ctx;
        private final boolean bottomSheet;
        private final boolean cancelable;
        GlassPanelView panel;
        View card;
        FrameLayout.LayoutParams panelLayoutParams;

        private ScrimLayout scrim;
        private boolean showing;
        private boolean dismissing;
        private boolean animating;
        private float imeShiftY;
        private DialogInterface.OnDismissListener dismissListener;
        private ViewTreeObserver.OnGlobalLayoutListener imeListener;
        private View decorView;

        Handle(Context ctx, boolean bottomSheet, boolean cancelable) {
            this.ctx = ctx;
            this.bottomSheet = bottomSheet;
            this.cancelable = cancelable;
        }

        public boolean isShowing() {
            return showing;
        }

        public void setOnDismissListener(DialogInterface.OnDismissListener l) {
            this.dismissListener = l;
        }

        public void show() {
            if (showing || panel == null) return;
            Activity activity = findActivity(ctx);

            if (activity == null || activity.getWindow() == null
                    || activity.isFinishing() || activity.isDestroyed()) {

                return;
            }
            decorView = activity.getWindow().getDecorView();
            if (!(decorView instanceof ViewGroup)) return;

            View content = activity.findViewById(android.R.id.content);
            if (content != null) {
                panel.setBackdropSource(content);
            }

            panel.requestWindowSnapshot(activity.getWindow());

            scrim = new ScrimLayout(activity);
            scrim.setBackgroundColor(0x52000000);
            scrim.setFocusable(true);
            scrim.setFocusableInTouchMode(true);
            scrim.setOnClickListener(v -> {
                if (cancelable) dismiss();
            });
            if (panel.getParent() instanceof ViewGroup) {
                ((ViewGroup) panel.getParent()).removeView(panel);
            }
            scrim.addView(panel, panelLayoutParams);
            ((ViewGroup) decorView).addView(scrim, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT));
            showing = true;
            dismissing = false;
            registerImeListener();
            scrim.requestFocus();

            try {
                animating = true;
                scrim.setAlpha(0f);
                scrim.animate().alpha(1f).setDuration(160)
                        .setInterpolator(new DecelerateInterpolator()).start();
                if (bottomSheet) {
                    panel.setAlpha(0f);
                    panel.setTranslationY(Dimen.dp(ctx, 24));
                    panel.animate().alpha(1f).translationY(0f)
                            .setDuration(200).setInterpolator(new DecelerateInterpolator())
                            .withEndAction(() -> {
                                animating = false;
                                applyImeShift();
                            }).start();
                } else {
                    panel.setAlpha(0f);
                    panel.setScaleX(0.96f);
                    panel.setScaleY(0.96f);
                    panel.animate().alpha(1f).scaleX(1f).scaleY(1f)
                            .setDuration(200).setInterpolator(new DecelerateInterpolator())
                            .withEndAction(() -> animating = false).start();
                }
            } catch (Throwable ignored) {
                animating = false;
                resetPanelTransform();
            }
        }

        public void dismiss() {
            if (!showing || dismissing) return;
            dismissing = true;
            if (scrim == null || panel == null) {
                detach();
                return;
            }
            try {
                animating = true;
                scrim.animate().alpha(0f).setDuration(140)
                        .setInterpolator(new DecelerateInterpolator()).start();
                if (bottomSheet) {
                    panel.animate().alpha(0f)
                            .translationY(Dimen.dp(ctx, 24) + imeShiftY)
                            .setDuration(140).setInterpolator(new DecelerateInterpolator())
                            .withEndAction(this::detach).start();
                } else {
                    panel.animate().alpha(0f).scaleX(0.96f).scaleY(0.96f)
                            .setDuration(140).setInterpolator(new DecelerateInterpolator())
                            .withEndAction(this::detach).start();
                }
            } catch (Throwable ignored) {
                detach();
            }
        }

        void dismissImmediately() {
            if (!showing) return;
            dismissing = true;
            if (scrim != null) {
                try { scrim.animate().cancel(); } catch (Throwable ignored) {}
            }
            if (panel != null) {
                try { panel.animate().cancel(); } catch (Throwable ignored) {}
            }
            detach();
        }

        private void detach() {
            showing = false;
            animating = false;
            unregisterImeListener();
            if (scrim != null && scrim.getParent() instanceof ViewGroup) {
                ((ViewGroup) scrim.getParent()).removeView(scrim);
            }
            scrim = null;
            DialogInterface.OnDismissListener l = dismissListener;
            if (l != null) {
                try { l.onDismiss(null); } catch (Throwable ignored) {}
            }
        }

        private void resetPanelTransform() {
            if (panel == null) return;
            panel.setAlpha(1f);
            panel.setScaleX(1f);
            panel.setScaleY(1f);
            panel.setTranslationY(imeShiftY);
            if (scrim != null) scrim.setAlpha(1f);
        }

        private void registerImeListener() {
            if (decorView == null) return;
            imeListener = () -> {
                if (!showing || decorView == null || panel == null) return;
                Rect r = new Rect();
                decorView.getWindowVisibleDisplayFrame(r);
                int kb = decorView.getHeight() - r.bottom;
                float target = 0f;
                if (kb > Dimen.dp(ctx, 100)) {
                    target = bottomSheet ? -kb : -kb / 2f;
                    if (!bottomSheet && panel.getHeight() > 0) {

                        float maxShift = Math.max(0,
                                (decorView.getHeight() - panel.getHeight()) / 2f - r.top);
                        target = Math.max(target, -maxShift);
                    }
                }
                if (Math.abs(target - imeShiftY) > 0.5f) {
                    imeShiftY = target;
                    if (!animating) applyImeShift();
                }
            };
            ViewTreeObserver obs = decorView.getViewTreeObserver();
            if (obs.isAlive()) {
                obs.addOnGlobalLayoutListener(imeListener);
            }
        }

        private void unregisterImeListener() {
            if (decorView != null && imeListener != null) {
                try {
                    ViewTreeObserver obs = decorView.getViewTreeObserver();
                    if (obs.isAlive()) {
                        obs.removeOnGlobalLayoutListener(imeListener);
                    }
                } catch (Throwable ignored) {}
            }
            imeListener = null;
            imeShiftY = 0f;
        }

        private void applyImeShift() {
            if (panel != null) {
                panel.setTranslationY(imeShiftY);
            }
        }

        private final class ScrimLayout extends FrameLayout {
            ScrimLayout(Context c) {
                super(c);
            }

            @Override
            public boolean dispatchKeyEvent(KeyEvent event) {
                if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN
                            && event.getRepeatCount() == 0 && cancelable) {
                        dismiss();
                    }
                    return true;
                }
                return super.dispatchKeyEvent(event);
            }
        }
    }
}
