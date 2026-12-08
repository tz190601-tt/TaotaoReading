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

    /**
     * 「漫画」胶囊徽标（v2.2.0）：发现结果卡、书源行、书架封面角标共用
     * 同一造型——accent 实底 + 白字 + 全圆角，保证漫画在各页面一眼可辨、
     * 视觉语言一致。默认 GONE 语义由调用方控制可见性。
     */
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

    /**
     * 圆角填充背景。主题带卡片描边色（Design.cardStroke）时，
     * 仅给卡片级圆角（≥8dp）加 1dp 描边；整行铺满的 radius=0 行背景不描边，避免与分隔线重影。
     */
    public static GradientDrawable roundedBg(int color, float radiusDp, Context ctx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(Dimen.dp(ctx, radiusDp));
        if (Design.cardStroke != 0 && radiusDp >= 8f) {
            d.setStroke(Math.max(1, Dimen.dp(ctx, 1f)), Design.cardStroke);
        }
        return d;
    }

    /** 带按压波纹的圆角背景（卡片/按钮）。 */
    public static RippleDrawable pressBg(Context ctx, int color, float radiusDp) {
        GradientDrawable bg = roundedBg(color, radiusDp, ctx);
        int ripple = Design.dark ? 0x33FFFFFF : 0x1A000000;
        return new RippleDrawable(ColorStateList.valueOf(ripple), bg, bg);
    }

    /**
     * 卡片背景（v2.0.0）：pressBg 之上叠一层向下偏移 2dp 的微阴影层（Design.cardShadowColor），
     * 给平面卡片一点浮起感；阴影画在卡片自身 bounds 内（底层满幅、上层底部内缩），
     * 不依赖 elevation/outline，列表与网格里都不会被父容器裁剪出硬边。
     */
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

    /**
     * 分组卡片容器（v2.0.0「我的」式分组）：surface 卡面 + 大圆角，子行自带透明波纹即可。
     * clipToOutline 让首/末行波纹不溢出圆角（背景 drawable 提供 outline）。
     */
    public static LinearLayout groupCard(Context ctx) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardBg(ctx, Design.surface));
        try {
            card.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
            card.setClipToOutline(true);
        } catch (Throwable ignored) {
            // 个别 ROM 上 outline 失败不影响卡面本身
        }
        return card;
    }

    /** 卡内行间分隔线：左缩进与行内文字对齐（SPACE_PAGE），不再整行通栏。 */
    public static View insetDivider(Context ctx) {
        View v = new View(ctx);
        v.setBackgroundColor(Design.divider);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Dimen.dp(ctx, 0.6f)));
        lp.leftMargin = Dimen.dp(ctx, Design.SPACE_PAGE);
        v.setLayoutParams(lp);
        return v;
    }

    /**
     * 现代胶囊开关（v2.0.0）：系统 Switch 只换着色——开态轨道品牌色、关态轨道次级面，
     * 滑块开态白、关态次级文字色；行为与回调与原生 Switch 完全一致。
     */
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

    /** 主按钮（品牌色填充、白字、胶囊全圆角）。 */
    public static TextView primaryButton(Context ctx, String label) {
        TextView b = text(ctx, label, Design.TEXT_BODY, 0xFFFFFFFF, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(pressBg(ctx, Design.accent, Design.RADIUS_PILL));
        b.setPadding(Dimen.dp(ctx, Design.BTN_PAD_H), Dimen.dp(ctx, Design.BTN_PAD_V),
                Dimen.dp(ctx, Design.BTN_PAD_H), Dimen.dp(ctx, Design.BTN_PAD_V));
        b.setClickable(true);
        return b;
    }

    /** 次按钮（浅底、主文字、胶囊全圆角）。 */
    public static TextView ghostButton(Context ctx, String label) {
        TextView b = text(ctx, label, Design.TEXT_BODY, Design.textPrimary, false);
        b.setGravity(Gravity.CENTER);
        b.setBackground(pressBg(ctx, Design.surfaceAlt, Design.RADIUS_PILL));
        b.setPadding(Dimen.dp(ctx, Design.BTN_PAD_H), Dimen.dp(ctx, Design.BTN_PAD_V),
                Dimen.dp(ctx, Design.BTN_PAD_H), Dimen.dp(ctx, Design.BTN_PAD_V));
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

    /** 空状态：线性图标插图 + 主文案 + 副文案，居中。 */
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
        inAppToast(ctx, msg, 1800, Toast.LENGTH_SHORT);
    }

    public static void toastLong(Context ctx, String msg) {
        inAppToast(ctx, msg, 3000, Toast.LENGTH_LONG);
    }

    private static final String IN_APP_TOAST_TAG = "widgets_in_app_toast";

    /**
     * App 内胶囊提示条：挂在 Activity 的 DecorView 底部中央，与当前主题反衬配色，
     * 同一 Activity 同时只保留一个（新提示替换旧的）。非 Activity 上下文或任何异常回退系统 Toast。
     */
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
            lp.bottomMargin = Dimen.dp(ctx, 96); // 避开玻璃底栏
            frame.addView(tip, lp);

            tip.setAlpha(0f);
            tip.setTranslationY(Dimen.dp(ctx, 12));
            tip.animate().alpha(1f).translationY(0f)
                    .setDuration(200).setInterpolator(new DecelerateInterpolator()).start();
            tip.postDelayed(() -> {
                // 宿主已销毁/提示条已分离时直接放弃移除动作，不对死窗口做动画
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

    // v2.0.1：原 divider()（通栏全宽线）全仓零调用已删除——卡内分隔线
    // 统一用 insetDivider（缩进口径），弹窗内见 GlassDialog.dividerView
}
