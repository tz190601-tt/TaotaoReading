package com.taotao.wanxiang.glass;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.widget.FrameLayout;

public class GlassPanelView extends FrameLayout {

    private View captureView;
    private LiquidHighlightView highlightView;
    private final View tintView;
    private final GradientDrawable tintDrawable = new GradientDrawable();
    private float cornerRadiusPx;

    private View backingView;
    private final GradientDrawable backingDrawable = new GradientDrawable();
    private int fallbackBackingColor = 0xF0FFFFFF;
    private boolean captureProven;
    private boolean snapshotRequested;
    private Bitmap snapshotBitmap;
    private Drawable borderOverlay;
    private boolean darkMode;

    private static final float PANEL_BLUR_RADIUS_DP = GlassHelper.DIALOG_BLUR_RADIUS_DP;

    public GlassPanelView(Context context) {
        super(context);
        float d = context.getResources().getDisplayMetrics().density;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            LiquidGlassView liquid = new LiquidGlassView(context);
            liquid.setBlurRadiusPx(PANEL_BLUR_RADIUS_DP * d);
            captureView = liquid;
            highlightView = new LiquidHighlightView(context);
            addView(liquid, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            addView(highlightView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            BlurCaptureView blur = new BlurCaptureView(context);
            blur.setBlurRadiusPx(PANEL_BLUR_RADIUS_DP * d);
            captureView = blur;
            addView(captureView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }
        if (captureView != null) {

            backingView = new View(context);
            backingDrawable.setColor(fallbackBackingColor);
            backingView.setBackground(backingDrawable);
            backingView.setClickable(false);
            backingView.setFocusable(false);
            addView(backingView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }
        tintView = new View(context);
        tintView.setBackground(tintDrawable);
        tintView.setClickable(false);
        tintView.setFocusable(false);
        addView(tintView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        setClickable(true);

        setElevation(8f * d);
        borderOverlay = GlassHelper.glassBorderOverlay(0f);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), cornerRadiusPx);
            }
        });

        setClipToOutline(true);
    }

    public boolean hasGlassCapture() {
        return captureView != null;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        View content = null;
        for (int i = getChildCount() - 1; i >= 0; i--) {
            View ch = getChildAt(i);
            if (ch != captureView && ch != highlightView && ch != tintView && ch != backingView) {
                content = ch;
                break;
            }
        }
        if (content == null) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            return;
        }
        measureChildWithMargins(content, widthMeasureSpec, 0, heightMeasureSpec, 0);
        int w = resolveSize(content.getMeasuredWidth()
                + getPaddingLeft() + getPaddingRight(), widthMeasureSpec);
        int h = resolveSize(content.getMeasuredHeight()
                + getPaddingTop() + getPaddingBottom(), heightMeasureSpec);
        setMeasuredDimension(w, h);
        int innerW = MeasureSpec.makeMeasureSpec(
                Math.max(0, w - getPaddingLeft() - getPaddingRight()), MeasureSpec.EXACTLY);
        int innerH = MeasureSpec.makeMeasureSpec(
                Math.max(0, h - getPaddingTop() - getPaddingBottom()), MeasureSpec.EXACTLY);
        if (captureView != null) captureView.measure(innerW, innerH);
        if (highlightView != null) highlightView.measure(innerW, innerH);
        if (backingView != null) backingView.measure(innerW, innerH);
        tintView.measure(innerW, innerH);
    }

    public void setDarkMode(boolean dark) {
        if (darkMode == dark) return;
        darkMode = dark;
        if (highlightView != null) {
            highlightView.setDarkMode(dark);
        }
        borderOverlay = GlassHelper.glassBorderOverlay(cornerRadiusPx, dark);
        invalidate();
    }

    public void setBackdropSource(View source) {
        if (captureView instanceof LiquidGlassView) {
            ((LiquidGlassView) captureView).setBackdropSource(source);
        } else if (captureView instanceof BlurCaptureView) {
            ((BlurCaptureView) captureView).setBackdropSource(source);
        }
    }

    public void setCornerRadiusPx(float radiusPx) {
        if (radiusPx == cornerRadiusPx) return;
        this.cornerRadiusPx = radiusPx;
        tintDrawable.setCornerRadius(radiusPx);
        backingDrawable.setCornerRadius(radiusPx);
        borderOverlay = GlassHelper.glassBorderOverlay(radiusPx, darkMode);
        if (captureView instanceof LiquidGlassView) {
            ((LiquidGlassView) captureView).setCornerRadiusPx(radiusPx);
        } else if (captureView instanceof BlurCaptureView) {
            ((BlurCaptureView) captureView).setCornerRadiusPx(radiusPx);
        }
        if (highlightView != null) {
            highlightView.setCornerRadiusPx(radiusPx);
        }
        invalidateOutline();
        invalidate();
    }

    public void setTint(int color, int strokeColor, float strokeWidthPx) {
        tintDrawable.setColor(color);
        if (strokeWidthPx > 0) {
            tintDrawable.setStroke(Math.max(1, Math.round(strokeWidthPx)), strokeColor);
        }
        tintView.invalidate();
    }

    public void setFallbackBacking(int color) {
        this.fallbackBackingColor = color;
        applyBackingState();
    }

    public boolean isCaptureProven() {
        return captureProven;
    }

    public boolean isSnapshotMode() {
        return snapshotBitmap != null;
    }

    private void applyBackingState() {
        if (backingView == null) return;
        backingDrawable.setColor(captureProven ? 0x00000000 : fallbackBackingColor);
        backingView.invalidate();
    }

    public void requestWindowSnapshot(final Window window) {
        if (captureView == null || snapshotRequested || window == null
                || window.getDecorView() == null) {
            return;
        }
        snapshotRequested = true;
        final View decor = window.getDecorView();
        int w = decor.getWidth();
        int h = decor.getHeight();
        if (w <= 0 || h <= 0) {

            captureProven = true;
            applyBackingState();
            return;
        }
        final Bitmap bmp;
        try {
            bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        } catch (Throwable t) {
            captureProven = true;
            applyBackingState();
            return;
        }
        try {
            PixelCopy.request(window, bmp, new PixelCopy.OnPixelCopyFinishedListener() {
                @Override
                public void onPixelCopyFinished(int copyResult) {

                    android.util.Log.d("GlassPanelView", "snapshot result=" + copyResult
                            + " hasContent=" + (copyResult == PixelCopy.SUCCESS
                                    && bitmapHasContent(bmp)));
                    if (copyResult == PixelCopy.SUCCESS && bitmapHasContent(bmp)) {
                        snapshotBitmap = bmp;
                        if (captureView instanceof LiquidGlassView) {
                            ((LiquidGlassView) captureView).setBackdropBitmap(bmp);
                        } else if (captureView instanceof BlurCaptureView) {
                            ((BlurCaptureView) captureView).setBackdropBitmap(bmp);
                        }
                        captureProven = true;
                    } else if (copyResult == PixelCopy.SUCCESS) {

                        try { bmp.recycle(); } catch (Throwable ignored) {}
                    } else {

                        try { bmp.recycle(); } catch (Throwable ignored) {}
                        captureProven = true;
                    }
                    applyBackingState();
                    invalidate();
                }
            }, new Handler(Looper.getMainLooper()));
        } catch (Throwable t) {
            captureProven = true;
            applyBackingState();
        }
    }

    static boolean bitmapHasContent(Bitmap bmp) {
        if (bmp == null || bmp.getWidth() <= 0 || bmp.getHeight() <= 0) return false;
        int stepX = Math.max(1, bmp.getWidth() / 48);
        int stepY = Math.max(1, bmp.getHeight() / 48);
        int total = 0;
        int opaque = 0;
        for (int y = stepY / 2; y < bmp.getHeight(); y += stepY) {
            for (int x = stepX / 2; x < bmp.getWidth(); x += stepX) {
                total++;
                if (android.graphics.Color.alpha(bmp.getPixel(x, y)) > 10) opaque++;
            }
        }
        return total > 0 && opaque * 2 > total;
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);

        if (borderOverlay != null && getWidth() > 0 && getHeight() > 0) {
            borderOverlay.setBounds(0, 0, getWidth(), getHeight());
            borderOverlay.draw(canvas);
        }
    }

    private static final class BlurCaptureView extends View {
        private final int[] myLoc = new int[2];
        private final int[] srcLoc = new int[2];
        private View backdropSource;
        private Bitmap backdropBitmap;
        private float cornerRadiusPx;
        private float blurRadiusPx = -1f;
        private final Path clipPath = new Path();
        private boolean effectDirty = true;
        private ViewTreeObserver registeredObserver;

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

        BlurCaptureView(Context context) {
            super(context);
        }

        void setBackdropSource(View source) {
            this.backdropSource = source;
            invalidate();
        }

        void setBackdropBitmap(Bitmap bitmap) {
            this.backdropBitmap = bitmap;
            invalidate();
        }

        void setBlurRadiusPx(float radiusPx) {
            if (radiusPx == blurRadiusPx) return;
            this.blurRadiusPx = radiusPx;
            effectDirty = true;
            applyEffectIfNeeded();
            invalidate();
        }

        void setCornerRadiusPx(float radiusPx) {
            if (radiusPx == cornerRadiusPx) return;
            this.cornerRadiusPx = radiusPx;
            rebuildClipPath();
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
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                    || !effectDirty || getWidth() == 0 || getHeight() == 0) return;
            effectDirty = false;
            float d = getResources().getDisplayMetrics().density;
            float radius = blurRadiusPx > 0 ? blurRadiusPx : 20f * d;
            Api31Effects.apply(this, Api31Effects.blurChain(radius));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            applyEffectIfNeeded();
            if (getWidth() == 0) return;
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
}
