package com.taotao.reading.glass;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

/**
 * 弹窗玻璃面板（v2.2.1）：{@code GlassDialog} 浮层化后的卡面本体，与底栏
 * GlassTabBar / 阅读器 GlassBar 同一套液态玻璃语言：
 *
 * <ul>
 *   <li>API 33+：{@link LiquidGlassView}（背后内容直接重绘 → blur → AGSL
 *       lens 折射）+ {@link LiquidHighlightView} 边缘高光；</li>
 *   <li>API 31–32：同路线的直接重绘捕获 + RenderEffect 纯模糊
 *       （{@link Api31Effects}），无折射/高光，与 GlassBar 低版本回退
 *       「有糊无折射」的口径一致；</li>
 *   <li>API &lt; 31：无捕获层，只剩半透明 tint 卡面（与旧 Dialog 窗口在
 *       低版本无 FLAG_BLUR_BEHIND 时的外观一致）。</li>
 * </ul>
 *
 * <p>捕获层之上恒有一层 tint（颜色/alpha 由调用方按场景给定：玻璃生效时
 * 给最低可读衬底 alpha，不生效时给旧卡面 alpha），描边画在 tint 的
 * GradientDrawable 上。内容由调用方 addView 到 tint 之上。</p>
 *
 * <p>背景源（backdropSource）由调用方给宿主 Activity 的内容根 View；
 * 捕获走 View.draw 直接重绘，与 LiquidGlassView 同口径：源里的
 * SurfaceView（GL 卷页）不参与重绘，实际采到其下 ReaderView 的静态
 * 当前页，与 v2.2.0 结论一致。</p>
 */
public class GlassPanelView extends FrameLayout {

    private View captureView;            // LiquidGlassView(33+) / BlurCaptureView(31-32)
    private LiquidHighlightView highlightView; // 仅 33+
    private final View tintView;
    private final GradientDrawable tintDrawable = new GradientDrawable();
    private float cornerRadiusPx;

    /**
     * 面板捕获模糊半径（v2.2.2 视觉标杆校准 30dp，v2.2.3 加到 36dp）：
     * 比底栏/菜单栏的 20dp 更强。tint 已压到 0x08≈3%
     * （{@link GlassHelper#DIALOG_MIN_BACKING_ALPHA}），弹窗文字的对比
     * 度主要靠这层强模糊把背后内容糊成平缓色面来保证；模糊越强、背
     * 后颜色越成片透出，越接近 HyperOS 播放卡「彩色雾」的观感。33+
     * 的 lens 折射链与 31–32 的纯模糊链共用同一取值。折射参数
     * （24dp/20dp，LiquidGlassView 定版）不动：折射只作用于边缘带，
     * 加大只会让面板边缘的文字/图标采样变形更明显，与「透出背景色」
     * 无关。
     */
    private static final float PANEL_BLUR_RADIUS_DP = 36f;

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
        tintView = new View(context);
        tintView.setBackground(tintDrawable);
        tintView.setClickable(false);
        tintView.setFocusable(false);
        addView(tintView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        setClickable(true); // 面板本体吞掉点按，避免穿透到遮罩被当作点外部取消
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), cornerRadiusPx);
            }
        });
        // v2.2.2：必须开 outline 裁剪（与 GlassBar / Widgets.card 的既有
        // 口径一致，v2.2.1 漏了这一行）。捕获层的 RenderEffect 模糊输出
        // 会向 View 边界外溢出约一个模糊半径，未裁剪时在面板四周形成
        // 一圈比面板更大、圆角半径也更大的重影轮廓（真机实证：白卡外
        // 套一圈大圆角灰框、四角最明显、左上角接缝带黑点——溢出的折射
        // 采样在角部采到深色内容）。裁剪后玻璃层/高光层/tint/内容共用
        // 同一轮廓边界，像素级对齐。
        setClipToOutline(true);
    }

    /** 是否有真实玻璃捕获层（31+）；false 时调用方应给全 alpha 的 tint。 */
    public boolean hasGlassCapture() {
        return captureView != null;
    }

    /**
     * 尺寸由内容子 View（调用方加的卡片）决定，玻璃层不参与定尺寸：
     * 捕获/高光/tint 三层都是 MATCH_PARENT，若走 FrameLayout 默认测量，
     * 它们会把 WRAP_CONTENT 的面板反向撑满父容器（v2.2.1 首版实测：
     * 面板被撑成整屏高、卡片贴顶、点遮罩被面板吞掉关不掉）。故先量
     * 内容定下面板尺寸，再把三层按面板内尺寸精确量。
     */
    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        View content = null;
        for (int i = getChildCount() - 1; i >= 0; i--) {
            View ch = getChildAt(i);
            if (ch != captureView && ch != highlightView && ch != tintView) {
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
        tintView.measure(innerW, innerH);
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

    /** tint 颜色（含 alpha）与描边；描边宽 ≤0 时不画描边。 */
    public void setTint(int color, int strokeColor, float strokeWidthPx) {
        tintDrawable.setColor(color);
        if (strokeWidthPx > 0) {
            tintDrawable.setStroke(Math.max(1, Math.round(strokeWidthPx)), strokeColor);
        }
        tintView.invalidate();
    }

    /**
     * API 31–32 的模糊捕获层：与 LiquidGlassView 同构（根视图 onPreDraw
     * 跟随刷新 + 按窗口坐标差平移后 source.draw），效果链只有
     * RenderEffect 模糊、无 AGSL 折射（低版本无 RuntimeShader）。
     */
    private static final class BlurCaptureView extends View {
        private View backdropSource;
        private float cornerRadiusPx;
        private float blurRadiusPx = -1f; // -1 = 未覆盖，apply 时用默认 20dp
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

        /** 覆盖模糊半径（与 LiquidGlassView.setBlurRadiusPx 同语义）。 */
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
            if (!effectDirty || getWidth() == 0 || getHeight() == 0) return;
            effectDirty = false;
            float d = getResources().getDisplayMetrics().density;
            float radius = blurRadiusPx > 0 ? blurRadiusPx : 20f * d;
            Api31Effects.apply(this, Api31Effects.blurChain(radius));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            applyEffectIfNeeded();
            View source = backdropSource;
            if (source == null || source.getWidth() == 0 || getWidth() == 0) return;
            int save = canvas.save();
            if (!clipPath.isEmpty()) {
                canvas.clipPath(clipPath);
            }
            int[] myLoc = new int[2];
            int[] srcLoc = new int[2];
            getLocationInWindow(myLoc);
            source.getLocationInWindow(srcLoc);
            canvas.translate(srcLoc[0] - myLoc[0], srcLoc[1] - myLoc[1]);
            source.draw(canvas);
            canvas.restoreToCount(save);
        }
    }
}
