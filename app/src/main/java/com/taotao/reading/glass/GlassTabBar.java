package com.taotao.reading.glass;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Outline;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.taotao.reading.glass.blur.BlurTarget;
import com.taotao.reading.glass.blur.BlurView;
import com.taotao.reading.glass.blur.BlurViewFacade;
import com.taotao.reading.ui.Icons;

/**
 * 悬浮胶囊底部导航栏（液态玻璃「背景模糊」档）。
 *
 * <p>结构（自下而上）：BlurView（圆角裁剪，采样背后内容模糊）→ 描边/高光覆盖层 →
 * 内容层（选中指示器胶囊 + Tab 项行）。材质可切换：materialBlur=false 时关闭模糊，
 * 改用 {@link GlassHelper#glassBackground(boolean, float)} 的半透明自绘背景兜底。</p>
 *
 * <p>交互：点击切换、水平拖拽指示器跟手（拖动时放大 1.06）、松手弹簧吸附到最近 Tab。
 * 弹簧为手写物理积分（stiffness≈380、dampingRatio≈0.78），无 AndroidX 依赖。</p>
 *
 * <p>高度固定 {@link #HEIGHT_DP}dp；左右/底部边距由调用方在布局时按定版值设置
 * （左右 16dp、底部 = 手势 inset + 12dp）。</p>
 */
public class GlassTabBar extends FrameLayout {

    /** 栏高（dp），定版值。 */
    public static final int HEIGHT_DP = 60;

    private static final int INDICATOR_HEIGHT_DP = 42;
    private static final int ICON_SIZE_DP = 24;
    private static final float LABEL_SIZE_SP = 11.5f; // 对齐 Design.TEXT_CAPTION 字阶（底栏标签）
    /** 指示器距 Tab 项两侧的内缩（总 12dp，即每侧 6dp）。 */
    private static final int INDICATOR_INSET_DP = 6;
    /** 内容行左右内边距。 */
    private static final int CONTENT_PADDING_DP = 6;

    // 选中/未选文字与图标色（定版：选中 #1A1A1A/#FFFFFF，未选同色 55%）
    private static final int COLOR_SELECTED_LIGHT = 0xFF1A1A1A;
    private static final int COLOR_SELECTED_DARK = 0xFFFFFFFF;
    private static final int COLOR_UNSELECTED_LIGHT = 0x8C1A1A1A;
    private static final int COLOR_UNSELECTED_DARK = 0x8CFFFFFF;
    // 指示器 tint：浅色黑 9% / 深色白 10%
    private static final int INDICATOR_TINT_LIGHT = 0x17000000;
    private static final int INDICATOR_TINT_DARK = 0x1AFFFFFF;

    // 弹簧参数（定版）
    private static final float SPRING_STIFFNESS = 380f;
    private static final float SPRING_DAMPING_RATIO = 0.78f;
    private static final float DRAG_SCALE = 1.06f;

    /** Tab 选中回调（仅用户交互触发，程序化 setSelected 不触发）。 */
    public interface OnTabSelectedListener {
        void onTabSelected(int index);
    }

    private final BlurView blurView;
    // v2.2.0 液态玻璃层（仅 API 33+ 创建）：采样折射层 + AGSL 高光层，
    // 位于 blurView 之上、描边层之下；未接管时 GONE，blurView 照常工作
    private final LiquidGlassView liquidView;
    private final LiquidHighlightView highlightView;
    private boolean liquidActive;
    private final View borderView;
    private final FrameLayout contentLayer;
    private final View indicator;
    private final GradientDrawable indicatorDrawable;
    private final LinearLayout tabsRow;

    private boolean setupDone;
    private boolean darkMode;
    private boolean materialBlur = true;
    private BlurViewFacade facade;

    private String[] labels = new String[0];
    private LinearLayout[] tabItems = new LinearLayout[0];
    private ImageView[] tabIcons = new ImageView[0];
    private TextView[] tabLabels = new TextView[0];
    private int selectedIndex = -1;
    private OnTabSelectedListener listener;

    // 布局几何（px），onSizeChanged 后有效
    private float itemWidth;
    private float indicatorWidth;
    private float indicatorBaseLeft; // 指示器 translationX=0 时的左边缘（第 0 项位置）

    // 弹簧状态
    private float springX;          // 指示器当前左边缘（px，与 translationX 同基准）
    private float springVelocity;
    private float springTarget;
    private boolean springRunning;
    private long lastFrameNanos;
    private final Choreographer.FrameCallback springCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!springRunning) {
                return;
            }
            stepSpring(frameTimeNanos);
            if (springRunning) {
                Choreographer.getInstance().postFrameCallback(this);
            }
        }
    };

    // 拖拽状态
    private final int touchSlop;
    private float downX;
    private boolean dragging;
    private ValueAnimator scaleAnimator;

    // 图标点击跳动（v1.0.8）：同一时刻只跑一个，新动画先 cancel 旧的防叠加错乱
    private ValueAnimator bounceAnimator;
    private ImageView bouncingIcon;

    public GlassTabBar(Context context) {
        super(context);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setClickable(true);

        // 自身圆角轮廓 + 统一裁剪：v2.3.14 真机反馈底栏圆角外多出四个角
        // 阴影——来源有二：①旧版 elevation 10dp 投影由父容器在栏身后按
        // outline 绘制、不受子层裁剪约束；②液态层 RenderEffect 的模糊会在
        // 图层合成阶段把颜色向四角三角区渗出，而本栏此前未开 clipToOutline、
        // 父轮廓不裁子层，无人兜底。修法：elevation 归零去掉投影（栏靠描边/
        // 高光定形），并 setClipToOutline(true) 复用胶囊 outline 把全部子层
        // 的最终绘制统一裁进轮廓。子层采的是 BlurTarget/backdrop 源（输入），
        // 裁剪只作用于本栏输出，不影响采样。
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                        view.getHeight() / 2f);
            }
        });
        setClipToOutline(true);
        setElevation(0);

        // 底层：BlurView，圆角裁剪（圆角 = 高度/2）
        blurView = new BlurView(context);
        blurView.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                        view.getHeight() / 2f);
            }
        });
        blurView.setClipToOutline(true);
        addView(blurView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // v2.2.0：液态玻璃两层（API 33+ 才创建，低版本恒为 null 走 BlurView）
        if (GlassHelper.liquidSupported()) {
            liquidView = new LiquidGlassView(context);
            liquidView.setVisibility(GONE);
            addView(liquidView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            highlightView = new LiquidHighlightView(context);
            highlightView.setVisibility(GONE);
            addView(highlightView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        } else {
            liquidView = null;
            highlightView = null;
        }

        // 中层：高光 + 渐变描边覆盖层（不拦截触摸）
        borderView = new View(context);
        borderView.setClickable(false);
        addView(borderView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // 上层：内容层（指示器 + Tab 行）
        contentLayer = new FrameLayout(context);
        addView(contentLayer, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        indicatorDrawable = new GradientDrawable();
        indicatorDrawable.setShape(GradientDrawable.RECTANGLE);
        indicatorDrawable.setCornerRadius(dp(INDICATOR_HEIGHT_DP) / 2f);
        indicatorDrawable.setColor(INDICATOR_TINT_LIGHT);
        indicator = new View(context);
        indicator.setBackground(indicatorDrawable);
        FrameLayout.LayoutParams indicatorLp = new FrameLayout.LayoutParams(0, dp(INDICATOR_HEIGHT_DP));
        indicatorLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        contentLayer.addView(indicator, indicatorLp);

        tabsRow = new LinearLayout(context);
        tabsRow.setOrientation(LinearLayout.HORIZONTAL);
        int pad = dp(CONTENT_PADDING_DP);
        tabsRow.setPadding(pad, 0, pad, 0);
        contentLayer.addView(tabsRow,
                new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    // ------------------------------------------------------------- 公开 API

    /**
     * 绑定模糊目标并应用材质。重复调用安全（主题/材质切换时可再调用，或用 setDarkMode）。
     *
     * @param target       被模糊的内容层（可为 null：此时仅能用半透明档外观）
     * @param darkMode     是否深色模式
     * @param materialBlur true=实时背景模糊；false=半透明材质（关模糊 + 自绘玻璃背景）
     */
    public void setup(BlurTarget target, boolean darkMode, boolean materialBlur) {
        this.darkMode = darkMode;
        this.materialBlur = materialBlur;
        this.setupDone = true;
        facade = GlassHelper.setupBlur(blurView, target, darkMode, materialBlur);
        if (facade != null && materialBlur) {
            try {
                // v2.3.12 UI 统一：主页底栏模糊半径对齐 tao 已确认的标杆配方
                // （阅读器菜单栏/弹窗的 GlassHelper.DIALOG_BLUR_RADIUS_DP=36dp）；
                // setupBlur 的全局定版 20f 只供其他玻璃面，本栏不再单独漂移。
                facade.setBlurRadius(GlassHelper.DIALOG_BLUR_RADIUS_DP);
            } catch (Throwable ignored) {
                // controller 失效时忽略，退回全局定版外观
            }
        }
        updateLiquid(target);
        applyMaterial();
        refreshThemeColors();
    }

    /**
     * v2.2.0：API 33+ 且模糊档时由液态层接管采样（blurView 隐藏，
     * 其 facade 同步关模糊防双重绘制）；否则液态层隐藏、blurView 照常。
     */
    private void updateLiquid(BlurTarget target) {
        boolean want = materialBlur && target != null && liquidView != null;
        liquidActive = want;
        if (liquidView == null) {
            return;
        }
        if (want) {
            liquidView.setBackdropSource(target);
            // v2.3.12 UI 统一：液态路径模糊半径同样对齐标杆配方 36dp
            liquidView.setBlurRadiusPx(GlassHelper.DIALOG_BLUR_RADIUS_DP
                    * getContext().getResources().getDisplayMetrics().density);
            float radius = getHeight() > 0 ? getHeight() / 2f : dp(HEIGHT_DP) / 2f;
            liquidView.setCornerRadiusPx(radius);
            highlightView.setCornerRadiusPx(radius);
            liquidView.setVisibility(VISIBLE);
            highlightView.setVisibility(VISIBLE);
            if (facade != null) {
                try {
                    facade.setBlurEnabled(false);
                    facade.setOverlayColor(0x00000000);
                } catch (Throwable ignored) {
                    // controller 失效时忽略，液态层已接管采样
                }
            }
        } else {
            liquidView.setVisibility(GONE);
            highlightView.setVisibility(GONE);
        }
    }

    /** 当前是否由液态玻璃层接管采样（供验收/排查）。 */
    public boolean isLiquidActive() {
        return liquidActive;
    }

    /**
     * 设置 Tab 项（定版 4 项）。icons 可为 null 或长度不足，缺失处只显示文字。
     */
    public void setTabs(String[] labels, Drawable[] icons) {
        this.labels = labels != null ? labels : new String[0];
        int count = this.labels.length;
        tabsRow.removeAllViews();
        tabItems = new LinearLayout[count];
        tabIcons = new ImageView[count];
        tabLabels = new TextView[count];
        for (int i = 0; i < count; i++) {
            LinearLayout item = new LinearLayout(getContext());
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setClickable(false);
            item.setFocusable(false);
            item.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            final int tabIndex = i;
            item.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(
                        View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName("android.widget.Button");
                    info.setClickable(true);
                    info.setSelected(selectedIndex == tabIndex);
                    info.addAction(AccessibilityNodeInfo.ACTION_CLICK);
                }

                @Override public boolean performAccessibilityAction(
                        View host, int action, android.os.Bundle args) {
                    if (action == AccessibilityNodeInfo.ACTION_CLICK) {
                        commitSelection(tabIndex, true);
                        host.sendAccessibilityEvent(
                                android.view.accessibility.AccessibilityEvent.TYPE_VIEW_CLICKED);
                        return true;
                    }
                    return super.performAccessibilityAction(host, action, args);
                }
            });

            ImageView icon = new ImageView(getContext());
            icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            int iconSize = dp(ICON_SIZE_DP);
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconSize, iconSize);
            item.addView(icon, iconLp);
            if (icons != null && i < icons.length && icons[i] != null) {
                icon.setImageDrawable(copyDrawable(icons[i]));
                icon.setVisibility(VISIBLE);
            } else {
                icon.setVisibility(GONE);
            }

            TextView label = new TextView(getContext());
            label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            label.setText(this.labels[i] != null ? this.labels[i] : "");
            label.setTextSize(LABEL_SIZE_SP);
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            labelLp.topMargin = dp(1);
            item.addView(label, labelLp);

            tabsRow.addView(item, new LinearLayout.LayoutParams(
                    0, LayoutParams.MATCH_PARENT, 1f));
            tabItems[i] = item;
            tabIcons[i] = icon;
            tabLabels[i] = label;
        }
        if (selectedIndex >= count) {
            selectedIndex = count - 1;
        }
        if (selectedIndex < 0 && count > 0) {
            selectedIndex = 0;
        }
        refreshTabAccessibility();
        refreshThemeColors();
        // 宽度可能未定，等 onSizeChanged 里统一摆放指示器
        if (getWidth() > 0) {
            computeGeometry();
            snapIndicatorToSelected();
        }
    }

    /**
     * 程序化设置选中项（不触发回调）。
     *
     * @param animate true 时指示器弹簧滑动过去；尺寸未定或无动画时直接吸附
     */
    public void setSelected(int index, boolean animate) {
        if (index < 0 || index >= tabItems.length) {
            return;
        }
        selectedIndex = index;
        refreshTabAccessibility();
        refreshThemeColors();
        if (itemWidth <= 0) {
            return; // 等布局完成由 onSizeChanged 摆放
        }
        if (animate) {
            startSpring(indicatorLeftFor(index));
        } else {
            cancelSpring();
            springX = indicatorLeftFor(index);
            applyIndicatorX(springX);
        }
    }

    /** 当前选中项下标；无 Tab 时返回 -1。 */
    public int getSelected() {
        return selectedIndex;
    }

    public void setOnTabSelectedListener(OnTabSelectedListener l) {
        this.listener = l;
    }

    /** 主题切换：重绘 overlay/tint、指示器与文字图标色。 */
    public void setDarkMode(boolean dark) {
        if (this.darkMode == dark && setupDone) {
            refreshThemeColors();
            return;
        }
        this.darkMode = dark;
        if (facade != null) {
            try {
                facade.setOverlayColor(GlassHelper.overlayColor(dark));
            } catch (Throwable ignored) {
                // controller 已失效时忽略，背景兜底仍生效
            }
        }
        applyMaterial();
        refreshThemeColors();
    }

    // ------------------------------------------------------------- 材质/主题

    private void applyMaterial() {
        float radius = getHeight() > 0 ? getHeight() / 2f : dp(HEIGHT_DP) / 2f;
        if (liquidActive) {
            // v2.2.0：液态层接管——blurView 隐藏且保持关模糊，圆角同步给两层
            blurView.setVisibility(INVISIBLE);
            blurView.setBackground(null);
            if (liquidView != null) {
                liquidView.setCornerRadiusPx(radius);
                highlightView.setCornerRadiusPx(radius);
            }
        } else {
            blurView.setVisibility(VISIBLE);
            if (materialBlur) {
                blurView.setBackground(null);
            } else {
                // 半透明档：BlurView 已被 setupBlur 关模糊，改用自绘玻璃背景呈现 tint
                blurView.setBackground(GlassHelper.glassBackground(darkMode, radius));
            }
        }
        borderView.setBackground(GlassHelper.glassBorderOverlay(radius));
        if (facade != null) {
            try {
                facade.setBlurEnabled(materialBlur && !liquidActive);
                if (liquidActive) {
                    facade.setOverlayColor(0x00000000);
                }
            } catch (Throwable ignored) {
                // 忽略：外观由 background 兜底
            }
        }
    }

    private void refreshThemeColors() {
        // 主题覆盖（Design.apply 写入 GlassHelper）优先于定版黑白
        indicatorDrawable.setColor(GlassHelper.tabIndicatorTint != 0
                ? GlassHelper.tabIndicatorTint
                : (darkMode ? INDICATOR_TINT_DARK : INDICATOR_TINT_LIGHT));
        int selected = GlassHelper.tabSelectedColor != 0
                ? GlassHelper.tabSelectedColor
                : (darkMode ? COLOR_SELECTED_DARK : COLOR_SELECTED_LIGHT);
        int unselected = GlassHelper.tabUnselectedColor != 0
                ? GlassHelper.tabUnselectedColor
                : (darkMode ? COLOR_UNSELECTED_DARK : COLOR_UNSELECTED_LIGHT);
        for (int i = 0; i < tabItems.length; i++) {
            int color = i == selectedIndex ? selected : unselected;
            if (tabLabels[i] != null) {
                tabLabels[i].setTextColor(color);
                // v2.0.0：选中态标签加粗，与未选中态拉开层级（仅字重，不改文案/行为）
                tabLabels[i].setTypeface(i == selectedIndex
                        ? android.graphics.Typeface.DEFAULT_BOLD
                        : android.graphics.Typeface.DEFAULT);
            }
            if (tabIcons[i] != null && tabIcons[i].getDrawable() != null) {
                tabIcons[i].setColorFilter(color, PorterDuff.Mode.SRC_IN);
            }
        }
    }

    // ------------------------------------------------------------- 布局

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = resolveSize(getSuggestedMinimumWidth(), widthMeasureSpec);
        int height = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY
                ? MeasureSpec.getSize(heightMeasureSpec) : dp(HEIGHT_DP);
        int childW = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY);
        int childH = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY);
        measureChildren(childW, childH);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        blurView.invalidateOutline();
        invalidateOutline();
        computeGeometry();
        applyMaterial(); // 圆角 = 高度/2，随尺寸刷新背景与描边
        if (!springRunning && !dragging) {
            snapIndicatorToSelected();
        } else if (springRunning && selectedIndex >= 0 && itemWidth > 0) {
            // 1.0 审查修复：弹簧运行中尺寸变化（如旋转）时目标仍是旧几何位置，
            // 指示器会停在错位处；按新几何重算当前选中项的目标
            springTarget = indicatorLeftFor(selectedIndex);
        }
    }

    private void computeGeometry() {
        int count = tabItems.length;
        int w = getWidth();
        if (count <= 0 || w <= 0) {
            itemWidth = 0;
            indicatorWidth = 0;
            return;
        }
        int pad = dp(CONTENT_PADDING_DP);
        itemWidth = (w - pad * 2f) / count;
        indicatorWidth = Math.max(0f, itemWidth - dp(INDICATOR_INSET_DP) * 2f);
        indicatorBaseLeft = pad + dp(INDICATOR_INSET_DP);
        ViewGroup.LayoutParams lp = indicator.getLayoutParams();
        if (lp != null && lp.width != Math.round(indicatorWidth)) {
            lp.width = Math.round(indicatorWidth);
            indicator.setLayoutParams(lp);
        }
    }

    /** 第 index 项对应的指示器左边缘（translationX 基准，与 springX 同坐标系）。 */
    private float indicatorLeftFor(int index) {
        return indicatorBaseLeft + index * itemWidth;
    }

    private void applyIndicatorX(float x) {
        indicator.setTranslationX(x);
    }

    private void snapIndicatorToSelected() {
        if (selectedIndex < 0 || itemWidth <= 0) {
            return;
        }
        springX = indicatorLeftFor(selectedIndex);
        springTarget = springX;
        springVelocity = 0f;
        applyIndicatorX(springX);
    }

    // ------------------------------------------------------------- 弹簧动画（手写物理积分）

    private void startSpring(float targetX) {
        springTarget = targetX;
        if (!springRunning) {
            springRunning = true;
            lastFrameNanos = 0;
            Choreographer.getInstance().postFrameCallback(springCallback);
        }
    }

    private void cancelSpring() {
        springRunning = false;
        Choreographer.getInstance().removeFrameCallback(springCallback);
    }

    private void stepSpring(long frameTimeNanos) {
        if (lastFrameNanos == 0) {
            lastFrameNanos = frameTimeNanos;
            return;
        }
        float dt = (frameTimeNanos - lastFrameNanos) / 1_000_000_000f;
        lastFrameNanos = frameTimeNanos;
        if (dt <= 0f) {
            return;
        }
        if (dt > 0.05f) {
            dt = 0.05f; // 卡顿/切后台回来时钳制步长，防积分爆炸
        }
        // 半隐式欧拉 + 子步进（≤1/240s），保证 stiffness 380 下稳定
        float damping = 2f * SPRING_DAMPING_RATIO * (float) Math.sqrt(SPRING_STIFFNESS);
        int steps = Math.max(1, (int) Math.ceil(dt / (1f / 240f)));
        float h = dt / steps;
        for (int i = 0; i < steps; i++) {
            float accel = -SPRING_STIFFNESS * (springX - springTarget) - damping * springVelocity;
            springVelocity += accel * h;
            springX += springVelocity * h;
        }
        // 数值自检：任何一帧算出 NaN/Inf（异常步长或外部改写状态）立即吸附到目标收尾，
        // 避免指示器永久消失且弹簧永不收敛
        if (Float.isNaN(springX) || Float.isInfinite(springX)
                || Float.isNaN(springVelocity) || Float.isInfinite(springVelocity)) {
            springX = springTarget;
            springVelocity = 0f;
            applyIndicatorX(springX);
            springRunning = false;
            return;
        }
        applyIndicatorX(springX);
        // 收敛判定：位置与速度都足够小则吸附结束
        if (Math.abs(springX - springTarget) < 0.5f && Math.abs(springVelocity) < 12f) {
            springX = springTarget;
            springVelocity = 0f;
            applyIndicatorX(springX);
            springRunning = false;
        }
    }

    private void animateIndicatorScale(float toScale) {
        if (scaleAnimator != null) {
            scaleAnimator.cancel();
        }
        scaleAnimator = ValueAnimator.ofFloat(indicator.getScaleX(), toScale);
        scaleAnimator.setDuration(160);
        scaleAnimator.setInterpolator(new DecelerateInterpolator());
        scaleAnimator.addUpdateListener(animation -> {
            float v = (float) animation.getAnimatedValue();
            indicator.setScaleX(v);
            indicator.setScaleY(v);
        });
        scaleAnimator.start();
    }

    // ------------------------------------------------------------- 触摸：点击 + 拖拽跟手

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (tabItems.length == 0 || itemWidth <= 0) {
            return super.onTouchEvent(event);
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                dragging = false;
                cancelSpring();
                return true;
            case MotionEvent.ACTION_MOVE: {
                float x = event.getX();
                if (!dragging && Math.abs(x - downX) > touchSlop) {
                    dragging = true;
                    animateIndicatorScale(DRAG_SCALE);
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                }
                if (dragging) {
                    // 指示器中心跟手，钳制在首/末项中心之间
                    float center = clamp(x,
                            indicatorBaseLeft + indicatorWidth / 2f,
                            indicatorLeftFor(tabItems.length - 1) + indicatorWidth / 2f);
                    springX = center - indicatorWidth / 2f;
                    springVelocity = 0f;
                    applyIndicatorX(springX);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                boolean wasDragging = dragging;
                dragging = false;
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                animateIndicatorScale(1f);
                if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    // v2.0.1：CANCEL 是手势被系统取消（父容器拦截/来电/窗口
                    // 失焦），不是用户点选——原先与 UP 合并走 commitSelection
                    // 会误切 Tab 并触发切页回调。回滚语义：弹簧归位到当前
                    // 选中项，不提交、不回调、不 performClick
                    startSpring(indicatorLeftFor(selectedIndex));
                    return true;
                }
                int target;
                if (wasDragging) {
                    // 吸附到指示器中心最近的 Tab
                    float center = springX + indicatorWidth / 2f;
                    target = Math.round((center - indicatorWidth / 2f - indicatorBaseLeft) / itemWidth);
                } else {
                    target = indexAtX(event.getX());
                    if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                        performClick();
                    }
                }
                target = clampInt(target, 0, tabItems.length - 1);
                commitSelection(target, true);
                return true;
            }
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    private int indexAtX(float x) {
        int pad = dp(CONTENT_PADDING_DP);
        int idx = (int) ((x - pad) / itemWidth);
        return clampInt(idx, 0, tabItems.length - 1);
    }

    /** 被点图标跳动一次（曲线见 TabIconBounce）；快速连点先 cancel 旧动画并复位旧图标。 */
    private void bounceIcon(int index) {
        if (index < 0 || index >= tabIcons.length) {
            return;
        }
        final ImageView icon = tabIcons[index];
        if (icon == null || icon.getVisibility() != VISIBLE) {
            return;
        }
        if (bounceAnimator != null) {
            bounceAnimator.cancel();
            bounceAnimator = null;
        }
        if (bouncingIcon != null && bouncingIcon != icon) {
            bouncingIcon.setScaleX(1f);
            bouncingIcon.setScaleY(1f);
        }
        bouncingIcon = icon;
        bounceAnimator = ValueAnimator.ofFloat(0f, 1f);
        bounceAnimator.setDuration(TabIconBounce.DURATION_MS);
        bounceAnimator.addUpdateListener(animation -> {
            float s = TabIconBounce.scaleAt((Float) animation.getAnimatedValue());
            icon.setScaleX(s);
            icon.setScaleY(s);
        });
        bounceAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                icon.setScaleX(1f);
                icon.setScaleY(1f);
            }
            @Override
            public void onAnimationCancel(android.animation.Animator animation) {
                icon.setScaleX(1f);
                icon.setScaleY(1f);
            }
        });
        bounceAnimator.start();
    }

    /** 用户交互提交选中：弹簧归位 + 图标跳动 + 变化时触觉反馈与回调。 */
    private void commitSelection(int index, boolean haptic) {
        boolean changed = index != selectedIndex;
        selectedIndex = index;
        refreshTabAccessibility();
        refreshThemeColors();
        bounceIcon(index);
        startSpring(indicatorLeftFor(index));
        if (changed) {
            if (haptic) {
                try {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                } catch (Throwable ignored) {
                    // 个别 ROM 无触觉实现时忽略
                }
            }
            if (listener != null) {
                listener.onTabSelected(index);
            }
        }
    }

    private void refreshTabAccessibility() {
        if (labels == null || tabItems == null) return;
        for (int i = 0; i < tabItems.length && i < labels.length; i++) {
            if (tabItems[i] == null) continue;
            String name = labels[i] == null ? "" : labels[i];
            tabItems[i].setContentDescription(
                    name + (selectedIndex == i ? "，已选中" : ""));
        }
    }

    // ------------------------------------------------------------- 生命周期

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        cancelSpring();
        if (scaleAnimator != null) {
            scaleAnimator.cancel();
            scaleAnimator = null;
        }
        // v2.0.1：缩放动画中途 detach 时复位指示器缩放（与下方 bounce 图标
        // 的复位同口径）——原先停在取消瞬间的值，同实例 reattach 后可见变形
        indicator.setScaleX(1f);
        indicator.setScaleY(1f);
        if (bounceAnimator != null) {
            bounceAnimator.cancel();
            bounceAnimator = null;
        }
        if (bouncingIcon != null) {
            bouncingIcon.setScaleX(1f);
            bouncingIcon.setScaleY(1f);
            bouncingIcon = null;
        }
        dragging = false;
    }

    // ------------------------------------------------------------- 工具

    private Drawable copyDrawable(Drawable src) {
        try {
            if (src.getConstantState() != null) {
                Drawable copy = src.getConstantState().newDrawable(getResources());
                return copy != null ? copy.mutate() : src;
            }
        } catch (Throwable ignored) {
            // 落到直接使用原 drawable
        }
        return src;
    }

    private int dp(float value) {
        return GlassHelper.dp(getContext(), value);
    }

    private static float clamp(float v, float min, float max) {
        return v < min ? min : (v > max ? max : v);
    }

    private static int clampInt(int v, int min, int max) {
        return v < min ? min : (v > max ? max : v);
    }
}
