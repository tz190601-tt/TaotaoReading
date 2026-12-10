package com.taotao.reading.glass;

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
 *
 * <p>v2.3.13 全透明修复（tao 真机实证：阅读器内下载/朗读弹窗只剩文字
 * 浮着、没有卡面，菜单栏却正常）：本类此前没有任何独立兜底层——捕获
 * 层之上只有 0x08 tint + 1px 极淡描边，捕获一旦产出为空，面板区透出
 * 的就是 scrim 变暗后的页面，与面板外像素级一致、卡面边界消失。而阅
 * 读器内容树是全 App 最复杂的一棵（BlurTarget 的 RenderNode 在整树重
 * 绘时被二次录制、树内还嵌着两个自带 RenderEffect 的 GlassBar、仿真
 * 翻页的 GLSurfaceView 又不参与 draw），整树重绘捕获在真机上不可靠；
 * 菜单栏 GlassBar 不重绘整树（直接消费 BlurTarget 的 RenderNode）且
 * 恒有 backingView 衬底 + glassBorderOverlay 高光描边兜底，故不受影响。
 * 本版在组件层收敛三件事（配方常量 0x08/36dp/24dp 一律不动）：
 * <ol>
 *   <li>捕获改走整窗 PixelCopy 快照（系统合成帧直出，含 SurfaceView
 *       内容，不经整树重绘），快照像素经健康检查（非透明占比过半）
 *       才算「捕获已证实」，并切到捕获层的位图模式绘制；实时重绘保留
 *       为快照失败时的回退。</li>
 *   <li>新增与 GlassBar backingView 同构的独立兜底衬底层：捕获未证实
 *       前显示调用方给的兜底色（即无捕获档的旧卡面色），证实后透明、
 *       面板回到纯配方外观（捕获 + 高光 + 0x08 tint）。捕获失败的设备
 *       上弹窗退化为旧卡面而不是隐形。</li>
 *   <li>dispatchDraw 末尾叠加 GlassHelper.glassBorderOverlay（与
 *       GlassBar 同一高光+渐变描边）并给面板 elevation 投影——卡面
 *       边界不再单点依赖捕获成败。</li>
 * </ol>
 */
public class GlassPanelView extends FrameLayout {

    private View captureView;            // LiquidGlassView(33+) / BlurCaptureView(31-32)
    private LiquidHighlightView highlightView; // 仅 33+
    private final View tintView;
    private final GradientDrawable tintDrawable = new GradientDrawable();
    private float cornerRadiusPx;

    // v2.3.13 兜底衬底层（与 GlassBar.backingView 同构）：捕获层之上、
    // tint 之下。捕获未证实前显示 fallbackBackingColor（无捕获档旧卡面
    // 色），证实后置透明，面板回到纯配方外观。无捕获层（<31）时不建，
    // tint 本身即全 alpha 卡面。
    private View backingView;
    private final GradientDrawable backingDrawable = new GradientDrawable();
    private int fallbackBackingColor = 0xF0FFFFFF;
    private boolean captureProven;
    private boolean snapshotRequested;
    private Bitmap snapshotBitmap;
    private Drawable borderOverlay;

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
    // v2.3.10：取值收敛到 GlassHelper.DIALOG_BLUR_RADIUS_DP（弹窗配方唯一出处），数值不变（36dp）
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
            // v2.3.13：兜底衬底层（见字段注释）。初始即兜底色：弹窗进场
            // 动画 200ms 内快照健康检查通常已回，切换发生在淡入过程中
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
        setClickable(true); // 面板本体吞掉点按，避免穿透到遮罩被当作点外部取消
        // v2.3.13：面板投影——卡面边界多一重不依赖捕获的定义（outline
        // 已在下方给出圆角轮廓，elevation 据此投形）
        setElevation(8f * d);
        borderOverlay = GlassHelper.glassBorderOverlay(0f);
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
        borderOverlay = GlassHelper.glassBorderOverlay(radiusPx);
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
     * v2.3.13：兜底衬底色（捕获未证实前显示）——调用方传无捕获档的旧
     * 卡面色（含 alpha）。捕获证实后衬底自动透明，本色不再出现；无捕获
     * 层（&lt;31）时本方法无效果（tint 本身即旧卡面）。
     */
    public void setFallbackBacking(int color) {
        this.fallbackBackingColor = color;
        applyBackingState();
    }

    /** 捕获是否已被快照健康检查证实（供验收/排查）。 */
    public boolean isCaptureProven() {
        return captureProven;
    }

    /** 捕获层当前是否走整窗快照位图（供验收/排查）。 */
    public boolean isSnapshotMode() {
        return snapshotBitmap != null;
    }

    private void applyBackingState() {
        if (backingView == null) return;
        backingDrawable.setColor(captureProven ? 0x00000000 : fallbackBackingColor);
        backingView.invalidate();
    }

    /**
     * v2.3.13：请求整窗 PixelCopy 快照作为捕获源。须在弹窗浮层加入
     * DecorView 之前调用（GlassDialog.Handle.show 的装配顺序保证），
     * 快照取系统最近合成帧、不含弹窗自身。回调里先做像素健康检查：
     * 非透明采样占比过半才切位图模式并撤兜底衬底；快照为空（捕获链
     * 在该设备上产不出内容）则保留实时重绘源但兜底衬底不撤——弹窗退
     * 化为旧卡面而非隐形。PixelCopy 本身失败时回退到 v2.3.12 的实时
     * 重绘口径并视为已证实（不比旧版差）。
     */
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
            // 尺寸未定：不强求快照，走实时重绘旧口径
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
                    // 诊断日志：捕获健康度是本类故障（弹窗全透明）的关键
                    // 信号，留一行 logcat 便于真机/模拟器排查，不含用户数据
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
                        // 快照成功但像素为空：捕获链在该设备不可靠，
                        // 不切位图、兜底衬底保留（captureProven 维持 false）
                        try { bmp.recycle(); } catch (Throwable ignored) {}
                    } else {
                        // PixelCopy 失败：回退实时重绘旧口径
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

    /** 快照像素健康检查：网格采样 alpha，非透明占比 >50% 才算有内容。 */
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
        // v2.3.13：与 GlassBar 同口径，末尾叠加高光 + 渐变描边（填充
        // 透明）——卡面边界不再单点依赖捕获成败
        if (borderOverlay != null && getWidth() > 0 && getHeight() > 0) {
            borderOverlay.setBounds(0, 0, getWidth(), getHeight());
            borderOverlay.draw(canvas);
        }
    }

    /**
     * API 31–32 的模糊捕获层：与 LiquidGlassView 同构（根视图 onPreDraw
     * 跟随刷新 + 按窗口坐标差平移后 source.draw），效果链只有
     * RenderEffect 模糊、无 AGSL 折射（低版本无 RuntimeShader）。
     */
    private static final class BlurCaptureView extends View {
        private View backdropSource;
        private Bitmap backdropBitmap; // v2.3.13：整窗快照（窗口坐标系），非 null 时优先于 source 重绘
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

        /** v2.3.13：设置整窗快照位图（窗口坐标系）；非 null 时优先于 source 重绘。 */
        void setBackdropBitmap(Bitmap bitmap) {
            this.backdropBitmap = bitmap;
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
            if (getWidth() == 0) return;
            int save = canvas.save();
            if (!clipPath.isEmpty()) {
                canvas.clipPath(clipPath);
            }
            int[] myLoc = new int[2];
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
            int[] srcLoc = new int[2];
            source.getLocationInWindow(srcLoc);
            canvas.translate(srcLoc[0] - myLoc[0], srcLoc[1] - myLoc[1]);
            source.draw(canvas);
            canvas.restoreToCount(save);
        }
    }
}
