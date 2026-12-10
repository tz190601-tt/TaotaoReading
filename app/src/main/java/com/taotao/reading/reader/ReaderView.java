package com.taotao.reading.reader;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.DecelerateInterpolator;

import java.util.ArrayList;
import java.util.List;

/**
 * Canvas 自绘分页阅读视图。
 * 点击三分区：左=上一页、右=下一页（内部处理并回调 onPageChanged）、中=onTapZone(1) 呼出菜单。
 * 翻页动画由 ReaderSettings.pageAnim 决定：0=滑动（平移 + 拖动跟手），1=仿真（卷页）。
 *
 * <p>v1.5.0 起，仿真模式改由 harism/android-pagecurl 的 GL CurlView
 * 承担绘制与手势（见 {@link GlCurlView}），本 View 在该模式下退居状态源
 * （glDriven）：分页结果供 GL PageProvider 渲染页图（renderPageBitmap），
 * 当前页与 GL 侧经 {@link GlPageSync} 双向同步。下述自研卷页实现保留
 * 在工程中但仿真模式不再走它（OOM 回落与历史测试仍引用）。</p>
 *
 * <p>仿真卷页（网格曲面，v1.2.0；无筒弯页，v1.4.0）：基准系仍由
 * {@link CurlRoll} 计算，曲面由 {@link CurlMesh} 把整页位图铺成网格
 * 逐顶点嵌入 {@link BendFold} 无筒弯页曲面（三段式：未翻平坦 →
 * 单段圆弧弯曲 Θ&lt;=140° → 已翻平铺，无整圈卷绕、无垂落段），
 * 绘制层以 drawBitmapMesh 分遍合成：底层目标页 → 当前页未翻平坦区
 * → 弯页的投影 → 正面弯曲段 → 纸背弯曲段 → 已翻平铺段（纸背两段
 * 各走纸色打底 + 镜像内容 + 极薄压暗；平铺段 z 最高必须最后画，
 * v1.4.1 定版，详见 drawCurlMesh 注释）。被卷材料恒为当前页：下一页方向是把
 * 当前页从右角弯走露出下一页；上一页方向是把当前页从左角剥离，
 * 上一页在让出的区域平铺展开。当前页/目标页先各渲染到一张离屏
 * Bitmap（内容不变时缓存复用），每帧无文本重排。v1.0.8 的平面
 * 折叠（{@link PageCurlGeometry}）保留为 OOM 熔断时的回落路径。</p>
 */
public class ReaderView extends View {

    public interface Listener {
        void onTapZone(int zone);
        void onPageChanged(int pageIndex, int pageCount);
    }

    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint metaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint overlayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint foldLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private String text = "";
    private String chapterTitle = "";
    private ReaderSettings settings = new ReaderSettings();
    private List<Paginator.Page> pages = new ArrayList<Paginator.Page>();
    private int currentPage = 0;
    private int bgColor = 0xFFFFFFFF, fgColor = 0xFF1F1F1F;
    private int paperShadowTint = 0xFF8A7A60;
    private int paperHighlightTint = 0xFFF8F1E1;
    private int paperBackColor = 0xFFFFFDF8;
    /** 纸背实际打底色：paperBackColor 向纸影色灰化（v1.1.5 A/B 定版比例）。 */
    private int paperBackEffColor = 0xFFFFFDF8;
    private Listener listener;
    private int topInsetPx = 0; // 顶部安全区（状态栏高度）：页眉与正文一律画在其下方

    // GL 卷页驱动（v1.5.0）：仿真模式由 GlCurlView 承担绘制与手势，本 View
    // 退居状态源（分页/当前页/进度）。glDriven 时程序化翻页（自动阅读、
    // TTS 跟随、同步回写）一律即时切页不走 Canvas 动画——动画在 GL 层
    // 之下不可见，且 animating 标志会拦截后续翻页触发。
    private boolean glDriven = false;
    /** 页渲染锁：GL 线程经 PageProvider 调 renderPageBitmap 与 UI 线程的
     *  分页（repaginate 共用 textPaint 测宽）互斥，避免 Paint 并发使用。 */
    private final Object pageRenderLock = new Object();

    // 动画/拖动状态（滑动与仿真共用 animator/animating）
    private ValueAnimator animator;
    private float shiftX = 0f;       // 当前绘制平移（拖动或动画驱动）
    private boolean animating = false;
    /** 本轮动画是否被 cancel：ValueAnimator.cancel() 会连带触发 onAnimationEnd，
     *  靠它区分「自然结束（切页）」与「被取消（不切页）」。 */
    private boolean animCancelled = false;
    /** 首帧布局前 setContent 暂存的续读偏移：零尺寸时分页无从谈起，
     *  记下来等 onSizeChanged 首次有尺寸时用它分页，避免续读位置丢失。 */
    private int pendingOffset = -1;
    private int animDir = 0;         // -1 下一页, +1 上一页
    private float downX, downY, lastX;
    private long downTime;
    private boolean dragging = false;
    private int dragMode = 0;        // 0 未定, 1 滑动拖动, 2 仿真拖动

    // 仿真卷页状态
    private boolean curlActive = false;
    private int curlDir = 0;               // -1 下一页（卷右角）, +1 上一页（卷左角）
    private boolean curlCornerAnchor = false; // 本次拖动是否角部起拖（斜向修正用）
    private final float[] effP = new float[2]; // 斜向修正后的触点（复用缓冲）
    private final PointF curlP = new PointF(); // 触点（卷起角的镜像位置）
    private final PointF curlC = new PointF(); // 卷起角点

    // 网格曲面卷页：几何结果与网格绘制缓冲全部预分配复用；Shader 按帧创建
    private final CurlMesh.Result mesh = new CurlMesh.Result();
    private final Path stripPath = new Path();
    private final Path regionPath = new Path();
    private final Paint meshPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    /** 正面遍/纸背遍的顶点数组：非本遍顶点折叠到同行最近的本遍顶点处（退化三角形不光栅化）。 */
    private final float[] frontVerts = new float[CurlMesh.VERTS * 2];
    private final float[] backVerts = new float[CurlMesh.VERTS * 2];
    /** 逐顶点明暗颜色（drawBitmapMesh 的 colors 调制），按帧由 CurlMesh.shade 填充。 */
    private final int[] meshColors = new int[CurlMesh.VERTS];
    /** 纸背打底/压暗用的 1x1 纯色位图（颜色按帧 eraseColor）。 */
    private Bitmap solidBmp;

    // 卷页离屏页图：当前页/目标页各一张，与 View 同尺寸；内容（分页结果、
    // 标题、配色、尺寸）变化时置脏重绘，否则跨帧跨手势复用
    private Bitmap curPageBmp, targetPageBmp;
    private int bmpForCurrent = -1, bmpForTarget = -1;
    private boolean pageBitmapsDirty = true;
    private boolean curlBitmapsDisabled = false;
    private boolean layoutStateKnown = false;
    private float layoutFontSizeSp;
    private float layoutLineSpacing;
    private int layoutMarginDp;
    private boolean layoutParagraphSpacing;
    private int layoutFontFamily;

    private static final int ACTION_PREVIOUS_PAGE = 0x7F000001;
    private static final int ACTION_NEXT_PAGE = 0x7F000002;
    private static final int ACTION_READER_MENU = 0x7F000003;
    private final Paginator.Measurer measurer = new Paginator.Measurer() {
        @Override public int fitChars(String s, int start, float maxWidthPx) {
            if (start >= s.length()) return 0;
            // Paint.breakText 返回可放入宽度的字符数
            int c = textPaint.breakText(s, start, s.length(), true, maxWidthPx, null);
            return Math.max(0, c);
        }

        @Override public boolean fits(String s, int start, int end, float maxWidthPx) {
            return textPaint.measureText(s, start, end) <= maxWidthPx + 0.01f;
        }
    };

    public ReaderView(Context c) { super(c); init(); }
    private void init() {
        textPaint.setTextSize(sp(settings.fontSizeSp));
        shadowPaint.setStyle(Paint.Style.FILL);
        overlayPaint.setStyle(Paint.Style.FILL);
        foldLinePaint.setStyle(Paint.Style.STROKE);
        foldLinePaint.setStrokeWidth(1f);
        foldLinePaint.setColor(0x2E000000);
        applyColors();
    }
    private void applyColors() {
        bgColor = settings.bgColor(); fgColor = settings.fgColor();
        paperShadowTint = mixColor(bgColor, fgColor, 0.32f);
        paperHighlightTint = mixColor(bgColor, 0xFFFFFFFF, 0.66f);
        paperBackColor = mixColor(bgColor, 0xFFFFFFFF, settings.isDark() ? 0.08f : 0.28f);
        paperBackEffColor = mixColor(paperBackColor, paperShadowTint, CurlMesh.BACK_GRAY_RATIO);
        textPaint.setColor(fgColor);
        metaPaint.setColor(fgColor);
    }

    private void rememberLayoutState(ReaderSettings s) {
        layoutFontSizeSp = s.fontSizeSp;
        layoutLineSpacing = s.lineSpacing;
        layoutMarginDp = s.marginDp;
        layoutParagraphSpacing = s.paragraphSpacing;
        layoutFontFamily = s.fontFamily;
        layoutStateKnown = true;
    }

    private boolean layoutChanged(ReaderSettings s) {
        return !layoutStateKnown
                || Math.abs(layoutFontSizeSp - s.fontSizeSp) > 0.001f
                || Math.abs(layoutLineSpacing - s.lineSpacing) > 0.001f
                || layoutMarginDp != s.marginDp
                || layoutParagraphSpacing != s.paragraphSpacing
                || layoutFontFamily != s.fontFamily;
    }
    private void applyTypeface() {
        Typeface tf;
        switch (settings.fontFamily) {
            case 1: tf = Typeface.SERIF; break;
            case 2: tf = Typeface.MONOSPACE; break;
            default: tf = Typeface.DEFAULT; break;
        }
        textPaint.setTypeface(tf);
    }
    public void setListener(Listener l) { listener = l; }

    private boolean isCurl() { return settings != null && settings.pageAnim == 1; }

    /** 设置顶部安全区（状态栏高度 px）：分页高度与绘制原点都避开它，菜单呼出显示系统栏时不重叠。 */
    public void setTopInset(int px) {
        int v = Math.max(0, px);
        if (v == topInsetPx) return;
        topInsetPx = v;
        repaginate(getCurrentPageStartOffset());
    }
    public void setChapterTitle(String t) {
        chapterTitle = t == null ? "" : t;
        pageBitmapsDirty = true; // 页眉画在页图里，标题变了要重绘
        invalidate();
    }
    public void setColors(int bg, int fg) {
        bgColor = bg; fgColor = fg;
        textPaint.setColor(fg); metaPaint.setColor(fg);
        pageBitmapsDirty = true;
        invalidate();
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
    private float sp(float v) { return v * getResources().getDisplayMetrics().scaledDensity; }
    private int marginPx() { return (int) dp(settings.marginDp); }
    private int headerPx() { return (int) dp(34); }
    private int footerPx() { return (int) dp(30); }
    private int lineHeightPx() { return Math.max(1, (int) (sp(settings.fontSizeSp) * settings.lineSpacing)); }
    private int contentW() { return Math.max(0, getWidth() - marginPx() * 2); }
    private int contentH() { return Math.max(0, getHeight() - topInsetPx - headerPx() - footerPx()); }
    /** 段首缩进：两个全角字宽（按当前正文 Paint 实测）。 */
    private int indentPx() { return Math.max(0, Math.round(textPaint.measureText("　　"))); }
    /** 段距：开启时约半行高，与 Paginator 分页共用同一数值，保证不溢出页底。 */
    private int paraGapPx() { return settings.paragraphSpacing ? Math.round(lineHeightPx() * 0.5f) : 0; }

    /** 设置正文并分页，定位到包含 startOffset 的页。 */
    public void setContent(String chapterText, ReaderSettings s, int startOffset) {
        cancelAnim();
        text = chapterText == null ? "" : chapterText;
        if (s != null) settings = s;
        curlBitmapsDisabled = false;
        textPaint.setTextSize(sp(settings.fontSizeSp));
        applyTypeface();
        applyColors();
        rememberLayoutState(settings);
        repaginate(startOffset);
        updateAccessibilityDescription();
    }

    /** 更新设置；只有影响排版的字段变化时才重新分页。 */
    public void applySettings(ReaderSettings s) {
        cancelAnim();
        int off = getCurrentPageStartOffset();
        boolean needsRepaginate = s != null && layoutChanged(s);
        if (s != null) settings = s;
        textPaint.setTextSize(sp(settings.fontSizeSp));
        applyTypeface();
        applyColors();
        pageBitmapsDirty = true;
        if (needsRepaginate) {
            rememberLayoutState(settings);
            repaginate(off);
        } else {
            invalidate();
        }
        updateAccessibilityDescription();
    }

    private void repaginate(int keepOffset) {
        // v2.3.19 审查 M11：重分页前统一停动画，防动画结束把 currentPage
        // 设为旧分页的目标页越界（setTopInset/onSizeChanged 路径此前漏停）
        cancelAnim();
        synchronized (pageRenderLock) {
            repaginateLocked(keepOffset);
        }
    }

    private void repaginateLocked(int keepOffset) {
        pageBitmapsDirty = true;
        // 测宽纪律（v1.0.9）：分页测宽（breakText）与缩进测宽必须在
        // letterSpacing=0 的干净状态下进行——残留字距会被 breakText 计入
        // 而虚增测宽，是 v1.0.8 正文溢出故障的连锁源之一（见 Justify）
        textPaint.setLetterSpacing(0f);
        if (getWidth() <= 0 || getHeight() <= 0) {
            pendingOffset = keepOffset;
            pages = new ArrayList<Paginator.Page>();
            currentPage = 0;
            invalidate();
            return;
        }
        pendingOffset = -1;
        Paginator.LayoutOptions opts = new Paginator.LayoutOptions();
        opts.paraGapPx = paraGapPx();
        opts.firstLineIndentPx = indentPx();
        pages = Paginator.paginate(text, measurer, contentW(), lineHeightPx(), contentH(), opts);
        currentPage = 0;
        for (int i = 0; i < pages.size(); i++) {
            if (keepOffset >= pages.get(i).startOffset && keepOffset < Math.max(pages.get(i).endOffset, pages.get(i).startOffset + 1)) { currentPage = i; break; }
            if (keepOffset >= pages.get(i).startOffset) currentPage = i;
        }
        updateAccessibilityDescription();
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        pageBitmapsDirty = true;
        if (w != ow || h != oh) curlBitmapsDisabled = false;
        if ((w != ow || h != oh) && text != null && !text.isEmpty()) {
            // 首次有尺寸且此前零尺寸时暂存过续读偏移：用它分页而不是章首
            repaginate(pendingOffset >= 0 ? pendingOffset : getCurrentPageStartOffset());
        }
    }

    @Override protected void onDetachedFromWindow() {
        // 销毁/分离时停掉翻页动画，避免结束回调打到已分离的 View 与宿主
        cancelAnim();
        recycleBitmaps();
        super.onDetachedFromWindow();
    }

    private void recycleBitmaps() {
        if (curPageBmp != null) { curPageBmp.recycle(); curPageBmp = null; }
        if (targetPageBmp != null) { targetPageBmp.recycle(); targetPageBmp = null; }
        // v2.0.1：solidBmp 一并回收（原先漏了它，回收口径不一致；
        // ensureSolidBmp 会在下次需要时重建）
        if (solidBmp != null) { solidBmp.recycle(); solidBmp = null; }
        bmpForCurrent = -1; bmpForTarget = -1;
        pageBitmapsDirty = true;
    }

    /** 动画完成后只保留新当前页位图，降低静止阅读时的常驻内存。 */
    private void retainTargetBitmapAsCurrent() {
        if (targetPageBmp == null) {
            pageBitmapsDirty = true;
            return;
        }
        if (curPageBmp != null) curPageBmp.recycle();
        curPageBmp = targetPageBmp;
        targetPageBmp = null;
        bmpForCurrent = currentPage;
        bmpForTarget = -1;
        pageBitmapsDirty = false;
    }

    public int getCurrentPageStartOffset() {
        if (pages.isEmpty() || currentPage < 0 || currentPage >= pages.size()) return 0;
        return pages.get(currentPage).startOffset;
    }
    public int getCurrentPageIndex() { return pages.isEmpty() ? 0 : currentPage; }
    public int getPageCount() { return pages.size(); }

    /** 返回包含该字符偏移的页下标（无页返回 0）；定位逻辑与 repaginate 保持一致。 */
    public int pageIndexForOffset(int offset) {
        if (pages.isEmpty()) return 0;
        int result = 0;
        for (int i = 0; i < pages.size(); i++) {
            if (offset >= pages.get(i).startOffset && offset < Math.max(pages.get(i).endOffset, pages.get(i).startOffset + 1)) return i;
            if (offset >= pages.get(i).startOffset) result = i;
        }
        return result;
    }

    /** 跳到包含该偏移的页：切页时 invalidate 并回调 onPageChanged，返回是否切页。 */
    public boolean jumpToOffset(int offset) {
        if (pages.isEmpty()) return false;
        int target = pageIndexForOffset(offset);
        if (target == currentPage) return false;
        cancelAnim();
        currentPage = target;
        pageBitmapsDirty = true;
        updateAccessibilityDescription();
        invalidate();
        if (listener != null) listener.onPageChanged(currentPage, pages.size());
        return true;
    }

    /** GL 驱动开关：进入仿真（GL）模式时由宿主打开，离开时关闭（见字段注释）。 */
    public void setGlDriven(boolean v) {
        if (v == glDriven) return;
        glDriven = v;
        if (v) cancelAnim();
    }

    public boolean isGlDriven() { return glDriven; }

    /** 即时切页（无动画）：置当前页并走与动画翻页相同的回调/落盘链路。 */
    private boolean turnPageInstant(int target) {
        if (pages.isEmpty() || target < 0 || target >= pages.size() || target == currentPage) return false;
        cancelAnim();
        currentPage = target;
        pageBitmapsDirty = true;
        updateAccessibilityDescription();
        invalidate();
        if (listener != null) listener.onPageChanged(currentPage, pages.size());
        return true;
    }

    /**
     * 按索引置当前页（GL 侧翻页后的同步回写入口）：与 jumpToOffset 同语义
     * 但按页索引而非字符偏移。返回是否真的切了页。
     */
    public boolean setCurrentPageIndex(int idx) {
        return turnPageInstant(idx);
    }

    /**
     * 把某页按当前版式渲染成一张与 View 同尺寸的新位图（供 GL PageProvider
     * 喂纹理）。每次新建、所有权交给调用方（CurlPage.setTexture 接管回收）；
     * 与分页共用 pageRenderLock 串行化 Paint 使用。无内容/无尺寸/OOM 返回 null。
     */
    public Bitmap renderPageBitmap(int idx) {
        if (idx < 0 || idx >= pages.size() || getWidth() <= 0 || getHeight() <= 0) return null;
        synchronized (pageRenderLock) {
            try {
                Bitmap bmp = Bitmap.createBitmap(getWidth(), getHeight(), Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(bmp);
                drawPageAt(c, idx);
                return bmp;
            } catch (OutOfMemoryError e) {
                return null;
            }
        }
    }

    public boolean nextPage() {
        if (glDriven) {
            if (pages.isEmpty() || currentPage >= pages.size() - 1) return false;
            return turnPageInstant(currentPage + 1);
        }
        if (animating && animator == null) animating = false; // 标志残留但动画器已不存在：自愈，避免翻页被永久拦截
        if (animating) return true; // 动画中忽略重复触发
        if (pages.isEmpty() || currentPage >= pages.size() - 1) return false;
        if (isCurl()) startCurlAuto(-1); else startAnim(-1, 0f);
        return true;
    }
    public boolean prevPage() {
        if (glDriven) {
            if (pages.isEmpty() || currentPage <= 0) return false;
            return turnPageInstant(currentPage - 1);
        }
        if (animating && animator == null) animating = false; // 同 nextPage 的残留标志自愈
        if (animating) return true;
        if (pages.isEmpty() || currentPage <= 0) return false;
        if (isCurl()) startCurlAuto(1); else startAnim(1, 0f);
        return true;
    }

    private void cancelAnim() {
        if (animator != null) animator.cancel();
        animator = null; animating = false; shiftX = 0f; curlActive = false; dragMode = 0;
    }

    // ------------------------------------------------------------------
    // 滑动翻页动画
    // ------------------------------------------------------------------

    /** dir=-1 下一页（内容左移），dir=+1 上一页。fromShift 为拖动释放时的起始位移。 */
    private void startAnim(final int dir, float fromShift) {
        final int target = currentPage - dir; // dir=-1 -> +1 页
        if (target < 0 || target >= pages.size()) { startRebound(fromShift); return; }
        animating = true; animDir = dir; animCancelled = false;
        final float end = dir < 0 ? -getWidth() : getWidth();
        animator = ValueAnimator.ofFloat(fromShift, end);
        animator.setDuration(250);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) { shiftX = (Float) a.getAnimatedValue(); invalidate(); }
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                shiftX = 0f; animating = false; animDir = 0;
                // cancel 也会走到这里：被取消时不切页、不回调（cancelAnim 语义是放弃本次翻页）
                if (!animCancelled) {
                    currentPage = target;
                    pageBitmapsDirty = true;
                    updateAccessibilityDescription();
                    invalidate();
                    if (listener != null) listener.onPageChanged(currentPage, pages.size());
                } else {
                    invalidate();
                }
            }
            @Override public void onAnimationCancel(android.animation.Animator a) {
                animCancelled = true;
                shiftX = 0f; animating = false;
            }
        });
        animator.start();
    }
    private void startRebound(float fromShift) {
        if (fromShift == 0f) return;
        animating = true; animCancelled = false;
        animator = ValueAnimator.ofFloat(fromShift, 0f);
        animator.setDuration(180);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) { shiftX = (Float) a.getAnimatedValue(); invalidate(); }
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) { shiftX = 0f; animating = false; invalidate(); }
            @Override public void onAnimationCancel(android.animation.Animator a) { shiftX = 0f; animating = false; }
        });
        animator.start();
    }

    // ------------------------------------------------------------------
    // 仿真翻页：动画驱动（P 点插值）
    // ------------------------------------------------------------------

    /** 点按触发的整页仿真翻：P 从下角出发动画到对侧下角。 */
    private void startCurlAuto(int dir) {
        float w = getWidth(), h = getHeight();
        curlDir = dir;
        curlC.set(dir < 0 ? w : 0, h);
        curlP.set(curlC.x, curlC.y);
        curlCornerAnchor = false; // 动画路径沿底边横移，无需斜向修正
        curlActive = true;
        startCurlAnim(dir < 0 ? 0 : w, h, true, 380);
    }

    /**
     * 把 curlP 从当前位置动画到 (endX, endY)；complete 时结束切到目标页并回调，
     * 否则只是回弹到角点。动画被取消（新触摸）时不切页、直接复位。
     */
    private void startCurlAnim(float endX, float endY, final boolean complete, long duration) {
        final int target = currentPage - curlDir;
        if (complete && (target < 0 || target >= pages.size())) {
            // 无目标页：退化为回弹
            startCurlAnim(curlC.x, curlC.y, false, 180);
            return;
        }
        animating = true; animCancelled = false;
        final float sx = curlP.x, sy = curlP.y;
        final float ex = endX, ey = endY;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(duration);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                float t = (Float) a.getAnimatedValue();
                curlP.set(sx + (ex - sx) * t, sy + (ey - sy) * t);
                invalidate();
            }
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                animating = false; curlActive = false;
                // 与滑动路径一致：被 cancel 时不切页（此前注释与实现不符，cancel 实际会切页）
                if (complete && !animCancelled) {
                    currentPage = target;
                    retainTargetBitmapAsCurrent();
                    updateAccessibilityDescription();
                    invalidate();
                    if (listener != null) listener.onPageChanged(currentPage, pages.size());
                } else {
                    invalidate();
                }
            }
            @Override public void onAnimationCancel(android.animation.Animator a) {
                animCancelled = true;
                animating = false; curlActive = false; invalidate();
            }
        });
        animator.start();
    }

    /** 触点写入 curlP：角部起拖时先过斜向修正（CurlGesture.effectiveTouch），再钳制。 */
    private void setCurlTouch(float x, float y) {
        CurlGesture.effectiveTouch(curlCornerAnchor, curlC.x, curlC.y, x, y,
                getWidth(), getHeight(), effP);
        curlP.set(clampCurlX(effP[0]), clampCurlY(effP[1]));
    }

    private float clampCurlX(float x) {
        float w = getWidth();
        return Math.max(-w * 0.35f, Math.min(w * 1.35f, x));
    }
    private float clampCurlY(float y) {
        float h = getHeight();
        return Math.max(-h * 0.05f, Math.min(h * 1.05f, y));
    }

    // ------------------------------------------------------------------
    // 触摸
    // ------------------------------------------------------------------

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (pages.isEmpty()) {
            // 无内容时点击中区仍呼出菜单
            if (e.getAction() == MotionEvent.ACTION_UP && listener != null) listener.onTapZone(1);
            return true;
        }
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
                cancelAnim();
                downX = lastX = e.getX(); downY = e.getY(); downTime = System.currentTimeMillis();
                dragging = false; dragMode = 0; shiftX = 0f;
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                // v1.0.9（要求 D）：任意位置起拖——横向位移过阈值且横向占优才算
                // 拖动（中部/边缘/角落一视同仁）；竖向占优不触发翻页，
                // 阈值内松手仍走 tap 三分区（判定见 CurlGesture）
                if (!dragging && CurlGesture.isHorizontalDrag(dx, dy, dp(10))) dragging = true;
                if (dragging) {
                    if (dragMode == 0) {
                        // 首次拖动定模式：仿真开启且拖动方向有相邻页时走卷页，否则滑动跟手
                        boolean hasAdj = dx < 0 ? currentPage < pages.size() - 1 : currentPage > 0;
                        if (isCurl() && hasAdj) {
                            dragMode = 2;
                            curlDir = CurlGesture.dirForDx(dx);
                            float[] corner = CurlGesture.cornerFor(curlDir, downY, getWidth(), getHeight());
                            curlC.set(corner[0], corner[1]);
                            curlCornerAnchor = CurlGesture.isCornerAnchorBand(downY, getHeight());
                            setCurlTouch(e.getX(), e.getY());
                            curlActive = true;
                        } else {
                            dragMode = 1;
                        }
                    }
                    if (dragMode == 2) {
                        setCurlTouch(e.getX(), e.getY());
                        lastX = e.getX();
                        invalidate();
                    } else {
                        // 边界阻尼：无相邻页时位移减半
                        if ((dx < 0 && currentPage >= pages.size() - 1) || (dx > 0 && currentPage <= 0)) dx /= 2f;
                        shiftX = dx; lastX = e.getX(); invalidate();
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                long dt = Math.max(1, System.currentTimeMillis() - downTime);
                if (!dragging && CurlGesture.isTap(dx, dy, dp(10))) {
                    performClick();
                    handleTap(e.getX());
                } else if (dragging && dragMode == 2) {
                    float vel = Math.abs(dx) / dt; // px/ms
                    float progress = getWidth() > 0 ? Math.abs(curlC.x - curlP.x) / getWidth() : 0f;
                    boolean complete = progress > 0.28f || vel > 0.8f;
                    if (complete) {
                        startCurlAnim(curlC.x > getWidth() / 2f ? 0 : getWidth(), curlC.y, true, 300);
                    } else {
                        startCurlAnim(curlC.x, curlC.y, false, 220);
                    }
                } else if (dragging) {
                    float vel = Math.abs(dx) / dt; // px/ms
                    boolean complete = Math.abs(dx) > getWidth() / 4f || vel > 0.8f;
                    if (complete && dx < 0) { if (!tryAnimFromDrag(-1)) startRebound(shiftX); }
                    else if (complete && dx > 0) { if (!tryAnimFromDrag(1)) startRebound(shiftX); }
                    else startRebound(shiftX);
                }
                dragging = false; dragMode = 0;
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                if (dragging && dragMode == 2 && curlActive) {
                    startCurlAnim(curlC.x, curlC.y, false, 200);
                } else if (dragging) {
                    startRebound(shiftX);
                }
                dragging = false; dragMode = 0;
                return true;
        }
        return super.onTouchEvent(e);
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.TextView");
        info.setText(accessibilityPageText());
        if (currentPage > 0) {
            info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                    ACTION_PREVIOUS_PAGE, "上一页"));
        }
        if (currentPage + 1 < pages.size()) {
            info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                    ACTION_NEXT_PAGE, "下一页"));
        }
        info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                ACTION_READER_MENU, "阅读菜单"));
    }

    @Override
    public boolean performAccessibilityAction(int action, android.os.Bundle arguments) {
        if (action == ACTION_PREVIOUS_PAGE) return prevPage();
        if (action == ACTION_NEXT_PAGE) return nextPage();
        if (action == ACTION_READER_MENU) {
            if (listener != null) listener.onTapZone(1);
            return true;
        }
        return super.performAccessibilityAction(action, arguments);
    }

    private void updateAccessibilityDescription() {
        setContentDescription(accessibilityPageText());
    }

    private String accessibilityPageText() {
        if (pages.isEmpty()) return "正文暂无内容";
        Paginator.Page page = pages.get(currentPage);
        int end = Math.min(text.length(), Math.min(page.endOffset, page.startOffset + 240));
        String body = text.substring(page.startOffset, Math.max(page.startOffset, end))
                .replace('\n', ' ').trim();
        return "第 " + (currentPage + 1) + " 页，共 " + pages.size() + " 页。" + body;
    }

    private boolean tryAnimFromDrag(int dir) {
        int target = currentPage - dir;
        if (target < 0 || target >= pages.size()) return false;
        startAnim(dir, shiftX);
        return true;
    }

    private void handleTap(float x) {
        float w = getWidth();
        if (x < w / 3f) {
            if (!prevPage() && listener != null) listener.onTapZone(0);
            // 已在第一页时把 zone 0 交给上层（可用于切上一章由 Activity 决定——此处仅回调）
        } else if (x > w * 2f / 3f) {
            if (!nextPage() && listener != null) listener.onTapZone(2);
        } else {
            if (listener != null) listener.onTapZone(1);
        }
    }

    // ------------------------------------------------------------------
    // 绘制
    // ------------------------------------------------------------------

    @Override protected void onDraw(Canvas canvas) {
        canvas.drawColor(bgColor);
        if (pages.isEmpty()) {
            metaPaint.setTextSize(sp(15));
            metaPaint.setAlpha(140);
            String msg = "暂无内容";
            float tw = metaPaint.measureText(msg);
            canvas.drawText(msg, (getWidth() - tw) / 2f, getHeight() / 2f, metaPaint);
            metaPaint.setAlpha(255);
            return;
        }
        if (curlActive) {
            drawCurl(canvas);
            return;
        }
        drawPageWithMeta(canvas, currentPage, shiftX);
        if (shiftX < 0 && currentPage + 1 < pages.size()) drawPageWithMeta(canvas, currentPage + 1, shiftX + getWidth());
        if (shiftX > 0 && currentPage - 1 >= 0) drawPageWithMeta(canvas, currentPage - 1, shiftX - getWidth());
    }

    private void drawPageWithMeta(Canvas canvas, int idx, float dx) {
        canvas.save();
        canvas.translate(dx, 0);
        drawPageAt(canvas, idx);
        canvas.restore();
    }

    /**
     * 在当前画布变换下、原点处绘制某页完整内容（背景 + 正文 + 页眉页脚），
     * 不做 save/restore，调用方负责变换与配平。滑动（translate 后）、
     * 仿真（离屏页图渲染 / 反射矩阵兜底）共用。
     */
    private void drawPageAt(Canvas canvas, int idx) {
        if (idx < 0 || idx >= pages.size()) return;
        // 背景（相邻页也要铺满，避免拖动时透出旧背景）
        canvas.drawColor(bgColor);
        Paginator.Page p = pages.get(idx);
        float x = marginPx();
        float y = topInsetPx + headerPx() + sp(settings.fontSizeSp); // 首行基线
        float lh = lineHeightPx();
        int gap = paraGapPx();
        for (Paginator.Line ln : p.lines) {
            if (ln.end > ln.start) {
                // 两端对齐（v1.0.7 提出；v1.0.9 按平台真实语义重写）：非段末行
                // 把剩余宽度均摊进字距使满行撑满版心；段末行左对齐自然收尾。
                // 计算走 Justify：setLetterSpacing 的单位是 em 而非 px——
                // v1.0.8 把 px 直传使字距被放大 textSize 倍、整行溢出切字；
                // 测宽前先清零字距，避免上一行残留污染本行 measureText；
                // 单 gap 超上限则放弃对齐。可用宽与绘制 x 按行缩进扣减/偏移。
                float lx = x + ln.indentPx;
                float avail = contentW() - ln.indentPx;
                float spacingEm = 0f;
                int n = Justify.glyphCount(text, ln.start, ln.end);
                if (!ln.paraLast && n > 1) {
                    textPaint.setLetterSpacing(0f);
                    float w = textPaint.measureText(text, ln.start, ln.end);
                    spacingEm = Justify.letterSpacingEm(w, avail, n, textPaint.getTextSize());
                }
                textPaint.setLetterSpacing(spacingEm);
                canvas.drawText(text, ln.start, ln.end, lx, y, textPaint);
            }
            y += lh;
            // 段距：与 Paginator 分页共用 paraGapPx()，分页时已计入页高
            if (ln.paraLast) y += gap;
        }
        textPaint.setLetterSpacing(0f); // 复位：分页测宽（breakText）必须在无字距下进行
        // 页眉：章节标题（左上，小字弱化）
        metaPaint.setTextSize(sp(11));
        metaPaint.setAlpha(120);
        if (!chapterTitle.isEmpty()) canvas.drawText(chapterTitle, x, topInsetPx + dp(20), metaPaint);
        // 页脚：页码 x/y（右下）
        String pg = (idx + 1) + "/" + pages.size();
        float tw = metaPaint.measureText(pg);
        canvas.drawText(pg, getWidth() - marginPx() - tw, getHeight() - dp(10), metaPaint);
        metaPaint.setAlpha(255);
    }

    // ------------------------------------------------------------------
    // 仿真卷页绘制（离屏页图 + 几何合成）
    // ------------------------------------------------------------------

    /** 确保当前页/目标页的离屏页图就绪（脏或页号变了才重绘）。失败（OOM）时回收并回落直绘。 */
    private void ensureCurlBitmaps(int targetIdx) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || curlBitmapsDisabled) return;
        try {
            if (curPageBmp == null || curPageBmp.getWidth() != w || curPageBmp.getHeight() != h) {
                if (curPageBmp != null) curPageBmp.recycle();
                curPageBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                bmpForCurrent = -1;
            }
            if (targetPageBmp == null
                    || targetPageBmp.getWidth() != w || targetPageBmp.getHeight() != h) {
                if (targetPageBmp != null) targetPageBmp.recycle();
                targetPageBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                bmpForTarget = -1;
            }
            if (pageBitmapsDirty || bmpForCurrent != currentPage) {
                Canvas c = new Canvas(curPageBmp);
                drawPageAt(c, currentPage);
                bmpForCurrent = currentPage;
            }
            if (pageBitmapsDirty || bmpForTarget != targetIdx) {
                Canvas c = new Canvas(targetPageBmp);
                drawPageAt(c, targetIdx);
                bmpForTarget = targetIdx;
            }
            pageBitmapsDirty = false;
        } catch (OutOfMemoryError error) {
            recycleBitmaps();
            curlBitmapsDisabled = true;
        }
    }

    /** 画一页内容：有离屏图用图（快路径），没有则直绘（兜底）。 */
    private void drawPageContent(Canvas canvas, int idx, Bitmap bmp) {
        if (bmp != null) canvas.drawBitmap(bmp, 0, 0, bitmapPaint);
        else drawPageAt(canvas, idx);
    }

    /**
     * 卷页绘制分发：优先网格曲面；几何未成立（P≈C）时只画当前页；
     * OOM 熔断（curlBitmapsDisabled）时回落 v1.0.8 平面折叠路径。
     */
    private void drawCurl(Canvas canvas) {
        int target = currentPage - curlDir;
        if (target < 0 || target >= pages.size()) {
            drawPageAt(canvas, currentPage);
            return;
        }
        if (!curlBitmapsDisabled) {
            CurlMesh.compute(mesh, getWidth(), getHeight(), curlC.x, curlC.y, curlP.x, curlP.y);
            if (mesh.valid) {
                ensureCurlBitmaps(target);
                if (!curlBitmapsDisabled && curPageBmp != null) {
                    drawCurlMesh(canvas, target);
                    return;
                }
                // ensure 过程中刚触发 OOM 熔断：落到平面折叠（位图已回收，
                // drawPageContent 会自动直绘兜底）
            } else {
                // P 与角点重合（尚未卷起）：只画当前页，不花屏
                drawPageAt(canvas, currentPage);
                return;
            }
        }
        drawCurlFlat(canvas, target);
    }

    /**
     * 网格曲面合成（v1.2.0；v1.4.0 换无筒弯页曲面）：被卷材料恒为
     * 当前页，目标页永远是底层。下一页方向：当前页从右角弯走、
     * 逐行露出下一页；上一页方向：当前页从左角剥离、上一页在
     * 让出的区域平铺展开。
     *
     * <p>绘制顺序：底层目标页 → 当前页未翻平坦区（裁剪跟随切线
     * tangentT，BendFold 口径）→ 弯页的投影 → 正面弯曲段 → 纸背
     * 弯曲段 → 已翻平铺段。纸背两段各走「纸色打底 → 镜像内容 →
     * 极薄压暗」三遍（平铺段 FLAT_ALPHA、弯曲段 BACK_ALPHA）。
     * 顺序由遮挡关系决定，见 {@link CurlMesh} 类注释：平铺段起点在
     * 弧末端 θ=Θ 处，投影 φB=tangentT−R·sinΘ，落在正面弯曲段投影
     * [tangentT−R, tangentT] 内部 0.357R 处，两段在 [φB, tangentT]
     *（宽 0.643R）重叠；平铺段 z 自 R·(1−cosΘ)≈1.766R 起沿 40° 斜
     * 面继续升高，在重叠区恒高于正面段（z≤R·(1−cosΘ)），因此平铺
     * 段 z 最高，必须最后画。v1.4.0 曾把它画在最前、正面遍（白底
     * 不透明）后画盖住它，真机录屏上同一竖带内正向字＋镜像字＋
     * 目标页三层叠印，根因即在此；不要把平铺遍移回前面。
     * 每遍用一份顶点数组：非本遍顶点折叠到同行最近的本遍顶点，
     * 含异类顶点的单元退化成边界细条，各遍在分界处严丝合缝；
     * 平坦区顶点在正面遍同样折叠（已由裁剪直绘承担），避免正面
     * 遍把平坦区重画一遍盖住平铺段。</p>
     */
    private void drawCurlMesh(Canvas canvas, int target) {
        drawPageContent(canvas, target, targetPageBmp);
        if (mesh.flatCount >= 3) {
            fillPath(regionPath, mesh.flatX, mesh.flatY, mesh.flatCount);
            canvas.save();
            canvas.clipPath(regionPath);
            drawPageContent(canvas, currentPage, curPageBmp);
            canvas.restore();
        }
        drawRollShadow(canvas, mesh, true);
        fillMeshColors();
        ensureSolidBmp();
        // 正面弯曲段（不含平坦区）
        buildPassVerts(frontVerts, PASS_FRONT);
        meshPaint.setAlpha(255);
        canvas.drawBitmapMesh(curPageBmp, CurlMesh.COLS, CurlMesh.ROWS,
                frontVerts, 0, meshColors, 0, meshPaint);
        // 纸背弯曲段（镜像文字由曲面折返的几何自然产生）
        drawBackPass(canvas, PASS_BACK_ROLL);
        // 已翻平铺段（z 最高，最后画：见类注释；v1.4.0 画在最前被
        // 正面遍盖住，是真机三层叠印的根因，勿移回）
        drawBackPass(canvas, PASS_FLAT);
        meshPaint.setAlpha(255);
    }

    /** 纸背一遍：灰化纸色打底（不透明，防底层文字透印压叠）→ 内容 → 极薄压暗罩。 */
    private void drawBackPass(Canvas canvas, int pass) {
        buildPassVerts(backVerts, pass);
        if (solidBmp != null) {
            solidBmp.eraseColor(paperBackEffColor);
            meshPaint.setAlpha(255);
            canvas.drawBitmapMesh(solidBmp, CurlMesh.COLS, CurlMesh.ROWS,
                    backVerts, 0, null, 0, meshPaint);
        }
        meshPaint.setAlpha(pass == PASS_FLAT
                ? CurlMesh.FLAT_ALPHA : CurlMesh.BACK_ALPHA);
        canvas.drawBitmapMesh(curPageBmp, CurlMesh.COLS, CurlMesh.ROWS,
                backVerts, 0, meshColors, 0, meshPaint);
        if (solidBmp != null) {
            solidBmp.eraseColor(withAlpha(paperShadowTint, CurlMesh.BACK_TINT_ALPHA));
            meshPaint.setAlpha(255);
            canvas.drawBitmapMesh(solidBmp, CurlMesh.COLS, CurlMesh.ROWS,
                    backVerts, 0, null, 0, meshPaint);
        }
    }

    private static final int PASS_FRONT = 0;
    private static final int PASS_BACK_ROLL = 1;
    private static final int PASS_FLAT = 2;

    /** 逐顶点明暗颜色：CurlMesh.shade（0..1）→ 灰阶调制色（纸背/正面共用）。 */
    private void fillMeshColors() {
        for (int i = 0; i < CurlMesh.VERTS; i++) {
            int g = Math.round(mesh.shade[i] * 255f);
            if (g < 0) g = 0; else if (g > 255) g = 255;
            meshColors[i] = 0xFF000000 | (g << 16) | (g << 8) | g;
        }
    }

    /**
     * 生成一遍绘制用的顶点数组：属于本遍的顶点保留曲面位置，其余
     * 顶点折叠到同一网格行内最近的本遍顶点位置（整行无本遍顶点时
     * 全部折叠到行首一点，整行退化不光栅化）。
     */
    private void buildPassVerts(float[] dst, int pass) {
        int cols = CurlMesh.COLS + 1;
        for (int j = 0; j <= CurlMesh.ROWS; j++) {
            int row = j * cols;
            // 本行最近本遍顶点的列号（左右各扫一遍取近者）
            int prev = -1;
            int[] near = passNearScratch;
            for (int i = 0; i < cols; i++) {
                if (isPassVert(row + i, pass)) prev = i;
                near[i] = prev;
            }
            int next = -1;
            for (int i = cols - 1; i >= 0; i--) {
                if (isPassVert(row + i, pass)) next = i;
                int l = near[i];
                int chosen;
                if (l < 0) chosen = next;
                else if (next < 0) chosen = l;
                else chosen = (i - l <= next - i) ? l : next;
                if (chosen < 0) chosen = 0; // 整行无本遍顶点：折叠到行首
                int src = (row + chosen) * 2;
                dst[(row + i) * 2] = mesh.verts[src];
                dst[(row + i) * 2 + 1] = mesh.verts[src + 1];
            }
        }
    }

    /**
     * 顶点归属：正面遍只收已弯起的正面（平坦区不入遍）；纸背弯曲
     * 遍只收弯曲区内的纸背（s&lt;=bendS）；已翻平铺段（s&gt;bendS）
     * 单列一遍。无筒模型无回落段，每个已弯顶点恰属一遍。
     */
    private boolean isPassVert(int idx, int pass) {
        float s = mesh.arcS[idx];
        switch (pass) {
            case PASS_FRONT:
                return mesh.facing[idx] == CurlMesh.FACE_FRONT && s > 0.001f;
            case PASS_BACK_ROLL:
                return mesh.facing[idx] == CurlMesh.FACE_BACK
                        && s <= mesh.bendS;
            case PASS_FLAT:
                return s > mesh.bendS;
            default:
                return false;
        }
    }

    private final int[] passNearScratch = new int[CurlMesh.COLS + 1];

    private void ensureSolidBmp() {
        if (solidBmp == null) {
            try {
                solidBmp = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
            } catch (OutOfMemoryError error) {
                solidBmp = null;
            }
        }
    }

    /**
     * 弯页的投影（v1.4.0 按无筒几何重新标定）：弯起的纸在底层页上
     * 投下柔和的影——轮廓线（θ=π/2、投影最小处）内侧最暗、向平坦
     * 区一侧渐隐；另在切线处压一道根部接触影，让弯曲段看起来从
     * 页面上「长出来」，平铺段不显浮空。
     *
     * <p>标定依据（离线渲染台实验实测教训）：阴影长度保持现行卷径
     * 的绝对量级，取 3.2·r（720 宽、r 达上限时 ≈127px），不随弯曲
     * 半径 R 放大——实验首轮按 R 同比放大到约 317px，A/D 帧平坦区
     * 被一条宽灰带罩住，那是标定问题而非几何问题。峰值 alpha
     * 0x59，低于圆柱版的 0x7A：平铺段大面积贴近页面、影宜轻。
     * 根部接触影宽 0.4·R（随弯曲尺度）、峰值 0x47（沿用旧口径）。</p>
     */
    private void drawRollShadow(Canvas canvas, CurlMesh.Result m, boolean flatContact) {
        CurlRoll.Result r = m.roll;
        float rad = r.radius;
        float silT = m.silhouetteT; // 轮廓线：弯曲区投影最小处
        float shadowLen = Math.max(rad * 3.2f, dp(12));
        float inner = silT - rad * 0.8f;
        float ax = r.mx + inner * r.nx;
        float ay = r.my + inner * r.ny;
        float bx = r.mx + (silT + shadowLen) * r.nx;
        float by = r.my + (silT + shadowLen) * r.ny;
        LinearGradient grad = new LinearGradient(ax, ay, bx, by,
                withAlpha(paperShadowTint, 0x59), withAlpha(paperShadowTint, 0),
                Shader.TileMode.CLAMP);
        shadowPaint.setShader(grad);
        canvas.save();
        // 只落在轮廓线前后的影带内，避免渐变钳制把暗色拖满整页
        clipHalfT(canvas, r, inner - 1f, true);
        clipHalfT(canvas, r, silT + shadowLen, false);
        canvas.drawRect(0, 0, getWidth(), getHeight(), shadowPaint);
        canvas.restore();
        shadowPaint.setShader(null);
        if (flatContact && m.flatCount >= 3) {
            float cx = r.mx + m.tangentT * r.nx;
            float cy = r.my + m.tangentT * r.ny;
            float ex = r.mx + (m.tangentT + m.bendRadius * 0.4f) * r.nx;
            float ey = r.my + (m.tangentT + m.bendRadius * 0.4f) * r.ny;
            LinearGradient cg = new LinearGradient(cx, cy, ex, ey,
                    withAlpha(paperShadowTint, 0x47), withAlpha(paperShadowTint, 0),
                    Shader.TileMode.CLAMP);
            shadowPaint.setShader(cg);
            fillPath(regionPath, m.flatX, m.flatY, m.flatCount);
            canvas.save();
            canvas.clipPath(regionPath);
            canvas.drawRect(0, 0, getWidth(), getHeight(), shadowPaint);
            canvas.restore();
            shadowPaint.setShader(null);
        }
    }

    /** 以法线坐标 t 钳制画布：keepAbove=true 留 t&gt;=bound，否则留 t&lt;=bound。 */
    private void clipHalfT(Canvas canvas, CurlRoll.Result r, float bound, boolean keepAbove) {
        // 半平面与页面矩形的交多边形作 clip：过 M+bound·n 作折线平行线，
        // 取页面四角中在保留侧的角 + 交点。页面矩形角固定 4 个，手工构造。
        float w = getWidth(), h = getHeight();
        float[] px = {0, w, w, 0};
        float[] py = {0, 0, h, h};
        stripPath.rewind();
        boolean started = false;
        for (int i = 0; i < 4; i++) {
            float curx = px[i], cury = py[i];
            float nxtx = px[(i + 1) % 4], nxty = py[(i + 1) % 4];
            float dc = (curx - r.mx) * r.nx + (cury - r.my) * r.ny;
            float dn = (nxtx - r.mx) * r.nx + (nxty - r.my) * r.ny;
            boolean curIn = keepAbove ? dc >= bound : dc <= bound;
            boolean nxtIn = keepAbove ? dn >= bound : dn <= bound;
            if (curIn) {
                if (!started) { stripPath.moveTo(curx, cury); started = true; }
                else stripPath.lineTo(curx, cury);
            }
            if (curIn != nxtIn) {
                float t = (bound - dc) / (dn - dc);
                float ix = curx + (nxtx - curx) * t;
                float iy = cury + (nxty - cury) * t;
                if (!started) { stripPath.moveTo(ix, iy); started = true; }
                else stripPath.lineTo(ix, iy);
            }
        }
        // 整页都在保留侧时多边形即页面矩形；整页在外侧时路径为空，
        // clip 空路径 = 处处不画（不能跳过 clip，否则渐变会铺满屏）
        if (started) stripPath.close();
        canvas.clipPath(stripPath);
    }


    private static void fillPath(Path path, float[] xs, float[] ys, int n) {
        path.rewind();
        if (n <= 0) return;
        path.moveTo(xs[0], ys[0]);
        for (int i = 1; i < n; i++) path.lineTo(xs[i], ys[i]);
        path.close();
    }

    /** v1.0.8 平面折叠路径（OOM 熔断回落）：折痕镜像 flap + 渐变模拟卷轴。 */
    private void drawCurlFlat(Canvas canvas, int target) {
        PageCurlGeometry.Result g = PageCurlGeometry.compute(
                getWidth(), getHeight(), curlC.x, curlC.y, curlP.x, curlP.y);
        if (g == null || !g.valid) {
            // P 与角点重合（尚未卷起）：只画当前页，不花屏
            drawPageAt(canvas, currentPage);
            return;
        }
        if (g.fullCover) {
            drawPageAt(canvas, target);
            return;
        }
        ensureCurlBitmaps(target);
        Path region = pathOf(g.regionX, g.regionY);
        Path flap = pathOf(g.flapX, g.flapY);
        Matrix reflect = new Matrix();
        reflect.setValues(new float[]{g.ra, g.rb, g.rc, g.rb, g.re, g.rf, 0, 0, 1});
        if (curlDir < 0) {
            // 下一页：底层整页目标页 -> 卷页在目标页上的投影 -> 当前页裁掉 R
            // -> flap（当前页纸背：镜像文字 + 纸色透印 + 圆柱渐变）
            drawPageContent(canvas, target, targetPageBmp);
            drawFlatShadow(canvas, g, region, true);
            canvas.save();
            canvas.clipOutPath(region);
            drawPageContent(canvas, currentPage, curPageBmp);
            canvas.restore();
            drawFlap(canvas, g, flap, reflect, currentPage, curPageBmp, 0x30);
        } else {
            // 上一页：底层当前页 -> R 区是翻入页的纸背（上一页内容 + 强纸色罩）
            // -> flap 在当前页上的投影 -> flap（上一页正面反射）
            drawPageContent(canvas, currentPage, curPageBmp);
            canvas.save();
            canvas.clipPath(region);
            drawPageContent(canvas, target, targetPageBmp);
            overlayPaint.setColor(withAlpha(bgColor, 0x99));
            canvas.drawPath(region, overlayPaint);
            canvas.restore();
            drawFlatShadow(canvas, g, region, false);
            drawFlap(canvas, g, flap, reflect, target, targetPageBmp, 0x1A);
        }
    }

    /**
     * 卷页投影：柔和的渐变暗影。
     * towardCorner=true（下一页）：影落在被揭开的目标页上，clip 在 R 内，
     * 折痕处最暗、向角点 C 渐隐；false（上一页）：影落在当前页上、flap 的
     * 一侧，clip 在 R 外，折痕处最暗、向触点 P 渐隐。
     */
    private void drawFlatShadow(Canvas canvas, PageCurlGeometry.Result g, Path region, boolean towardCorner) {
        float ex = towardCorner ? curlC.x : curlP.x;
        float ey = towardCorner ? curlC.y : curlP.y;
        LinearGradient grad = new LinearGradient(g.mx, g.my, ex, ey,
                0x4D000000, 0x00000000, Shader.TileMode.CLAMP);
        shadowPaint.setShader(grad);
        canvas.save();
        if (towardCorner) canvas.clipPath(region);
        else canvas.clipOutPath(region);
        canvas.drawRect(0, 0, getWidth(), getHeight(), shadowPaint);
        canvas.restore();
        shadowPaint.setShader(null);
    }

    /**
     * 翻起的纸 flap：clip 到 flap 后用反射矩阵画纸面（纸背即镜像文字），
     * 再叠纸色透印与圆柱卷轴明暗渐变（折痕暗 → 卷面高光 → 外缘暗，
     * 沿法线从折痕采样到触点 P），最后描折痕线。
     */
    private void drawFlap(Canvas canvas, PageCurlGeometry.Result g, Path flap, Matrix reflect,
                          int pageIdx, Bitmap bmp, int tintAlpha) {
        canvas.save();
        canvas.clipPath(flap);
        canvas.concat(reflect);
        drawPageContent(canvas, pageIdx, bmp);
        canvas.restore();
        canvas.save();
        canvas.clipPath(flap);
        overlayPaint.setColor(withAlpha(bgColor, tintAlpha));
        canvas.drawPath(flap, overlayPaint);
        LinearGradient grad = new LinearGradient(g.mx, g.my, curlP.x, curlP.y,
                new int[]{0x4A000000, 0x14FFFFFF, 0x0A000000, 0x59000000},
                new float[]{0f, 0.32f, 0.72f, 1f}, Shader.TileMode.CLAMP);
        shadowPaint.setShader(grad);
        canvas.drawPath(flap, shadowPaint);
        shadowPaint.setShader(null);
        canvas.restore();
        if (g.hasFoldSeg) {
            canvas.drawLine(g.segX1, g.segY1, g.segX2, g.segY2, foldLinePaint);
        }
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    private static int mixColor(int from, int to, float ratio) {
        float f = Math.max(0f, Math.min(1f, ratio));
        int a = Math.round(Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * f);
        int r = Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * f);
        int g = Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * f);
        int b = Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * f);
        return Color.argb(a, r, g, b);
    }

    private static Path pathOf(float[] xs, float[] ys) {
        Path path = new Path();
        if (xs == null || xs.length == 0) return path;
        path.moveTo(xs[0], ys[0]);
        for (int i = 1; i < xs.length; i++) path.lineTo(xs[i], ys[i]);
        path.close();
        return path;
    }
}
