package com.taotao.reading.glass;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.os.Build;
import android.view.View;
import android.view.ViewTreeObserver;

/**
 * 液态玻璃采样层（v2.2.0）：把背后的内容 View 重绘到本 View 画布上，
 * 再由本 View 的 RenderEffect 链处理成玻璃质感：
 * API 33+ 为「模糊 → Kyant AGSL lens 折射」（{@link Api33Effects}），
 * 着色 tint 恒为 0（透明度拉满，见 {@link GlassHelper#GLASS_TINT_ALPHA}），
 * 高光由同级的 {@link LiquidHighlightView} 叠加，描边仍走既有
 * GlassHelper 渐变描边，三层语言与 BlurView 回退档保持一致。
 *
 * <p>仅在 API 33+ 实例化（宿主 GlassBar / GlassTabBar 负责判断），
 * API &lt; 33 的玻璃面继续用 BlurView 路径，本类不会被加载。
 * 背景捕获沿用 GlassSpike 已验证的直接重绘路线：按窗口坐标差平移后
 * 调 source.draw(canvas)。阅读器的 BlurTarget 内含 GLSurfaceView
 * （卷页层）时，SurfaceView 不参与 RenderNode 录制，实际采样到的是
 * 其下垫底的 ReaderView 静态当前页——与 v1.5.0 以来 BlurView 的
 * RenderNode 采样口径相同（GL 页图本就由 ReaderView 分页渲染）。</p>
 *
 * <p>刷新模型与 BlurView 的 PreDrawBlurController 同构：监听根视图
 * 的 onPreDraw，源内容在这一帧会重绘时顺带 invalidate 自己；没有
 * 其他重绘发生时不触发新帧，不自持动画循环。</p>
 */
public class LiquidGlassView extends View {

    private View backdropSource;
    // v2.3.13：位图快照模式（仅 GlassPanelView 弹窗用，菜单栏/底栏从不
    // 调用其 setter，行为零变化）。位图为整窗 PixelCopy 快照（窗口坐标
    // 系），onDraw 时按本 View 的窗口位置平移绘制对应区域，替代对整棵
    // 内容树 source.draw() 的实时重绘——阅读器内容树含 BlurTarget 的
    // RenderNode 二次录制与嵌套玻璃面，真机重绘捕获产出为空（见
    // GlassPanelView 类注释），快照由系统合成帧直出、不经重绘。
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
                    // 源或自身任一不可见时不刷新：隐藏的玻璃条不该有采样开销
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
        // 模糊半径与 BlurView 定版观感对齐（GlassHelper.BLUR_RADIUS=20dp 量级）
        blurRadiusPx = 20f * d;
        refractionHeightPx = 24f * d;
        refractionAmountPx = 20f * d;
    }

    public void setBackdropSource(View source) {
        this.backdropSource = source;
        invalidate();
    }

    /** v2.3.13：设置整窗快照位图（窗口坐标系）；非 null 时优先于 source 重绘。 */
    public void setBackdropBitmap(android.graphics.Bitmap bitmap) {
        this.backdropBitmap = bitmap;
        invalidate();
    }

    /** 当前是否处于位图快照模式（供验收/排查）。 */
    public boolean isBitmapMode() {
        return backdropBitmap != null;
    }

    /**
     * 覆盖模糊半径（v2.2.2）：默认 20dp 与底栏/菜单栏定版观感对齐；
     * 弹窗面板（GlassPanelView）按视觉标杆改用更强的 30dp——tint 压到
     * 极淡后，文字对比度主要靠模糊强度把背后内容糊平来保证。
     */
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

    /** 本机是否真的走 AGSL 折射（本类只在 API 33+ 被实例化，恒 true，保留语义接口）。 */
    public boolean isLiquidEffective() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU;
    }

    /** 宿主在内容变化时可主动要求重绘（pre-draw 监听之外的人工触发点）。 */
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
        int[] myLoc = new int[2];
        getLocationInWindow(myLoc);
        if (backdropBitmap != null) {
            // 快照位图是整窗坐标系：平移到本 View 的窗口位置对齐绘制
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
        int[] srcLoc = new int[2];
        source.getLocationInWindow(srcLoc);
        canvas.translate(srcLoc[0] - myLoc[0], srcLoc[1] - myLoc[1]);
        source.draw(canvas);
        canvas.restoreToCount(save);
    }
}
