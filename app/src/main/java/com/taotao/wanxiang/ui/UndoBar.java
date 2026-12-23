package com.taotao.wanxiang.ui;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.taotao.wanxiang.util.Dimen;

public final class UndoBar {

    private static final String TAG = "undo_bar";
    private static final long STAY_MS = 6000;
    private static Runnable pendingExpire;

    private UndoBar() {
    }

    public static void show(Context ctx, String message, Runnable onUndo,
                            Runnable onExpire) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            new Handler(Looper.getMainLooper()).post(
                    () -> show(ctx, message, onUndo, onExpire));
            return;
        }
        Activity activity = findActivity(ctx);
        if (activity == null || activity.isFinishing()) {
            if (onExpire != null) onExpire.run();
            return;
        }
        View decor = activity.getWindow().getDecorView();
        if (!(decor instanceof FrameLayout)) {
            if (onExpire != null) onExpire.run();
            return;
        }
        FrameLayout frame = (FrameLayout) decor;
        View old = frame.findViewWithTag(TAG);
        if (old != null) {
            old.animate().cancel();
            frame.removeView(old);
            Runnable pending = pendingExpire;
            pendingExpire = null;
            if (pending != null) pending.run();
        }
        LinearLayout bar = new LinearLayout(ctx);
        bar.setTag(TAG);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(Widgets.roundedBg(
                Design.dark ? 0xF2EDF2F7 : 0xF216202E, Design.RADIUS_PILL, ctx));
        bar.setPadding(Dimen.dp(ctx, 16), Dimen.dp(ctx, 6),
                Dimen.dp(ctx, 8), Dimen.dp(ctx, 6));
        TextView label = Widgets.text(ctx, message, Design.TEXT_SUB,
                Design.dark ? 0xFF16202E : 0xFFEDF2F7, false);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setMaxWidth(Math.round(
                ctx.getResources().getDisplayMetrics().widthPixels * 0.62f));
        bar.addView(label);
        TextView undo = Widgets.text(ctx, "撤销", Design.TEXT_SUB,
                Design.accent, true);
        undo.setPadding(Dimen.dp(ctx, 14), Dimen.dp(ctx, 6),
                Dimen.dp(ctx, 10), Dimen.dp(ctx, 6));
        undo.setClickable(true);
        undo.setContentDescription("撤销删除");
        bar.addView(undo);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = Dimen.dp(ctx, 96);
        frame.addView(bar, lp);
        boolean[] settled = {false};
        Runnable[] expireRef = new Runnable[1];
        Runnable expire = () -> {
            if (settled[0]) return;
            settled[0] = true;
            if (pendingExpire == expireRef[0]) pendingExpire = null;
            if (bar.getParent() == frame) frame.removeView(bar);
            if (onExpire != null) onExpire.run();
        };
        expireRef[0] = expire;
        Runnable previous = pendingExpire;
        pendingExpire = expire;
        if (previous != null) previous.run();
        bar.addOnAttachStateChangeListener(
                new View.OnAttachStateChangeListener() {
                    @Override public void onViewAttachedToWindow(View v) {
                    }

                    @Override public void onViewDetachedFromWindow(View v) {
                        if (!settled[0]) expire.run();
                    }
                });
        undo.setOnClickListener(v -> {
            if (settled[0]) return;
            settled[0] = true;
            if (pendingExpire == expire) pendingExpire = null;
            bar.animate().cancel();
            if (bar.getParent() == frame) frame.removeView(bar);
            if (onUndo != null) onUndo.run();
        });
        bar.setAlpha(0f);
        bar.setTranslationY(Dimen.dp(ctx, 12));
        bar.animate().alpha(1f).translationY(0f).setDuration(200)
                .setInterpolator(new DecelerateInterpolator()).start();
        bar.postDelayed(() -> {
            if (!bar.isAttachedToWindow() || settled[0]) return;
            bar.animate().alpha(0f).setDuration(200)
                    .withEndAction(expire).start();
        }, STAY_MS);
    }

    private static Activity findActivity(Context ctx) {
        Context c = ctx;
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) return (Activity) c;
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }
}
