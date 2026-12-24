package com.taotao.wanxiang.ui;

import android.animation.ValueAnimator;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import com.taotao.wanxiang.util.Dimen;

public final class GlassMotion {
    private GlassMotion() {}

    public static boolean enabled() {
        return android.os.Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled();
    }

    public static void enter(View view, int direction) {
        view.animate().cancel();
        boolean motion = enabled();
        view.setAlpha(motion ? 0f : 1f);
        view.setTranslationX(motion ? direction * Dimen.dp(view.getContext(), 12) : 0f);
        view.setScaleX(motion ? 0.985f : 1f);
        view.setScaleY(view.getScaleX());
        if (motion) view.animate().alpha(1f).translationX(0f).scaleX(1f).scaleY(1f)
                .setDuration(220).setInterpolator(new DecelerateInterpolator(1.6f)).start();
    }

    public static void tint(View view, int color) {
        int rgb = color & 0x00ffffff;
        GradientDrawable layer = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{rgb | (Design.dark ? 0x66000000 : 0x44000000),
                        Design.dark ? 0x0CFFFFFF : 0x18FFFFFF, rgb | 0x22000000});
        layer.setCornerRadius(Dimen.dp(view.getContext(), 24));
        layer.setStroke(Math.max(1, Dimen.dp(view.getContext(), 0.8f)),
                Design.dark ? 0x38FFFFFF : 0x9CFFFFFF);
        view.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(
                0x227FAACF), layer, null));
    }
}
