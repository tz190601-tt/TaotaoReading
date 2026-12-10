package com.taotao.reading.glass;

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

import com.taotao.reading.glass.blur.BlurController;
import com.taotao.reading.glass.blur.BlurTarget;
import com.taotao.reading.glass.blur.BlurView;
import com.taotao.reading.glass.blur.BlurViewFacade;

/**
 * 液态玻璃材质工具类。
 *
 * <p>数值全部来自 docs/coolapk-glass-research.md 第五节定版参数：
 * 模糊半径 20f、tint 浅色 #FAFAFA@40% / 深色 #121212@45%、
 * 描边 0.7dp 白色渐变（顶部 0.55 → 两侧 0.18 → 底部 0.08）、
 * 顶部高光白色渐变 alpha 0.22 → 0（高约 45%）。</p>
 */
public final class GlassHelper {

    /** 定版模糊半径。 */
    public static final float BLUR_RADIUS = 20f;

    /** 浅色 tint / overlay 基色：#FAFAFA（alpha 自 v2.2.0 起由 GLASS_TINT_ALPHA 统一接管）。 */
    public static final int TINT_LIGHT = 0x66FAFAFA;
    /** 深色 tint / overlay 基色：#121212（同上）。 */
    public static final int TINT_DARK = 0x73121212;

    /**
     * v2.2.0「透明度拉满」定版：玻璃着色 alpha 恒为 0——玻璃面不叠任何
     * 白/主题色着色，通透感只靠背景模糊 + AGSL 折射 + 高光描边支撑。
     * 所有玻璃入口（BlurView overlay、GlassDrawable 填充、主题 customTint）
     * 的 alpha 都被钳到这个值；RGB 保留，日后想微调只需改这一处常量
     * （如改回 0x0A 即约 4% 的极弱着色）。
     */
    public static final int GLASS_TINT_ALPHA = 0;

    /**
     * v2.2.1 阅读器菜单栏「最低可读衬底」alpha（约 65%）：仅 GlassBar 在
     * 宿主显式开启阅读器衬底时生效（文字/漫画阅读器的顶/底/TTS 栏），
     * 主界面底栏 GlassTabBar 与其余玻璃面仍走 {@link #GLASS_TINT_ALPHA}
     * 全局拉满政策、不受影响。起因：tint=0 后菜单栏在白色纸面上衬底几乎
     * 不可见，栏内文字直接压在正文首行上叠读（真机实证）；65% 的同色系
     * 衬底叠加原有模糊/折射后，正文透印被压到不干扰阅读的程度，浅色纸面
     * 用浅衬底+深字、深色纸面用深衬底+浅字，两种纸色下对比都成立。
     * 想微调浓度只改这一处。
     */
    public static final int READER_BAR_MIN_BACKING_ALPHA = 0xA6;

    /**
     * 弹窗面板 tint alpha（v2.2.3 定为 0x08≈3%）：仅 GlassDialog 的
     * GlassPanelView 在玻璃捕获生效（31+）时用作 tint alpha。定标依据
     * 是 tao 拍板的视觉标杆——HyperOS 播放卡式液态玻璃：面板几乎不填
     * 实色、背后内容的颜色经强模糊后明显透出、文字直接浮在玻璃上。
     * 沿革：v2.2.1 借用阅读器栏的 {@link #READER_BAR_MIN_BACKING_ALPHA}
     * （0xA6≈65%），真机实证是实心白卡、玻璃全被盖死；v2.2.2 降到
     * 0x14（≈8%）仍被 tao 真机评「还是太保守、太实」；v2.2.3 再降到
     * 0x08（≈3%），只留面板最低限度的「面」的存在感，并同步把面板
     * 模糊加到 36dp（见 GlassPanelView）——文字对比度不靠填白，靠强
     * 模糊把背后内容糊成平缓色面后自然成立（浅背景深字、深背景浅
     * 字）。无玻璃捕获（&lt;31）时不走此常量、仍用旧卡面全 alpha。
     * 想微调只改这一处：真机若仍嫌实可再降到 0；若花背景上不够读，
     * 先加大 GlassPanelView 的模糊半径，其次才回升这里。
     */
    public static final int DIALOG_MIN_BACKING_ALPHA = 0x08;

    /**
     * v2.3.10 弹窗玻璃配方收敛（唯一出处）：模糊半径 36dp、圆角 24dp
     * 与衬底 {@link #DIALOG_MIN_BACKING_ALPHA} 共同构成「外部弹窗 UI」
     * 的定版配方。GlassPanelView（弹窗面板）、GlassDialog（圆角取值
     * 与 ui.Design.RADIUS_DIALOG 同为 24）与 GlassBar 的阅读器菜单栏
     * （createReaderBar）全部引用这一组常量，禁止再各自写死数值——
     * v2.3.1 前菜单栏衬底 0xA6、模糊 20、圆角 0 与弹窗三处皆不同，
     * tao 真机反馈阅读内菜单栏/朗读条与外部弹窗观感不一致，根源即
     * 配方多出处漂移。
     */
    public static final float DIALOG_BLUR_RADIUS_DP = 36f;

    /** 弹窗圆角（dp）：与 ui.Design.RADIUS_DIALOG 同值，glass 包不反向依赖 ui 包故在此同源定版。 */
    public static final float DIALOG_CORNER_RADIUS_DP = 24f;

    /** 弹窗配方衬底色：基色与定版 tint 同系（浅 #FAFAFA / 深 #121212），alpha 取弹窗下限。 */
    public static int dialogBackingColor(boolean darkMode) {
        int base = darkMode ? TINT_DARK : TINT_LIGHT;
        return Color.argb(DIALOG_MIN_BACKING_ALPHA,
                Color.red(base), Color.green(base), Color.blue(base));
    }

    /**
     * v2.3.10 玻璃面文字阴影兜底：衬底降到弹窗同级（0x08）后，阅读菜单
     * 栏文字直接压在被模糊的正文/漫画画面上，花底区域对比可能不足。
     * 兜底不用填色（那会把衬底加回去），用一层与文字反色的柔和阴影：
     * 深字（浅色模式）垫白影、浅字（深色模式）垫黑影，半径 2dp、下移
     * 1dp。只供浮在玻璃上的文字调用（阅读器栏/条内文字），弹窗内文字
     * 沿用基准无阴影（弹窗背后是整页遮罩+强模糊，对比已成立）。
     */
    public static void applyGlassTextShadow(android.widget.TextView t, boolean darkMode) {
        if (t == null) {
            return;
        }
        float d = t.getResources().getDisplayMetrics().density;
        t.setShadowLayer(2f * d, 0f, 1f * d, darkMode ? 0xCC000000 : 0xCCFFFFFF);
    }

    /** 阅读器菜单栏最低衬底色：基色与定版 tint 同系（浅 #FAFAFA / 深 #121212），alpha 取最低衬底下限。 */
    public static int readerBarBackingColor(boolean darkMode) {
        int base = darkMode ? TINT_DARK : TINT_LIGHT;
        return Color.argb(READER_BAR_MIN_BACKING_ALPHA,
                Color.red(base), Color.green(base), Color.blue(base));
    }

    /** 本机是否支持液态玻璃（API 33+ 的 RuntimeShader 链）。 */
    public static boolean liquidSupported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU;
    }

    /** 把任意 tint 颜色的 alpha 钳到 GLASS_TINT_ALPHA，RGB 不变。 */
    public static int withGlassAlpha(int color) {
        return Color.argb(GLASS_TINT_ALPHA,
                Color.red(color), Color.green(color), Color.blue(color));
    }

    /** 描边宽度（dp）。 */
    public static final float BORDER_WIDTH_DP = 0.7f;

    // ---- 主题覆盖（由 ui.Design.apply 写入；0 = 不覆盖，用上方定版值） ----
    /** 玻璃 tint 覆盖：主题的粉/蓝黑 tint 从这里进所有玻璃面。 */
    public static int customTint = 0;
    /** 底栏选中文字/图标色覆盖。 */
    public static int tabSelectedColor = 0;
    /** 底栏未选中文字/图标色覆盖。 */
    public static int tabUnselectedColor = 0;
    /** 底栏选中指示器 tint 覆盖。 */
    public static int tabIndicatorTint = 0;

    private GlassHelper() {
    }

    /**
     * 按明暗返回 overlay / tint 颜色：有主题覆盖时用覆盖值，否则定版值；
     * v2.2.0 起 alpha 一律钳到 {@link #GLASS_TINT_ALPHA}（透明度拉满），
     * 主题 tint 只保留色相、浓度不再生效。
     */
    public static int overlayColor(boolean darkMode) {
        return withGlassAlpha(customTint != 0 ? customTint : (darkMode ? TINT_DARK : TINT_LIGHT));
    }

    /**
     * 按定版参数配置一个 BlurView。
     *
     * @param blurView    目标 BlurView（为 null 时直接返回 null）
     * @param target      被模糊的内容层；为 null 时不重新 setup，仅在现有 controller 上改参数
     * @param darkMode    是否深色模式（决定 overlay 颜色）
     * @param blurEnabled 是否启用实时模糊。false 时调用 setBlurEnabled(false)：
     *                    注意 RenderNode 后端下禁用后 BlurView 不再绘制模糊与 overlay，
     *                    调用方应配合 {@link #glassBackground(boolean, float)} 呈现半透明 tint
     *                    （GlassTabBar / GlassBar 已内建该兜底）
     * @return 配置用的 facade；blurView 为 null 或配置异常时返回 null
     */
    public static BlurViewFacade setupBlur(BlurView blurView, BlurTarget target,
                                           boolean darkMode, boolean blurEnabled) {
        if (blurView == null) {
            return null;
        }
        try {
            int overlay = overlayColor(darkMode);
            BlurViewFacade facade;
            if (target != null) {
                // 定版：API 31+ scaleFactor 取 2 保边缘锐利；低版本取库默认 4（降采样软件/GL 路径）
                float scaleFactor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        ? 2f : BlurController.DEFAULT_SCALE_FACTOR;
                facade = blurView.setupWith(target, scaleFactor, true);
            } else {
                // 没有 target 时退到 BlurView 自身的便捷 setter（未 setup 时走 NoOpController，不崩溃）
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
            // 配置失败不让 UI 崩溃，调用方仍可用 glassBackground 兜底
            return null;
        }
    }

    /**
     * frameClearDrawable：优先用窗口背景（根布局透明区域多时防发灰），拿不到时用透明。
     */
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
            // 落到透明兜底
        }
        return new ColorDrawable(Color.TRANSPARENT);
    }

    /**
     * 完整的玻璃材质背景（自绘 Drawable）：tint 填充 + 顶部高光 + 渐变描边。
     * 用作「半透明材质」档与 BlurView 关闭模糊时的兜底外观。
     *
     * @param darkMode       是否深色模式
     * @param cornerRadiusPx 圆角半径（像素）
     */
    public static Drawable glassBackground(boolean darkMode, float cornerRadiusPx) {
        return new GlassDrawable(darkMode, cornerRadiusPx, false);
    }

    /**
     * 仅高光 + 描边的前景覆盖层（填充透明），可叠加在 BlurView 之上作玻璃边缘。
     *
     * @param radiusPx 圆角半径（像素）
     */
    public static Drawable glassBorderOverlay(float radiusPx) {
        return new GlassDrawable(false, radiusPx, true);
    }

    /** dp → px（用系统密度，Drawable 等无 Context 场景使用）。 */
    static float systemDp(float dp) {
        return dp * Resources.getSystem().getDisplayMetrics().density;
    }

    /** dp → px（有 Context 时优先用它）。 */
    public static int dp(Context context, float dp) {
        if (context == null) {
            return Math.round(systemDp(dp));
        }
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    /**
     * 自绘玻璃 Drawable。绘制顺序：
     * 1) 半透明 tint 圆角填充（borderOnly 时跳过）
     * 2) 内侧顶部高光：白色渐变 alpha 0.22 → 0，高约 45%
     * 3) 0.7dp 白色渐变描边：顶部 0.55 → 两侧 0.18 → 底部 0.08
     */
    private static final class GlassDrawable extends Drawable {

        // 描边渐变色（白，alpha 0.55 / 0.18 / 0.08）
        private static final int BORDER_TOP = 0x8CFFFFFF;
        private static final int BORDER_MID = 0x2EFFFFFF;
        private static final int BORDER_BOTTOM = 0x14FFFFFF;
        // 高光渐变色（白，alpha 0.22 → 0）
        private static final int HIGHLIGHT_TOP = 0x38FFFFFF;
        private static final int HIGHLIGHT_BOTTOM = 0x00FFFFFF;

        private final boolean darkMode;
        private final boolean borderOnly;
        private float cornerRadiusPx;

        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path clipPath = new Path();

        // shader 以绝对画布坐标定义，依赖 bounds 的 top 与高度，变化时重建
        private int shaderTop = Integer.MIN_VALUE;
        private int shaderHeight = -1;

        GlassDrawable(boolean darkMode, float cornerRadiusPx, boolean borderOnly) {
            this.darkMode = darkMode;
            this.borderOnly = borderOnly;
            this.cornerRadiusPx = Math.max(0f, cornerRadiusPx);
            fillPaint.setStyle(Paint.Style.FILL);
            // v2.2.0：填充色走 overlayColor 统一钳 alpha（透明度拉满）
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

            // 1) tint 填充
            if (!borderOnly) {
                canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, fillPaint);
            }
            // 2) 顶部高光（上 45% 区域内的白色渐变）
            float highlightBottom = bounds.top + h * 0.45f;
            canvas.drawRect(bounds.left, bounds.top, bounds.right, highlightBottom, highlightPaint);
            canvas.restoreToCount(save);

            // 3) 渐变描边：内缩半个线宽，保证描边完整落在 bounds 内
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
                    HIGHLIGHT_TOP, HIGHLIGHT_BOTTOM, Shader.TileMode.CLAMP));
            borderPaint.setShader(new LinearGradient(
                    0f, top, 0f, top + height,
                    new int[]{BORDER_TOP, BORDER_MID, BORDER_BOTTOM},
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

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            super.onBoundsChange(bounds);
            shaderTop = Integer.MIN_VALUE; // 位置/尺寸变了，下一帧重建渐变
            shaderHeight = -1;
        }
    }
}
