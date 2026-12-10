package com.taotao.reading.glass;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewOutlineProvider;

import com.taotao.reading.glass.blur.BlurTarget;
import com.taotao.reading.glass.blur.BlurView;
import com.taotao.reading.glass.blur.BlurViewFacade;

/**
 * 通用玻璃条：给阅读器顶/底栏、设置 Sheet 等条形容器用。
 *
 * <p>直接继承 {@link BlurView}（本身是 FrameLayout）：内容用 addView 直接加进来，
 * 会锐利地绘制在模糊背景之上；高光 + 渐变描边以
 * {@link GlassHelper#glassBorderOverlay(float)} 在 dispatchDraw 末尾叠加绘制。</p>
 *
 * <p>材质两档：blur=true 实时模糊背后的 {@link BlurTarget} 内容；
 * blur=false 关模糊，改用 {@link GlassHelper#glassBackground(boolean, float)}
 * 自绘半透明背景兜底（注意：模糊开启时不能给本 View 设 background，
 * 否则背景会盖住 BlurView 画好的模糊层，本类已内部管理，外部请勿 setBackground）。</p>
 */
public class GlassBar extends BlurView {

    private boolean darkMode;
    private boolean materialBlur = true;
    private boolean setupDone;
    private float cornerRadiusPx;
    private BlurViewFacade facade;
    private Drawable borderOverlay;

    // v2.2.0 液态玻璃：API 33+ 且模糊档时，采样层由 LiquidGlassView
    // （blur→AGSL 折射）+ LiquidHighlightView 接管，BlurView 本体关模糊
    // 只作容器；API < 33 或半透明档时两层不存在/隐藏，走原 BlurView 路径。
    private LiquidGlassView liquidView;
    private LiquidHighlightView highlightView;
    private boolean liquidActive;

    // 阅读器菜单栏衬底：宿主显式开启后，在玻璃采样层（BlurView 本体 /
    // 液态层 + 高光层）之上、内容之下垫一层同色系半透明衬底，保证
    // tint 拉满后栏内文字在浅/深纸面上都不与正文叠读。默认关，主界面
    // 等其他 GlassBar 使用方不受影响。
    // v2.3.10 起 createReaderBar 的栏走弹窗配方（dialogRecipe=true）：
    // 衬底 alpha 用 GlassHelper.DIALOG_MIN_BACKING_ALPHA（0x08）而非
    // 旧 READER_BAR_MIN_BACKING_ALPHA（0xA6≈65%，v2.2.1 为治叠读定
    // 的高衬底，真机观感是实色条、与外部弹窗的通透玻璃不一致——
    // tao 2026-12-09 点名统一）；可读性改由 36dp 强模糊 + 栏内文字
    // 阴影（GlassHelper.applyGlassTextShadow）兜底，不靠填色。
    // 半透明档（blur=false，无玻璃采样）仍用旧高衬底兜底读性。
    private boolean readerBacking;
    private boolean dialogRecipe;
    private View backingView;
    private GradientDrawable backingDrawable;

    /**
     * 阅读器菜单栏统一装配（v2.3.1）：文字阅读器顶/底/TTS 栏与漫画阅读器
     * 顶/底栏共用这一个入口，视觉参数同源、后续调参只改这一处。此前两边
     * 是逐行复制的装配代码（漫画阅读器 v2.1.0 独立新写时照抄），每轮玻璃
     * 调参靠人工双边同步，易漏易漂移，tao 真机即反馈漫画栏观感与文字栏
     * 不一致。
     *
     * <p>v2.3.10：配方与外部弹窗（GlassDialog/GlassPanelView）统一——
     * 模糊 36dp、衬底 alpha 0x08、圆角 24dp，全部取
     * {@link GlassHelper} 的 DIALOG 组常量（弹窗配方唯一出处）。
     * 栏的形态不变：仍是带页边距的浮动条（非居中卡片、非贴边全宽），
     * 只是材质配方与弹窗一致；圆角按浮动条四角全圆处理。</p>
     *
     * @param dark 衬底明暗：文字阅读器传 settings.isDark()，漫画阅读器
     *             纸面恒黑传 true
     */
    public static GlassBar createReaderBar(Context context, BlurTarget target, boolean dark) {
        GlassBar bar = new GlassBar(context);
        bar.dialogRecipe = true;
        // 圆角须在 setup 前定：setup 内的液态层装配会读取 cornerRadiusPx
        bar.setCornerRadius(GlassHelper.dp(context, GlassHelper.DIALOG_CORNER_RADIUS_DP));
        try {
            bar.setup(target, dark, true);
        } catch (Exception ignored) {
            // 模糊装配失败不拦阅读：bar 退化为透明容器，内容照常可用
        }
        bar.setReaderBackingEnabled(true);
        return bar;
    }

    /** 当前是否为弹窗配方装配（v2.3.10，供验收/排查）。 */
    public boolean isDialogRecipe() {
        return dialogRecipe;
    }

    public GlassBar(Context context) {
        super(context);
        // 圆角轮廓：既给 BlurView 的模糊层裁剪形状，也给 elevation 投影定形
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), cornerRadiusPx);
            }
        });
        setClipToOutline(true);
        borderOverlay = GlassHelper.glassBorderOverlay(0f);
    }

    /**
     * 绑定模糊目标并应用材质。重复调用安全。
     *
     * @param target 被模糊的内容层（可为 null：此时只有半透明档外观可用）
     * @param dark   是否深色模式
     * @param blur   true=实时背景模糊；false=半透明材质
     */
    public void setup(BlurTarget target, boolean dark, boolean blur) {
        this.darkMode = dark;
        this.materialBlur = blur;
        this.setupDone = true;
        facade = GlassHelper.setupBlur(this, target, dark, blur);
        if (dialogRecipe && blur && facade != null) {
            try {
                // v2.3.10：BlurView 路径的模糊半径对齐弹窗配方 36dp
                // （setupBlur 的全局定版 20f 只供底栏等其他玻璃面）
                facade.setBlurRadius(GlassHelper.DIALOG_BLUR_RADIUS_DP);
            } catch (Throwable ignored) {
                // controller 失效时忽略，退回 20f 定版外观
            }
        }
        updateLiquid(target);
        applyMaterial();
    }

    /**
     * v2.2.0：按当前材质与机型决定采样层归属。液态接管时把两层插到
     * 内容之下（index 0/1；宿主内容都是 setup 后才 addView，或重 setup
     * 时按下标插入仍在内容下方），并让 BlurView 本体停摆（关模糊 +
     * overlay 全透明，其 draw 在禁用态直接返回、不绘制任何东西）。
     */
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
                // v2.3.10：液态路径的模糊半径同样对齐弹窗配方 36dp
                // （LiquidGlassView 默认 20dp 只供其他玻璃面）
                liquidView.setBlurRadiusPx(
                        GlassHelper.DIALOG_BLUR_RADIUS_DP * getContext()
                                .getResources().getDisplayMetrics().density);
            }
            highlightView.setCornerRadiusPx(cornerRadiusPx);
            liquidView.setVisibility(VISIBLE);
            highlightView.setVisibility(VISIBLE);
            liquidActive = true;
            if (facade != null) {
                try {
                    facade.setBlurEnabled(false);
                    facade.setOverlayColor(0x00000000);
                } catch (Throwable ignored) {
                    // controller 失效时忽略，液态层已接管采样
                }
            }
        } else {
            liquidActive = false;
            if (liquidView != null) {
                liquidView.setVisibility(GONE);
                highlightView.setVisibility(GONE);
            }
        }
        // 采样层归属变了，衬底层下标口径随之变化，归位一次
        ensureBacking();
    }

    /** 当前是否由液态玻璃层接管采样（供验收/排查）。 */
    public boolean isLiquidActive() {
        return liquidActive;
    }

    /**
     * v2.2.1：开启/关闭阅读器菜单栏最低可读衬底（见字段注释）。
     * setup 前后调用均可：setup 中的材质刷新会把衬底层归位到采样层之上。
     */
    public void setReaderBackingEnabled(boolean enabled) {
        readerBacking = enabled;
        if (setupDone) {
            ensureBacking();
            invalidate();
        }
    }

    /** 当前是否已开启阅读器最低衬底（供验收/排查）。 */
    public boolean isReaderBackingEnabled() {
        return readerBacking;
    }

    /**
     * 把衬底层维护到正确层位：液态接管时在液态层(0)+高光层(1)之上（下标 2），
     * 否则在 BlurView 本体绘制之上、内容之下（下标 0；BlurView 的模糊画在
     * 自身 draw 阶段，不占子 View 下标）。颜色/圆角随当前明暗与圆角刷新。
     */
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
        // v2.3.10：弹窗配方 + 实时模糊时用弹窗衬底（0x08）；其余情况
        // （非阅读栏的旧调用方、或无玻璃采样的半透明档）保持旧高衬底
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

    /** 设置圆角半径（像素）。顶栏贴边使用时传 0 即为直角。 */
    public void setCornerRadius(float px) {
        float r = Math.max(0f, px);
        if (r == cornerRadiusPx) {
            return;
        }
        cornerRadiusPx = r;
        borderOverlay = GlassHelper.glassBorderOverlay(r);
        if (liquidView != null) {
            liquidView.setCornerRadiusPx(r);
            highlightView.setCornerRadiusPx(r);
        }
        invalidateOutline();
        applyMaterial(); // 半透明档的自绘背景圆角也要同步
        invalidate();
    }

    /** 当前圆角半径（像素）。 */
    public float getCornerRadius() {
        return cornerRadiusPx;
    }

    /** 主题切换：更新 overlay 颜色与半透明档背景。 */
    public void setDarkMode(boolean dark) {
        if (darkMode == dark && setupDone) {
            // v2.0.1：与 GlassTabBar 同口径——明暗未变也刷新一次材质
            // （应用主题色板可能已换），原先直接 return 会让 tint 停在旧值；
            // 现行宿主都走 recreate/setup 绕过此分支，属预防性对齐
            applyMaterial();
            invalidate();
            return;
        }
        darkMode = dark;
        if (facade != null) {
            try {
                facade.setOverlayColor(GlassHelper.overlayColor(dark));
            } catch (Throwable ignored) {
                // controller 失效时忽略，半透明背景仍会刷新
            }
        } else if (setupDone) {
            try {
                setOverlayColor(GlassHelper.overlayColor(dark));
            } catch (Throwable ignored) {
                // 未 setup 时走 NoOp，忽略
            }
        }
        applyMaterial();
        invalidate();
    }

    /** 当前是否为实时模糊档。 */
    public boolean isMaterialBlur() {
        return materialBlur;
    }

    /**
     * 按当前材质刷新背景：模糊档 background 必须为 null（否则会盖住模糊层）；
     * 半透明档用自绘玻璃背景呈现 tint + 高光（描边另由 dispatchDraw 叠加）。
     */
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
                // v2.2.0：液态接管时 BlurView 本体必须保持停摆，不能被
                // applyMaterial 按 materialBlur 重新打开
                facade.setBlurEnabled(materialBlur && !liquidActive);
                if (liquidActive) {
                    facade.setOverlayColor(0x00000000);
                }
            } catch (Throwable ignored) {
                // 忽略：外观由 background 兜底
            }
        }
        // 衬底颜色随明暗刷新（setDarkMode / setCornerRadius 都经此路）
        ensureBacking();
    }

    /**
     * v2.2.2：尺寸由宿主内容子 View 决定，玻璃层不参与定尺寸（与
     * GlassPanelView v2.2.1 的修法同构）。液态层/高光层/衬底层都是
     * MATCH_PARENT，走 FrameLayout 默认测量会把 WRAP_CONTENT 的栏反向
     * 撑成父容器全高——实测（模拟器 dump + tao 真机截图双证）：底栏被
     * 撑到全屏高、栏内内容按 FrameLayout 默认顶部对齐跑到屏幕顶部
     * （操作行压住状态栏与正文首行），且全屏高的衬底层把整个正文洗
     * 成灰色。先量内容定下栏尺寸，再把三层玻璃按栏内尺寸精确量。
     */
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
        // v2.0.1：隐藏时关掉模糊自动更新——PreDraw 控制器监听的是根 View
        // 的绘制事件，GONE 的条在 API<31 上仍会每帧快照+RenderScript 模糊
        // 白白耗电（阅读器沉浸态顶/底/TTS 三条栏长期 GONE，正是此景）；
        // 恢复可见时按 setup 时的默认重新打开
        if (changedView == this && setupDone && materialBlur) {
            try {
                setBlurAutoUpdate(visibility == VISIBLE);
            } catch (Throwable ignored) {
                // controller 失效时忽略，外观不受影响
            }
        }
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        // 最后叠加高光 + 渐变描边（填充透明，不影响内容）
        if (borderOverlay != null && getWidth() > 0 && getHeight() > 0) {
            borderOverlay.setBounds(0, 0, getWidth(), getHeight());
            borderOverlay.draw(canvas);
        }
    }
}
