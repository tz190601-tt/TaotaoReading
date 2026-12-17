package com.taotao.wanxiang.glass;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewOutlineProvider;

import com.taotao.wanxiang.glass.blur.BlurTarget;
import com.taotao.wanxiang.glass.blur.BlurView;
import com.taotao.wanxiang.glass.blur.BlurViewFacade;

public class GlassBar extends BlurView {

    private boolean darkMode;
    private boolean materialBlur = true;
    private boolean setupDone;
    private float cornerRadiusPx;
    private BlurViewFacade facade;
    private Drawable borderOverlay;

    private LiquidGlassView liquidView;
    private LiquidHighlightView highlightView;
    private boolean liquidActive;

    private boolean readerBacking;
    private boolean dialogRecipe;
    private View backingView;
    private GradientDrawable backingDrawable;

    public static GlassBar createReaderBar(Context context, BlurTarget target, boolean dark) {
        GlassBar bar = new GlassBar(context);
        bar.dialogRecipe = true;

        bar.setCornerRadius(GlassHelper.dp(context, GlassHelper.DIALOG_CORNER_RADIUS_DP));
        try {
            bar.setup(target, dark, true);
        } catch (Exception ignored) {

        }
        bar.setReaderBackingEnabled(true);
        return bar;
    }

    public boolean isDialogRecipe() {
        return dialogRecipe;
    }

    public GlassBar(Context context) {
        super(context);

        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), cornerRadiusPx);
            }
        });
        setClipToOutline(true);
        borderOverlay = GlassHelper.glassBorderOverlay(0f);
    }

    public void setup(BlurTarget target, boolean dark, boolean blur) {
        this.darkMode = dark;
        this.materialBlur = blur;
        this.setupDone = true;
        borderOverlay = GlassHelper.glassBorderOverlay(cornerRadiusPx, dark);
        facade = GlassHelper.setupBlur(this, target, dark, blur);
        if (dialogRecipe && blur && facade != null) {
            try {

                facade.setBlurRadius(GlassHelper.DIALOG_BLUR_RADIUS_DP);
            } catch (Throwable ignored) {

            }
        }
        updateLiquid(target);
        applyMaterial();
    }

    private void updateLiquid(BlurTarget target) {
        boolean want = materialBlur && target != null && GlassHelper.liquidSupported();
        if (want) {
            if (liquidView == null) {
                liquidView = new LiquidGlassView(getContext());
                highlightView = new LiquidHighlightView(getContext());
                addView(liquidView, 0, new LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
                addView(highlightView, 1, new LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            }
            liquidView.setBackdropSource(target);
            liquidView.setCornerRadiusPx(cornerRadiusPx);
            if (dialogRecipe) {

                liquidView.setBlurRadiusPx(
                        GlassHelper.DIALOG_BLUR_RADIUS_DP * getContext()
                                .getResources().getDisplayMetrics().density);
            }
            highlightView.setDarkMode(darkMode);
            highlightView.setCornerRadiusPx(cornerRadiusPx);
            liquidView.setVisibility(VISIBLE);
            highlightView.setVisibility(VISIBLE);
            liquidActive = true;
            if (facade != null) {
                try {
                    facade.setBlurEnabled(false);
                    facade.setOverlayColor(0x00000000);
                } catch (Throwable ignored) {

                }
            }
        } else {
            liquidActive = false;
            if (liquidView != null) {
                liquidView.setVisibility(GONE);
                highlightView.setVisibility(GONE);
            }
        }

        ensureBacking();
    }

    public boolean isLiquidActive() {
        return liquidActive;
    }

    public void setReaderBackingEnabled(boolean enabled) {
        readerBacking = enabled;
        if (setupDone) {
            ensureBacking();
            invalidate();
        }
    }

    public boolean isReaderBackingEnabled() {
        return readerBacking;
    }

    private void ensureBacking() {
        if (!readerBacking) {
            if (backingView != null && backingView.getParent() == this) {
                removeView(backingView);
            }
            return;
        }
        if (backingView == null) {
            backingDrawable = new GradientDrawable();
            backingView = new View(getContext());
            backingView.setClickable(false);
            backingView.setFocusable(false);
            backingView.setBackground(backingDrawable);
        }

        backingDrawable.setColor(dialogRecipe && materialBlur
                ? GlassHelper.dialogBackingColor(darkMode)
                : GlassHelper.readerBarBackingColor(darkMode));
        backingDrawable.setCornerRadius(cornerRadiusPx);
        int idx = liquidActive ? 2 : 0;
        if (backingView.getParent() != this) {
            addView(backingView, Math.min(idx, getChildCount()),
                    new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        } else if (indexOfChild(backingView) != idx) {
            removeView(backingView);
            addView(backingView, Math.min(idx, getChildCount()),
                    new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }
    }

    public void setCornerRadius(float px) {
        float r = Math.max(0f, px);
        if (r == cornerRadiusPx) {
            return;
        }
        cornerRadiusPx = r;
        borderOverlay = GlassHelper.glassBorderOverlay(r, darkMode);
        if (liquidView != null) {
            liquidView.setCornerRadiusPx(r);
            highlightView.setCornerRadiusPx(r);
        }
        invalidateOutline();
        applyMaterial();
        invalidate();
    }

    public float getCornerRadius() {
        return cornerRadiusPx;
    }

    public void setDarkMode(boolean dark) {
        if (darkMode == dark && setupDone) {

            applyMaterial();
            invalidate();
            return;
        }
        darkMode = dark;
        if (highlightView != null) {
            highlightView.setDarkMode(dark);
        }
        borderOverlay = GlassHelper.glassBorderOverlay(cornerRadiusPx, dark);
        if (facade != null) {
            try {
                facade.setOverlayColor(GlassHelper.overlayColor(dark));
            } catch (Throwable ignored) {

            }
        } else if (setupDone) {
            try {
                setOverlayColor(GlassHelper.overlayColor(dark));
            } catch (Throwable ignored) {

            }
        }
        applyMaterial();
        invalidate();
    }

    public boolean isMaterialBlur() {
        return materialBlur;
    }

    private void applyMaterial() {
        if (!setupDone) {
            return;
        }
        if (materialBlur) {
            setBackground(null);
        } else {
            setBackground(GlassHelper.glassBackground(darkMode, cornerRadiusPx));
        }
        if (facade != null) {
            try {

                facade.setBlurEnabled(materialBlur && !liquidActive);
                if (liquidActive) {
                    facade.setOverlayColor(0x00000000);
                }
            } catch (Throwable ignored) {

            }
        }

        ensureBacking();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int contentCount = 0;
        int maxW = 0, maxH = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View ch = getChildAt(i);
            if (ch == liquidView || ch == highlightView || ch == backingView) {
                continue;
            }
            if (ch.getVisibility() == GONE) {
                continue;
            }
            measureChildWithMargins(ch, widthMeasureSpec, 0, heightMeasureSpec, 0);
            contentCount++;
            maxW = Math.max(maxW, ch.getMeasuredWidth());
            maxH = Math.max(maxH, ch.getMeasuredHeight());
        }
        if (contentCount == 0) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            return;
        }
        int w = resolveSize(maxW + getPaddingLeft() + getPaddingRight(), widthMeasureSpec);
        int h = resolveSize(maxH + getPaddingTop() + getPaddingBottom(), heightMeasureSpec);
        setMeasuredDimension(w, h);
        int innerW = MeasureSpec.makeMeasureSpec(
                Math.max(0, w - getPaddingLeft() - getPaddingRight()), MeasureSpec.EXACTLY);
        int innerH = MeasureSpec.makeMeasureSpec(
                Math.max(0, h - getPaddingTop() - getPaddingBottom()), MeasureSpec.EXACTLY);
        if (liquidView != null) liquidView.measure(innerW, innerH);
        if (highlightView != null) highlightView.measure(innerW, innerH);
        if (backingView != null) backingView.measure(innerW, innerH);
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);

        if (changedView == this && setupDone && materialBlur) {
            try {
                setBlurAutoUpdate(visibility == VISIBLE);
            } catch (Throwable ignored) {

            }
        }
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);

        if (borderOverlay != null && getWidth() > 0 && getHeight() > 0) {
            borderOverlay.setBounds(0, 0, getWidth(), getHeight());
            borderOverlay.draw(canvas);
        }
    }
}
