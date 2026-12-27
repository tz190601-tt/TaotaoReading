package com.taotao.wanxiang.glass;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.os.Build;
import android.view.View;
import android.view.ViewTreeObserver;

public class LiquidGlassView extends View {
    private final int[] myLoc = new int[2];
    private final int[] srcLoc = new int[2];

    private View backdropSource;

    private android.graphics.Bitmap backdropBitmap;
    private float cornerRadiusPx;
    private float blurRadiusPx;
    private final float refractionHeightPx;
    private final float refractionAmountPx;
    private boolean effectDirty = true;
    private final Path clipPath = new Path();

    private final ViewTreeObserver.OnPreDrawListener preDrawListener =
            new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {

                    if (isShown() && backdropSource != null && backdropSource.isShown()) {
                        invalidate();
                    }
                    return true;
                }
            };
    private ViewTreeObserver registeredObserver;

    public LiquidGlassView(Context context) {
        super(context);
        float d = context.getResources().getDisplayMetrics().density;

        blurRadiusPx = 20f * d;
        refractionHeightPx = 24f * d;
        refractionAmountPx = 20f * d;
    }

    public void setBackdropSource(View source) {
        this.backdropSource = source;
        invalidate();
    }

    public void setBackdropBitmap(android.graphics.Bitmap bitmap) {
        this.backdropBitmap = bitmap;
        invalidate();
    }

    public boolean isBitmapMode() {
        return backdropBitmap != null;
    }

    public void setBlurRadiusPx(float radiusPx) {
        if (radiusPx == blurRadiusPx) {
            return;
        }
        this.blurRadiusPx = radiusPx;
        effectDirty = true;
        applyEffectIfNeeded();
        invalidate();
    }

    public void setCornerRadiusPx(float radiusPx) {
        if (radiusPx == cornerRadiusPx) {
            return;
        }
        this.cornerRadiusPx = radiusPx;
        effectDirty = true;
        rebuildClipPath();
        applyEffectIfNeeded();
        invalidate();
    }

    public boolean isLiquidEffective() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU;
    }

    public void refreshBackdrop() {
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        effectDirty = true;
        applyEffectIfNeeded();
        ViewTreeObserver obs = getViewTreeObserver();
        if (obs.isAlive() && obs != registeredObserver) {
            obs.addOnPreDrawListener(preDrawListener);
            registeredObserver = obs;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (registeredObserver != null && registeredObserver.isAlive()) {
            registeredObserver.removeOnPreDrawListener(preDrawListener);
        }
        registeredObserver = null;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        effectDirty = true;
        rebuildClipPath();
        applyEffectIfNeeded();
    }

    private void rebuildClipPath() {
        clipPath.reset();
        if (getWidth() > 0 && getHeight() > 0) {
            clipPath.addRoundRect(0, 0, getWidth(), getHeight(),
                    cornerRadiusPx, cornerRadiusPx, Path.Direction.CW);
        }
    }

    private void applyEffectIfNeeded() {
        if (!effectDirty || getWidth() == 0 || getHeight() == 0) {
            return;
        }
        effectDirty = false;
        if (!isLiquidEffective()) {
            return;
        }
        Api31Effects.apply(this, Api33Effects.lensChain(
                blurRadiusPx, getWidth(), getHeight(), cornerRadiusPx,
                refractionHeightPx, refractionAmountPx));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        applyEffectIfNeeded();
        if (getWidth() == 0) {
            return;
        }
        int save = canvas.save();
        if (!clipPath.isEmpty()) {
            canvas.clipPath(clipPath);
        }
        getLocationInWindow(myLoc);
        if (backdropBitmap != null) {

            canvas.translate(-myLoc[0], -myLoc[1]);
            canvas.drawBitmap(backdropBitmap, 0f, 0f, null);
            canvas.restoreToCount(save);
            return;
        }
        View source = backdropSource;
        if (source == null || source.getWidth() == 0) {
            canvas.restoreToCount(save);
            return;
        }
        source.getLocationInWindow(srcLoc);
        canvas.translate(srcLoc[0] - myLoc[0], srcLoc[1] - myLoc[1]);
        source.draw(canvas);
        canvas.restoreToCount(save);
    }
}
