package com.taotao.wanxiang.glass;

import android.app.Activity;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;

import com.taotao.wanxiang.glass.blur.BlurController;
import com.taotao.wanxiang.glass.blur.BlurTarget;
import com.taotao.wanxiang.glass.blur.BlurView;
import com.taotao.wanxiang.glass.blur.BlurViewFacade;

public final class GlassHelper {

    public static final float BLUR_RADIUS = 20f;

    public static final int TINT_LIGHT = 0x66FAFAFA;

    public static final int TINT_DARK = 0x73121212;

    public static final int GLASS_TINT_ALPHA = 0;

    public static final int READER_BAR_MIN_BACKING_ALPHA = 0xA6;

    public static final int DIALOG_MIN_BACKING_ALPHA = 0x08;

    public static final int DIALOG_DARK_BACKING_ALPHA = 0x33;

    public static final int DIALOG_DARK_BACKING_BASE = 0x172030;

    public static final float DIALOG_BLUR_RADIUS_DP = 36f;

    public static final float DIALOG_CORNER_RADIUS_DP = 24f;

    public static int dialogBackingColor(boolean darkMode) {
        if (darkMode) {
            return Color.argb(DIALOG_DARK_BACKING_ALPHA,
                    Color.red(DIALOG_DARK_BACKING_BASE),
                    Color.green(DIALOG_DARK_BACKING_BASE),
                    Color.blue(DIALOG_DARK_BACKING_BASE));
        }
        return Color.argb(DIALOG_MIN_BACKING_ALPHA,
                Color.red(TINT_LIGHT), Color.green(TINT_LIGHT), Color.blue(TINT_LIGHT));
    }

    public static void applyGlassTextShadow(android.widget.TextView t, boolean darkMode) {
        if (t == null) {
            return;
        }
        float d = t.getResources().getDisplayMetrics().density;
        t.setShadowLayer(2f * d, 0f, 1f * d, darkMode ? 0xCC000000 : 0xCCFFFFFF);
    }

    public static int readerBarBackingColor(boolean darkMode) {
        int base = darkMode ? TINT_DARK : TINT_LIGHT;
        return Color.argb(READER_BAR_MIN_BACKING_ALPHA,
                Color.red(base), Color.green(base), Color.blue(base));
    }

    public static boolean liquidSupported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU;
    }

    public static int withGlassAlpha(int color) {
        return Color.argb(GLASS_TINT_ALPHA,
                Color.red(color), Color.green(color), Color.blue(color));
    }

    public static final float BORDER_WIDTH_DP = 0.7f;

    public static int customTint = 0;

    public static int tabSelectedColor = 0;

    public static int tabUnselectedColor = 0;

    public static int tabIndicatorTint = 0;

    private GlassHelper() {
    }

    public static int overlayColor(boolean darkMode) {
        return withGlassAlpha(customTint != 0 ? customTint : (darkMode ? TINT_DARK : TINT_LIGHT));
    }

    public static BlurViewFacade setupBlur(BlurView blurView, BlurTarget target,
                                           boolean darkMode, boolean blurEnabled) {
        if (blurView == null) {
            return null;
        }
        try {
            int overlay = overlayColor(darkMode);
            BlurViewFacade facade;
            if (target != null) {

                float scaleFactor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        ? 2f : BlurController.DEFAULT_SCALE_FACTOR;
                facade = blurView.setupWith(target, scaleFactor, true);
            } else {

                facade = blurView.setOverlayColor(overlay);
            }
            if (facade == null) {
                return null;
            }
            facade.setFrameClearDrawable(resolveFrameClearDrawable(blurView));
            facade.setOverlayColor(overlay);
            facade.setBlurRadius(BLUR_RADIUS);
            facade.setBlurEnabled(blurEnabled);
            return facade;
        } catch (Throwable t) {

            return null;
        }
    }

    private static Drawable resolveFrameClearDrawable(BlurView blurView) {
        try {
            Context ctx = blurView.getContext();
            if (ctx instanceof Activity) {
                Activity activity = (Activity) ctx;
                if (activity.getWindow() != null
                        && activity.getWindow().getDecorView() != null) {
                    Drawable bg = activity.getWindow().getDecorView().getBackground();
                    if (bg != null) {
                        return bg;
                    }
                }
            }
        } catch (Throwable ignored) {

        }
        return new ColorDrawable(Color.TRANSPARENT);
    }

    public static Drawable glassBackground(boolean darkMode, float cornerRadiusPx) {
        return new GlassDrawable(darkMode, cornerRadiusPx, false);
    }

    public static Drawable glassBorderOverlay(float radiusPx) {
        return glassBorderOverlay(radiusPx, false);
    }

    public static Drawable glassBorderOverlay(float radiusPx, boolean darkMode) {
        return new GlassDrawable(darkMode, radiusPx, true);
    }

    static float systemDp(float dp) {
        return dp * Resources.getSystem().getDisplayMetrics().density;
    }

    public static int dp(Context context, float dp) {
        if (context == null) {
            return Math.round(systemDp(dp));
        }
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    private static final class GlassDrawable extends Drawable {

        private static final int BORDER_TOP = 0x8CFFFFFF;
        private static final int BORDER_MID = 0x2EFFFFFF;
        private static final int BORDER_BOTTOM = 0x14FFFFFF;

        private static final int BORDER_TOP_DARK = 0x59FFFFFF;
        private static final int BORDER_MID_DARK = 0x1FFFFFFF;
        private static final int BORDER_BOTTOM_DARK = 0x0DFFFFFF;

        private static final int HIGHLIGHT_TOP = 0x38FFFFFF;
        private static final int HIGHLIGHT_TOP_DARK = 0x14FFFFFF;
        private static final int HIGHLIGHT_BOTTOM = 0x00FFFFFF;

        private final boolean darkMode;
        private final boolean borderOnly;
        private float cornerRadiusPx;

        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path clipPath = new Path();

        private int shaderTop = Integer.MIN_VALUE;
        private int shaderHeight = -1;

        GlassDrawable(boolean darkMode, float cornerRadiusPx, boolean borderOnly) {
            this.darkMode = darkMode;
            this.borderOnly = borderOnly;
            this.cornerRadiusPx = Math.max(0f, cornerRadiusPx);
            fillPaint.setStyle(Paint.Style.FILL);

            fillPaint.setColor(overlayColor(darkMode));
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(Math.max(1f, systemDp(BORDER_WIDTH_DP)));
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            int w = bounds.width();
            int h = bounds.height();
            if (w <= 0 || h <= 0) {
                return;
            }
            ensureShaders(bounds.top, h);
            rect.set(bounds);

            int save = canvas.save();
            clipPath.reset();
            clipPath.addRoundRect(rect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW);
            canvas.clipPath(clipPath);

            if (!borderOnly) {
                canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, fillPaint);
            }

            float highlightBottom = bounds.top + h * 0.45f;
            canvas.drawRect(bounds.left, bounds.top, bounds.right, highlightBottom, highlightPaint);
            canvas.restoreToCount(save);

            float half = borderPaint.getStrokeWidth() / 2f;
            RectF strokeRect = new RectF(bounds.left + half, bounds.top + half,
                    bounds.right - half, bounds.bottom - half);
            float r = Math.max(0f, cornerRadiusPx - half);
            canvas.drawRoundRect(strokeRect, r, r, borderPaint);
        }

        private void ensureShaders(int top, int height) {
            if (top == shaderTop && height == shaderHeight) {
                return;
            }
            shaderTop = top;
            shaderHeight = height;
            highlightPaint.setShader(new LinearGradient(
                    0f, top, 0f, top + height * 0.45f,
                    darkMode ? HIGHLIGHT_TOP_DARK : HIGHLIGHT_TOP,
                    HIGHLIGHT_BOTTOM, Shader.TileMode.CLAMP));
            borderPaint.setShader(new LinearGradient(
                    0f, top, 0f, top + height,
                    darkMode
                            ? new int[]{BORDER_TOP_DARK, BORDER_MID_DARK, BORDER_BOTTOM_DARK}
                            : new int[]{BORDER_TOP, BORDER_MID, BORDER_BOTTOM},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        }

        @Override
        public void setAlpha(int alpha) {
            fillPaint.setAlpha(alpha);
            highlightPaint.setAlpha(alpha);
            borderPaint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            fillPaint.setColorFilter(colorFilter);
            highlightPaint.setColorFilter(colorFilter);
            borderPaint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Deprecated
        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            super.onBoundsChange(bounds);
            shaderTop = Integer.MIN_VALUE;
            shaderHeight = -1;
        }
    }
}
