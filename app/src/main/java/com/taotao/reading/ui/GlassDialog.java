package com.taotao.reading.ui;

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

import com.taotao.reading.glass.GlassHelper;
import com.taotao.reading.glass.GlassPanelView;
import com.taotao.reading.util.Dimen;

/**
 * 全 App 唯一弹窗入口：所有确认框 / 提示框 / 菜单 / 单选 / 底部弹窗都走
 * 这里，不再直接用系统 AlertDialog。
 *
 * <p>v2.2.1 起实现从独立 Dialog 窗口改为应用内浮层：半透明遮罩 + 玻璃
 * 面板（{@link GlassPanelView}）直接加到宿主 Activity 的 DecorView 上，
 * 面板本体与底栏共用液态玻璃（API 33+ 折射+高光、31–32 纯模糊、
 * 更低版本半透明卡面），不再用系统 FLAG_BLUR_BEHIND 的「只有糊」。
 * 对外 API 不变：Builder 链式配置 + {@link Handle} 的
 * show/dismiss/isShowing/setOnDismissListener，与旧 Dialog 用法一一对应，
 * 调用方只换了声明类型。点遮罩取消、返回键取消、进出场动画语义与旧版
 * 一致；输入框弹窗在软键盘弹起时上面板随键盘上移（见 Handle 的
 * IME 监听），保证输入框与按钮行可见可点。</p>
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

        public Handle build() {
            final Handle handle = new Handle(ctx, bottomSheet, cancelable);
            int padH = Dimen.dp(ctx, Design.DIALOG_PAD_H);
            int radiusPx = Dimen.dp(ctx, Design.RADIUS_DIALOG);

            // ---------- 玻璃面板 + 卡片内容 ----------
            GlassPanelView panel = new GlassPanelView(ctx);
            panel.setCornerRadiusPx(radiusPx);
            int s = surface();
            // 玻璃捕获生效（31+）时 tint 只留极淡着色：DIALOG_MIN_
            // BACKING_ALPHA 已由 v2.2.2 的 0x14 在 v2.2.3 再降到 0x08，
            // 向全局 tint=0 政策靠拢，不借阅读器栏的 0xA6（真机实证
            // 65% 衬底把玻璃采样盖成实心白卡）；文字对比度改由面板
            // 36dp 强模糊保证。无捕获（<31）时 tint 即旧卡面全 alpha
            int tintAlpha = panel.hasGlassCapture()
                    ? GlassHelper.DIALOG_MIN_BACKING_ALPHA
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
            // v2.3.13：兜底衬底 = 无捕获档的旧卡面色。捕获被快照健康
            // 检查证实前由 GlassPanelView 显示它，证实后自动透明——
            // 捕获在个别真机产出为空时弹窗退化为旧卡面而非全透明
            // （tao 真机实证阅读器内下载/朗读弹窗只剩文字浮着）
            panel.setFallbackBacking(Color.argb(Design.dark ? 0xE8 : 0xF0,
                    Color.red(s), Color.green(s), Color.blue(s)));
            handle.panel = panel;

            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            // 底部面板的面板本体向下多延一个圆角半径（圆角藏到屏外、只露
            // 顶部两角），卡片底内距相应补回，保证内容不被屏边裁掉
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
                // v2.3.19 审查 M8：message 限高滚动，长简介不再把按钮顶出屏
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

            // ---------- 列表项（普通菜单 / 单选） ----------
            if (items != null) {
                LinearLayout list = new LinearLayout(ctx);
                list.setOrientation(LinearLayout.VERTICAL);
                for (int i = 0; i < items.length; i++) {
                    list.addView(dividerView());
                    list.addView(itemRow(handle, i));
                }
                // v2.3.1：列表必须可滚 + 限高。此前全部行直接平铺进卡片
                // 的 LinearLayout（无任何滚动容器、高度无上限）：短菜单
                // 看不出问题，长列表（如漫画目录 360 话）整卡被撑到屏外、
                // 行够不着也滑不动（tao 真机实证：包子目录滑不到后面的
                // 卷）。文字阅读器目录走 content(ListView) 自带滚动才没
                // 中招。现统一把列表包进限高 ScrollView（上限为屏高
                // 60%，给标题/按钮行留位），短列表高度仍按内容自适应。
                int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
                MaxHeightScrollView listScroll =
                        new MaxHeightScrollView(ctx, Math.round(screenH * 0.6f));
                listScroll.addView(list, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT));
                LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                // 整行可点：列表左右抵到卡片边缘，行内再用 20dp 内边距与标题对齐
                listLp.leftMargin = -padH;
                listLp.rightMargin = -padH;
                listLp.topMargin = Dimen.dp(ctx, hasHeader ? 10 : 2);
                card.addView(listScroll, listLp);
            }

            // ---------- 按钮行 ----------
            if (positiveText != null || negativeText != null) {
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams rowLp = matchWrap();
                // v2.2.2：面板高度收紧——带列表项的弹窗（单选/菜单）里按钮行
                // 与末项之间原 14dp 边距叠上末项行自身的下半行空白，视觉上
                // 空一大截（真机反馈）；有列表时收紧到 8dp，按钮行紧跟内容。
                // 无列表的确认/信息框保持 14dp 呼吸感。注：面板高度经模拟器
                // dump 逐项核账与内容总和一致，无测量膨胀，此处只收边距。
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

            // ---------- 面板在遮罩层中的落位 ----------
            int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
            FrameLayout.LayoutParams plp;
            if (bottomSheet) {
                plp = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT);
                plp.gravity = Gravity.BOTTOM;
                plp.bottomMargin = -radiusPx; // 底部圆角藏到屏外，只露顶部两角
            } else {
                plp = new FrameLayout.LayoutParams(
                        Math.min(Math.round(screenW * 0.88f), Dimen.dp(ctx, 360)),
                        FrameLayout.LayoutParams.WRAP_CONTENT);
                plp.gravity = Gravity.CENTER;
            }
            handle.panelLayoutParams = plp;
            return handle;
        }

        public Handle show() {
            Handle h = build();
            // 宿主 Activity 正在销毁时不再弹出：异步回调晚到（如发现页分类拉取
            // 完成后弹框）旧实现会抛 BadTokenException，浮层虽无此问题，
            // 仍保持同一守卫语义。返回未显示的 handle，调用方对返回值的
            // 使用仅限 dismiss/isShowing，未 show 也安全
            Activity a = findActivity(ctx);
            if (a != null && (a.isFinishing() || a.isDestroyed())) {
                return h;
            }
            h.show();
            return h;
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

        private View itemRow(final Handle handle, final int index) {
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
                dismissNow(handle);
                if (l != null) l.onItem(index);
            });
            return row;
        }

        private TextView button(final Handle handle, String text, int color, boolean bold,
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
                dismissNow(handle);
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
         * 旧浮层会挂在正在销毁的视图树上。先同步关掉再回调（与旧版一致）。
         */
        private static void dismissNow(Handle handle) {
            if (handle != null) {
                handle.dismissImmediately();
            }
        }
    }

    /**
     * 高度封顶的 ScrollView（与 reader.BoundedScrollView 同语义，弹窗包内
     * 自带一份避免 ui→reader 反向依赖）：高度取内容高度与上限的较小值。
     */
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

    // ------------------------------------------------------------- 快捷入口

    // 1.0 清理：confirm(...) 快捷入口零调用（全局检索确认，实际调用都走
    // confirmDanger/info/menu/Builder），已删除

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

    /** 带危险项标红的菜单：dangerIndex 指向「删除」类条目，显示为 Design.danger 红。 */
    public static Handle menuDanger(Context ctx, String title, String[] items, int dangerIndex,
                                    ItemListener l) {
        return new Builder(ctx).title(title).items(items, l).dangerItem(dangerIndex).show();
    }

    /** 从任意 Context 里剥出宿主 Activity（页面 ctx 即 Activity 本人或其包装）。 */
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

    // ------------------------------------------------------------- 浮层句柄

    /**
     * 弹窗句柄：替代旧版返回的 android.app.Dialog。方法集与调用方实际
     * 用到的 Dialog 子集一一对应（show/dismiss/isShowing/
     * setOnDismissListener），语义保持：show 可重复调用安全、dismiss
     * 带 140ms 退场动画、点按钮/选项走 dismissImmediately 同步关闭。
     */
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
            // v2.3.19 审查 M8：销毁守卫下沉到 Handle.show（build().show()
            // 路径此前绕过 Builder 守卫往死 DecorView 挂浮层）
            if (activity == null || activity.getWindow() == null
                    || activity.isFinishing() || activity.isDestroyed()) {
                // 无宿主 Activity 时无处可挂：保持未显示（与旧版宿主守卫同哲学）
                return;
            }
            decorView = activity.getWindow().getDecorView();
            if (!(decorView instanceof ViewGroup)) return;
            // 背景源 = Activity 内容根（不含本浮层自己），捕获口径见 GlassPanelView
            View content = activity.findViewById(android.R.id.content);
            if (content != null) {
                panel.setBackdropSource(content);
            }
            // v2.3.13：整窗快照捕获（须在浮层加入 DecorView 前请求，
            // 快照不含弹窗自身）；快照健康检查与兜底衬底逻辑在
            // GlassPanelView 内，实时重绘源保留为快照失败时的回退
            panel.requestWindowSnapshot(activity.getWindow());

            scrim = new ScrimLayout(activity);
            scrim.setBackgroundColor(0x52000000); // 与旧版 dimAmount 0.32 等效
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

            // 进场动画（与旧版同参数：200ms；底部面板上滑、居中弹窗微缩放淡入）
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

        /** 跳过退场动画立即关闭（点击回调路径专用，见 Builder.dismissNow）。 */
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

        // ---- 软键盘避让：键盘弹起时面板上移，保证输入框与按钮行可见可点 ----
        // 浮层与宿主同窗，宿主未声明 windowSoftInputMode 时系统不会自动
        // 为浮层避让；这里按窗口可见区高度差估算键盘高，居中弹窗上移
        // 键盘高的一半、底部面板上移整个键盘高，键盘收起自动复位。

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
                        // 居中弹窗上移后顶边不得越过可见区顶部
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

        /** 遮罩层：返回键在到达子 View 前先拦截（子 View 不消费 BACK 时亦然）。 */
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
                    return true; // 显示期间 BACK 一律由弹窗消费（不可取消时亦然，与旧 Dialog 一致）
                }
                return super.dispatchKeyEvent(event);
            }
        }
    }
}
