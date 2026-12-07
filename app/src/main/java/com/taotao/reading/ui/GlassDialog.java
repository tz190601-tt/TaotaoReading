package com.taotao.reading.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.taotao.reading.util.Dimen;

/**
 * 全 App 唯一弹窗入口：液态玻璃视觉（半透明卡面 + 描边 + 窗口背景模糊），
 * 所有确认框 / 提示框 / 菜单 / 单选 / 底部弹窗都走这里，不再直接用系统 AlertDialog。
 */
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
        private int dangerItemIndex = -1; // 普通菜单中标红的危险项下标（如「删除」），-1=无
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

        /** 自定义内容区（与 message 二选一）；组件不再加内边距，调用方自理。 */
        public Builder content(View v) { this.contentView = v; return this; }

        public Builder items(String[] items, ItemListener l) {
            this.items = items;
            this.itemListener = l;
            this.singleChoice = false;
            return this;
        }

        /** 普通菜单中把某项标为危险红（Design.danger），如长按菜单里的「删除书籍」。 */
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

        /** 覆盖 Design 色（阅读器自有主题时用）。 */
        public Builder colors(int surface, int primary, int secondary, int accent) {
            this.hasColors = true;
            this.cSurface = surface;
            this.cPrimary = primary;
            this.cSecondary = secondary;
            this.cAccent = accent;
            return this;
        }

        // ---- 生效颜色 ----
        private int surface() { return hasColors ? cSurface : Design.surface; }
        private int primary() { return hasColors ? cPrimary : Design.textPrimary; }
        private int secondary() { return hasColors ? cSecondary : Design.textSecondary; }
        private int accent() { return hasColors ? cAccent : Design.accent; }
        private int dividerColor() {
            if (!hasColors) return Design.divider;
            int p = primary();
            return Color.argb(0x22, Color.red(p), Color.green(p), Color.blue(p));
        }

        public Dialog build() {
            final GlassDialogImpl dialog = new GlassDialogImpl(ctx, bottomSheet);
            int padH = Dimen.dp(ctx, Design.DIALOG_PAD_H);

            // ---------- 卡片 ----------
            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(padH, Dimen.dp(ctx, Design.DIALOG_PAD_V), padH, Dimen.dp(ctx, Design.SPACE_PAGE));
            card.setBackground(cardBackground());
            dialog.card = card;

            boolean hasHeader = false;
            if (title != null) {
                TextView t = Widgets.text(ctx, title, Design.TEXT_HEADING, primary(), true);
                card.addView(t, matchWrap());
                hasHeader = true;
            }
            if (contentView != null) {
                // message 与 content 二选一，content 优先
                if (contentView instanceof EditText) {
                    capInputHeight((EditText) contentView);
                }
                LinearLayout.LayoutParams lp = matchWrap();
                if (hasHeader) lp.topMargin = Dimen.dp(ctx, 10);
                if (contentView.getParent() instanceof android.view.ViewGroup) {
                    ((android.view.ViewGroup) contentView.getParent()).removeView(contentView);
                }
                card.addView(contentView, lp);
                hasHeader = true;
            } else if (message != null) {
                TextView m = Widgets.text(ctx, message, Design.TEXT_BODY, secondary(), false);
                m.setLineSpacing(0, 1.3f);
                LinearLayout.LayoutParams lp = matchWrap();
                if (hasHeader) lp.topMargin = Dimen.dp(ctx, 8);
                card.addView(m, lp);
                hasHeader = true;
            }

            // ---------- 列表项（普通菜单 / 单选） ----------
            if (items != null) {
                LinearLayout list = new LinearLayout(ctx);
                list.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                // 整行可点：列表左右抵到卡片边缘，行内再用 20dp 内边距与标题对齐
                listLp.leftMargin = -padH;
                listLp.rightMargin = -padH;
                listLp.topMargin = Dimen.dp(ctx, hasHeader ? 10 : 2);
                card.addView(list, listLp);
                for (int i = 0; i < items.length; i++) {
                    list.addView(dividerView());
                    list.addView(itemRow(dialog, i));
                }
            }

            // ---------- 按钮行 ----------
            if (positiveText != null || negativeText != null) {
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams rowLp = matchWrap();
                rowLp.topMargin = Dimen.dp(ctx, 14);
                card.addView(row, rowLp);
                if (negativeText != null) {
                    row.addView(button(dialog, negativeText, secondary(), false, negativeListener));
                }
                if (positiveText != null) {
                    int color = positiveIsDanger ? Design.danger : accent();
                    TextView b = button(dialog, positiveText, color, true, positiveListener);
                    if (negativeText != null) {
                        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) b.getLayoutParams();
                        lp.leftMargin = Dimen.dp(ctx, 8);
                    }
                    row.addView(b);
                }
            }

            dialog.setContentView(card);
            dialog.setCancelable(cancelable);
            dialog.setCanceledOnTouchOutside(cancelable);
            setupWindow(dialog);
            return dialog;
        }

        public Dialog show() {
            Dialog d = build();
            // 宿主 Activity 正在销毁时不再弹出：异步回调晚到（如发现页分类拉取
            // 完成后弹框）会抛 BadTokenException。返回未显示的 dialog，
            // 调用方对返回值的使用仅限 dismiss/isShowing，未 show 也安全
            if (ctx instanceof Activity) {
                Activity a = (Activity) ctx;
                if (a.isFinishing() || a.isDestroyed()) {
                    return d;
                }
            }
            d.show();
            return d;
        }

        /**
         * 输入型对话框统一限高：多行 EditText 默认按全文高度膨胀，长文本粘贴
         * （实测 2294 字符）会把按钮行挤出窗口、按钮点不到，还伴随全文反复
         * 测量引发的卡顿/ANR。在组件层给直传的 EditText 限高（屏幕高 40%）
         * 并开启内部滚动，保证按钮行永远可见，所有调用方受益。
         * 单行输入（maxLines==1 / 单行输入类型）高度本就有界，不处理。
         */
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
                // 限高失败不应让弹窗崩溃，最坏退回原有膨胀行为
            }
        }

        private GradientDrawable cardBackground() {
            GradientDrawable d = new GradientDrawable();
            float r = Dimen.dp(ctx, Design.RADIUS_DIALOG);
            if (bottomSheet) {
                d.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            } else {
                d.setCornerRadius(r);
            }
            int s = surface();
            int alpha = Design.dark ? 0xE8 : 0xF0;
            d.setColor(Color.argb(alpha, Color.red(s), Color.green(s), Color.blue(s)));
            // 主题卡片描边优先；阅读器自定义色时仍走通用描边
            if (!hasColors && Design.cardStroke != 0) {
                d.setStroke(Math.max(1, Dimen.dp(ctx, 1f)), Design.cardStroke);
            } else {
                d.setStroke(1, Design.dark ? 0x2EFFFFFF : 0x12000000);
            }
            return d;
        }

        private void setupWindow(Dialog dialog) {
            try {
                Window w = dialog.getWindow();
                if (w == null) return;
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.dimAmount = 0.32f;
                int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
                if (bottomSheet) {
                    lp.width = WindowManager.LayoutParams.MATCH_PARENT;
                    lp.gravity = Gravity.BOTTOM;
                } else {
                    lp.width = Math.min(Math.round(screenW * 0.88f), Dimen.dp(ctx, 360));
                    lp.gravity = Gravity.CENTER;
                }
                lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
                if (Build.VERSION.SDK_INT >= 31) {
                    try {
                        lp.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
                        lp.setBlurBehindRadius(Dimen.dp(ctx, 28));
                    } catch (Throwable ignored) {
                        // 个别 ROM 不支持背景模糊时静默降级为普通 dim
                    }
                }
                w.setAttributes(lp);
            } catch (Throwable ignored) {
                // window 属性设置失败不应让弹窗崩溃
            }
        }

        private View dividerView() {
            View v = new View(ctx);
            v.setBackgroundColor(dividerColor());
            // v2.0.1：与 Widgets.insetDivider 同口径——左缩进对齐行文字起点
            // （行内边距 DIALOG_PAD_H），不再通栏全宽硬线
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Dimen.dp(ctx, 0.6f)));
            lp.leftMargin = Dimen.dp(ctx, Design.DIALOG_PAD_H);
            v.setLayoutParams(lp);
            return v;
        }

        private View itemRow(final Dialog dialog, final int index) {
            boolean checked = singleChoice && index == checkedIndex;
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(Dimen.dp(ctx, 48));
            int padH = Dimen.dp(ctx, Design.DIALOG_PAD_H);
            row.setPadding(padH, Dimen.dp(ctx, 6), padH, Dimen.dp(ctx, 6));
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
                dismissNow(dialog);
                if (l != null) l.onItem(index);
            });
            return row;
        }

        private TextView button(final Dialog dialog, String text, int color, boolean bold,
                                final ButtonListener listener) {
            TextView b = Widgets.text(ctx, text, Design.TEXT_BODY, color, bold);
            b.setGravity(Gravity.CENTER);
            b.setMinimumHeight(Dimen.dp(ctx, 40));
            int padH = Dimen.dp(ctx, 12);
            b.setPadding(padH, 0, padH, 0);
            b.setBackground(Widgets.pressBg(ctx, Color.TRANSPARENT, Design.RADIUS_BUTTON));
            b.setClickable(true);
            b.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            b.setOnClickListener(v -> {
                dismissNow(dialog);
                if (listener != null) listener.onClick();
            });
            return b;
        }

        private static LinearLayout.LayoutParams matchWrap() {
            return new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        }

        /**
         * 点击后要立刻执行 listener 的场景用同步关闭：普通 dismiss() 是 140ms
         * 退场动画，listener 若在这期间 recreate 宿主或弹下一个框，
         * 旧窗会挂在正在销毁的窗口上（BadToken/窗口泄漏）。先同步关掉再回调。
         */
        private static void dismissNow(Dialog dialog) {
            if (dialog instanceof GlassDialogImpl) {
                ((GlassDialogImpl) dialog).dismissImmediately();
            } else {
                dialog.dismiss();
            }
        }
    }

    // ------------------------------------------------------------- 快捷入口

    // 1.0 清理：confirm(...) 快捷入口零调用（全局检索确认，实际调用都走
    // confirmDanger/info/menu/Builder），已删除

    public static Dialog confirmDanger(Context ctx, String title, String message, String positive,
                                       ButtonListener onPos) {
        return new Builder(ctx).title(title).message(message)
                .negative("取消", null)
                .positiveDanger(positive, onPos)
                .show();
    }

    public static Dialog info(Context ctx, String title, String message) {
        return new Builder(ctx).title(title).message(message)
                .positive("知道了", null)
                .show();
    }

    public static Dialog menu(Context ctx, String title, String[] items, ItemListener l) {
        return new Builder(ctx).title(title).items(items, l).show();
    }

    /** 带危险项标红的菜单：dangerIndex 指向「删除」类条目，显示为 Design.danger 红。 */
    public static Dialog menuDanger(Context ctx, String title, String[] items, int dangerIndex,
                                    ItemListener l) {
        return new Builder(ctx).title(title).items(items, l).dangerItem(dangerIndex).show();
    }

    // ------------------------------------------------------------- 带进出场动效的 Dialog

    private static final class GlassDialogImpl extends Dialog {
        View card;
        private final boolean bottomSheet;
        private boolean dismissing;

        GlassDialogImpl(Context ctx, boolean bottomSheet) {
            super(ctx);
            this.bottomSheet = bottomSheet;
            try {
                requestWindowFeature(Window.FEATURE_NO_TITLE);
            } catch (Throwable ignored) {
            }
        }

        @Override
        public void show() {
            super.show();
            if (card == null) return;
            try {
                if (bottomSheet) {
                    card.setAlpha(0f);
                    card.setTranslationY(card.getContext() != null
                            ? Dimen.dp(card.getContext(), 24) : 24);
                    card.animate().alpha(1f).translationY(0f)
                            .setDuration(200).setInterpolator(new DecelerateInterpolator()).start();
                } else {
                    card.setAlpha(0f);
                    card.setScaleX(0.96f);
                    card.setScaleY(0.96f);
                    card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                            .setDuration(200).setInterpolator(new DecelerateInterpolator()).start();
                }
            } catch (Throwable ignored) {
                if (card != null) {
                    card.setAlpha(1f);
                    card.setScaleX(1f);
                    card.setScaleY(1f);
                    card.setTranslationY(0f);
                }
            }
        }

        @Override
        public void dismiss() {
            if (dismissing) return;
            dismissing = true;
            if (card == null || !isShowing()) {
                doDismiss();
                return;
            }
            try {
                if (bottomSheet) {
                    card.animate().alpha(0f)
                            .translationY(Dimen.dp(card.getContext(), 24))
                            .setDuration(140).setInterpolator(new DecelerateInterpolator())
                            .withEndAction(this::doDismiss).start();
                } else {
                    card.animate().alpha(0f).scaleX(0.96f).scaleY(0.96f)
                            .setDuration(140).setInterpolator(new DecelerateInterpolator())
                            .withEndAction(this::doDismiss).start();
                }
            } catch (Throwable ignored) {
                doDismiss();
            }
        }

        /** 跳过退场动画立即关闭（点击回调路径专用，见 Builder.dismissNow）。 */
        void dismissImmediately() {
            dismissing = true;
            if (card != null) {
                try {
                    card.animate().cancel();
                } catch (Throwable ignored) {
                }
            }
            doDismiss();
        }

        private void doDismiss() {
            try {
                super.dismiss();
            } catch (Throwable ignored) {
            }
        }
    }
}
