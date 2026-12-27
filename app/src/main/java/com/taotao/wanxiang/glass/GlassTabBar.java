package com.taotao.wanxiang.glass;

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

import com.taotao.wanxiang.glass.blur.BlurTarget;
import com.taotao.wanxiang.glass.blur.BlurView;
import com.taotao.wanxiang.glass.blur.BlurViewFacade;
import com.taotao.wanxiang.ui.Icons;

public class GlassTabBar extends FrameLayout {

    public static final int HEIGHT_DP = 60;

    private static final int INDICATOR_HEIGHT_DP = 42;
    private static final int ICON_SIZE_DP = 24;

    private static final int INDICATOR_INSET_DP = 6;

    private static final int CONTENT_PADDING_DP = 6;

    private static final int COLOR_SELECTED_LIGHT = 0xFF1A1A1A;
    private static final int COLOR_SELECTED_DARK = 0xFFFFFFFF;
    private static final int COLOR_UNSELECTED_LIGHT = 0x8C1A1A1A;
    private static final int COLOR_UNSELECTED_DARK = 0x8CFFFFFF;

    private static final int INDICATOR_TINT_LIGHT = 0x17000000;
    private static final int INDICATOR_TINT_DARK = 0x1AFFFFFF;

    private static final float SPRING_STIFFNESS = 380f;
    private static final float SPRING_DAMPING_RATIO = 0.78f;
    private static final float DRAG_SCALE = 1.06f;

    public interface OnTabSelectedListener {
        void onTabSelected(int index);
    }

    private final BlurView blurView;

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
    private Drawable[] tabIconDrawables = new Drawable[0];
    private Drawable[] tabSelectedIconDrawables = new Drawable[0];
    private LinearLayout[] tabItems = new LinearLayout[0];
    private ImageView[] tabIcons = new ImageView[0];
    private TextView[] tabLabels = new TextView[0];
    private int selectedIndex = -1;
    private OnTabSelectedListener listener;

    private float itemWidth;
    private float indicatorWidth;
    private float indicatorBaseLeft;

    private float springX;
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

    private final int touchSlop;
    private float downX;
    private boolean dragging;
    private ValueAnimator scaleAnimator;

    private ValueAnimator bounceAnimator;
    private ImageView bouncingIcon;

    public GlassTabBar(Context context) {
        super(context);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setClickable(true);

        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                        view.getHeight() / 2f);
            }
        });
        setClipToOutline(true);
        setElevation(0);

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

        borderView = new View(context);
        borderView.setClickable(false);
        addView(borderView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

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

    public void setup(BlurTarget target, boolean darkMode, boolean materialBlur) {
        this.darkMode = darkMode;
        this.materialBlur = materialBlur;
        this.setupDone = true;
        facade = GlassHelper.setupBlur(blurView, target, darkMode, materialBlur);
        if (facade != null && materialBlur) {
            try {

                facade.setBlurRadius(GlassHelper.DIALOG_BLUR_RADIUS_DP);
            } catch (Throwable ignored) {

            }
        }
        updateLiquid(target);
        applyMaterial();
        refreshThemeColors();
    }

    private void updateLiquid(BlurTarget target) {
        boolean want = materialBlur && target != null && liquidView != null;
        liquidActive = want;
        if (liquidView == null) {
            return;
        }
        if (want) {
            liquidView.setBackdropSource(target);

            liquidView.setBlurRadiusPx(GlassHelper.DIALOG_BLUR_RADIUS_DP
                    * getContext().getResources().getDisplayMetrics().density);
            float radius = getHeight() > 0 ? getHeight() / 2f : dp(HEIGHT_DP) / 2f;
            liquidView.setCornerRadiusPx(radius);
            highlightView.setDarkMode(darkMode);
            highlightView.setCornerRadiusPx(radius);
            liquidView.setVisibility(VISIBLE);
            highlightView.setVisibility(VISIBLE);
            if (facade != null) {
                try {
                    facade.setBlurEnabled(false);
                    facade.setOverlayColor(0x00000000);
                } catch (Throwable ignored) {

                }
            }
        } else {
            liquidView.setVisibility(GONE);
            highlightView.setVisibility(GONE);
        }
    }

    public boolean isLiquidActive() {
        return liquidActive;
    }

    public void setTabs(String[] labels, Drawable[] icons) {
        setTabs(labels, icons, null);
    }

    public void setTabs(String[] labels, Drawable[] icons, Drawable[] selectedIcons) {
        this.labels = labels != null ? labels : new String[0];
        int count = this.labels.length;
        tabIconDrawables = new Drawable[count];
        tabSelectedIconDrawables = new Drawable[count];
        for (int i = 0; i < count; i++) {
            if (icons != null && i < icons.length && icons[i] != null) {
                tabIconDrawables[i] = copyDrawable(icons[i]);
            }
            if (selectedIcons != null && i < selectedIcons.length && selectedIcons[i] != null) {
                tabSelectedIconDrawables[i] = copyDrawable(selectedIcons[i]);
            }
        }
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
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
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
            if (tabIconDrawables[i] != null || tabSelectedIconDrawables[i] != null) {
                icon.setVisibility(VISIBLE);
            } else {
                icon.setVisibility(GONE);
            }

            TextView label = new TextView(getContext());
            label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            label.setText(this.labels[i] != null ? this.labels[i] : "");
            label.setTextSize(TabLabelSizing.labelSizeSp(
                    getResources().getConfiguration().fontScale));
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            label.setIncludeFontPadding(false);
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

        if (getWidth() > 0) {
            computeGeometry(getWidth());
            snapIndicatorToSelected();
        }
    }

    public void setSelected(int index, boolean animate) {
        if (index < 0 || index >= tabItems.length) {
            return;
        }
        selectedIndex = index;
        refreshTabAccessibility();
        refreshThemeColors();
        if (itemWidth <= 0) {
            return;
        }
        if (animate) {
            startSpring(indicatorLeftFor(index));
        } else {
            cancelSpring();
            springX = indicatorLeftFor(index);
            applyIndicatorX(springX);
        }
    }

    public int getSelected() {
        return selectedIndex;
    }

    public void setOnTabSelectedListener(OnTabSelectedListener l) {
        this.listener = l;
    }

    public void setDarkMode(boolean dark) {
        if (this.darkMode == dark && setupDone) {
            refreshThemeColors();
            return;
        }
        this.darkMode = dark;
        if (highlightView != null) {
            highlightView.setDarkMode(dark);
        }
        if (facade != null) {
            try {
                facade.setOverlayColor(GlassHelper.overlayColor(dark));
            } catch (Throwable ignored) {

            }
        }
        applyMaterial();
        refreshThemeColors();
    }

    private void applyMaterial() {
        float radius = getHeight() > 0 ? getHeight() / 2f : dp(HEIGHT_DP) / 2f;
        if (liquidActive) {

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

                blurView.setBackground(GlassHelper.glassBackground(darkMode, radius));
            }
        }
        borderView.setBackground(GlassHelper.glassBorderOverlay(radius, darkMode));
        if (facade != null) {
            try {
                facade.setBlurEnabled(materialBlur && !liquidActive);
                if (liquidActive) {
                    facade.setOverlayColor(0x00000000);
                }
            } catch (Throwable ignored) {

            }
        }
    }

    private void refreshThemeColors() {

        indicatorDrawable.setColor(GlassHelper.tabIndicatorTint != 0
                ? GlassHelper.tabIndicatorTint
                : (darkMode ? INDICATOR_TINT_DARK : INDICATOR_TINT_LIGHT));
        int selected = GlassHelper.tabSelectedColor != 0
                ? GlassHelper.tabSelectedColor
                : (darkMode ? COLOR_SELECTED_DARK : COLOR_SELECTED_LIGHT);
        indicatorDrawable.setStroke(1, (selected & 0x00FFFFFF) | 0x30000000);
        int unselected = GlassHelper.tabUnselectedColor != 0
                ? GlassHelper.tabUnselectedColor
                : (darkMode ? COLOR_UNSELECTED_DARK : COLOR_UNSELECTED_LIGHT);
        for (int i = 0; i < tabItems.length; i++) {
            int color = i == selectedIndex ? selected : unselected;
            if (tabLabels[i] != null) {
                tabLabels[i].setTextColor(color);

                tabLabels[i].setTypeface(i == selectedIndex
                        ? android.graphics.Typeface.DEFAULT_BOLD
                        : android.graphics.Typeface.DEFAULT);
            }
            if (tabIcons[i] != null) {
                Drawable d = i == selectedIndex && tabSelectedIconDrawables[i] != null
                        ? tabSelectedIconDrawables[i] : tabIconDrawables[i];
                if (d != null && tabIcons[i].getDrawable() != d) {
                    tabIcons[i].setImageDrawable(d);
                }
                if (tabIcons[i].getDrawable() != null) {
                    tabIcons[i].setColorFilter(color, PorterDuff.Mode.SRC_IN);
                }
            }
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = resolveSize(getSuggestedMinimumWidth(), widthMeasureSpec);
        int height = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY
                ? MeasureSpec.getSize(heightMeasureSpec) : dp(HEIGHT_DP);
        int childW = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY);
        int childH = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY);
        computeGeometry(width);
        measureChildren(childW, childH);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        blurView.invalidateOutline();
        invalidateOutline();
        applyMaterial();
        if (!springRunning && !dragging) {
            snapIndicatorToSelected();
        } else if (springRunning && selectedIndex >= 0 && itemWidth > 0) {

            springTarget = indicatorLeftFor(selectedIndex);
        }
    }

    private void computeGeometry(int w) {
        int count = tabItems.length;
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
            dt = 0.05f;
        }

        float damping = 2f * SPRING_DAMPING_RATIO * (float) Math.sqrt(SPRING_STIFFNESS);
        int steps = Math.max(1, (int) Math.ceil(dt / (1f / 240f)));
        float h = dt / steps;
        for (int i = 0; i < steps; i++) {
            float accel = -SPRING_STIFFNESS * (springX - springTarget) - damping * springVelocity;
            springVelocity += accel * h;
            springX += springVelocity * h;
        }

        if (Float.isNaN(springX) || Float.isInfinite(springX)
                || Float.isNaN(springVelocity) || Float.isInfinite(springVelocity)) {
            springX = springTarget;
            springVelocity = 0f;
            applyIndicatorX(springX);
            springRunning = false;
            return;
        }
        applyIndicatorX(springX);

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
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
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

                    startSpring(indicatorLeftFor(selectedIndex));
                    return true;
                }
                int target;
                if (wasDragging) {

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

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        cancelSpring();
        if (scaleAnimator != null) {
            scaleAnimator.cancel();
            scaleAnimator = null;
        }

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

    private Drawable copyDrawable(Drawable src) {
        try {
            if (src.getConstantState() != null) {
                Drawable copy = src.getConstantState().newDrawable(getResources());
                return copy != null ? copy.mutate() : src;
            }
        } catch (Throwable ignored) {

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
