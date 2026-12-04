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
 * <p>仿真卷页（圆柱卷曲）：几何由 {@link CurlRoll} 纯函数
 * 计算——纸面按弧长守恒卷到一个圆柱卷轴上（卷径随拖动深度连续变化，
 * 转过 90° 后显示纸背、超一圈垂落），绘制层逐条带合成：底层页 →
 * 未卷平坦区（裁剪跟随卷的切线）→ 卷的投影 → 条带（正面原图 / 纸背
 * 淡镜像文字 + 整张卷面连续明暗）。当前页/目标页先各渲染到一张离屏 Bitmap
 * （内容不变时缓存复用），每帧无文本重排。v1.0.8 的平面折叠
 * （{@link PageCurlGeometry}）保留为 OOM 熔断时的回落路径。</p>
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
    private Listener listener;
    private int topInsetPx = 0; // 顶部安全区（状态栏高度）：页眉与正文一律画在其下方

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

    // 圆柱卷曲：几何结果与条带绘制缓冲全部预分配复用；Shader 按帧创建
    private final CurlRoll.Result roll = new CurlRoll.Result();
    private final Path stripPath = new Path();
    private final Path stripExactPath = new Path();
    private final Path regionPath = new Path();
    private final Matrix stripMatrix = new Matrix();
    private final float[] polySrc = new float[6];
    private final float[] polyDst = new float[6];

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
        // v1.1.5：纸背底在原口径上再向纸影色（暖灰）压 0.16——纸背内容
        // alpha 已大幅提高（墨色变实），靠底色灰暖 + 镜像维持「这是纸背」
        // 的观感，而不是靠把字整体压灰。
        paperBackColor = mixColor(
                mixColor(bgColor, 0xFFFFFFFF, settings.isDark() ? 0.08f : 0.28f),
                paperShadowTint, 0.16f);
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

    public boolean nextPage() {
        if (animating && animator == null) animating = false; // 标志残留但动画器已不存在：自愈，避免翻页被永久拦截
        if (animating) return true; // 动画中忽略重复触发
        if (pages.isEmpty() || currentPage >= pages.size() - 1) return false;
        if (isCurl()) startCurlAuto(-1); else startAnim(-1, 0f);
        return true;
    }
    public boolean prevPage() {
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
     * 卷页绘制分发：优先圆柱卷曲；几何未成立（P≈C）时只画当前页；
     * OOM 熔断（curlBitmapsDisabled）时回落 v1.0.8 平面折叠路径。
     */
    private void drawCurl(Canvas canvas) {
        int target = currentPage - curlDir;
        if (target < 0 || target >= pages.size()) {
            drawPageAt(canvas, currentPage);
            return;
        }
        if (!curlBitmapsDisabled) {
            CurlRoll.compute(roll, getWidth(), getHeight(), curlC.x, curlC.y, curlP.x, curlP.y);
            if (roll.valid) {
                ensureCurlBitmaps(target);
                if (!curlBitmapsDisabled) {
                    drawCurlRoll(canvas, target);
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
     * 圆柱卷曲合成：底层页 → 未卷平坦区（裁剪跟随卷的切线，即
     * {@link CurlRoll} 的 tangentT，而不是旧的直线折痕）→ 卷在底层页
     * 上的柔和投影 → 逐条带绘制卷体（后卷的条带在外层，纸色底由
     * 条带自身先铺，v1.1.4 起不再有整层铺底与残影层）。
     */
    private void drawCurlRoll(Canvas canvas, int target) {
        CurlRoll.Result r = roll;
        int liftedIdx = curlDir < 0 ? currentPage : target;
        Bitmap liftedBmp = curlDir < 0 ? curPageBmp : targetPageBmp;
        if (curlDir < 0) {
            // 下一页：底层整页目标页 -> 当前页未卷平坦区 -> 投影 -> 卷体
            drawPageContent(canvas, target, targetPageBmp);
            if (r.flatCount >= 3) {
                fillPath(regionPath, r.flatX, r.flatY, r.flatCount);
                canvas.save();
                canvas.clipPath(regionPath);
                drawPageContent(canvas, currentPage, curPageBmp);
                canvas.restore();
            }
        } else {
            // 上一页：底层当前页（不透明）-> 投影 -> 卷体（上一页材料）。
            // v1.1.4 删除 v1.1.3 的「残影层」：它按平面折叠的折线反射把
            // 翻入页内容铺满整个材料区原位，与卷曲条带的实际投影位置
            // 不重合，条带未覆盖处就剩一层半透明镜像字压在当前页正文
            // 上（下角上翻截图里整块平灰板 + 文字压叠的主因之一）。
            // 纸背观感由条带自身的镜像绘制（alpha 128）承担，不再叠层。
            drawPageContent(canvas, currentPage, curPageBmp);
        }
        // v1.1.4 删除整层纸背铺底（drawRollPaperSurface）：它把材料区
        // 多边形逐顶点映射后直连成片，投影折叠时覆盖范围与条带实际
        // 覆盖不一致，多出的部分就是拖深时那条无字空白灰带。纸色底
        // 改由每条条带在自身裁剪区内先铺（见 drawRollStrips），覆盖
        // 范围与内容严格一致。
        drawRollShadow(canvas, r, curlDir < 0);
        drawRollStrips(canvas, r, liftedIdx, liftedBmp);
    }

    /**
     * 卷的投影：卷体在底层页上投下柔和的影——贴卷侧最暗、向外渐隐；
     * 下一页时另在平坦区与卷的接触线处压一道根部影。
     */
    private void drawRollShadow(Canvas canvas, CurlRoll.Result r, boolean flatContact) {
        float rad = r.radius;
        float silT = r.tangentT - rad; // 卷在被卷侧的轮廓线
        // v1.1.3：投影加长加深——旧版长 0.9r、峰值 alpha 0x55，底层页上
        // 几乎看不见卷的投影，卷带像贴在页面的灰布帘。
        float shadowLen = rad * 1.5f + dp(16);
        float ax = r.mx + (silT - shadowLen) * r.nx;
        float ay = r.my + (silT - shadowLen) * r.ny;
        float bx = r.mx + silT * r.nx;
        float by = r.my + silT * r.ny;
        LinearGradient grad = new LinearGradient(ax, ay, bx, by,
                withAlpha(paperShadowTint, 0), withAlpha(paperShadowTint, 0x7A),
                Shader.TileMode.CLAMP);
        shadowPaint.setShader(grad);
        canvas.save();
        // 只落在轮廓线外侧（底层页可见区），避免压到卷体与平坦区
        clipHalfT(canvas, r, silT + 1f, false);
        canvas.drawRect(0, 0, getWidth(), getHeight(), shadowPaint);
        canvas.restore();
        shadowPaint.setShader(null);
        if (flatContact && r.flatCount >= 3) {
            float cx = r.mx + r.tangentT * r.nx;
            float cy = r.my + r.tangentT * r.ny;
            float ex = r.mx + (r.tangentT + rad * 0.4f) * r.nx;
            float ey = r.my + (r.tangentT + rad * 0.4f) * r.ny;
            LinearGradient cg = new LinearGradient(cx, cy, ex, ey,
                    withAlpha(paperShadowTint, 0x47), withAlpha(paperShadowTint, 0),
                    Shader.TileMode.CLAMP);
            shadowPaint.setShader(cg);
            fillPath(regionPath, r.flatX, r.flatY, r.flatCount);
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

    /** 纸背压暗罩 alpha（v1.1.5：0x30 → 0x10，只留一丝背侧不受光的暗示）。 */
    private static final int BACK_SHADE_ALPHA = 0x10;

    /**
     * 逐条带绘制卷体：每条带把材料多边形按投影插值映射成屏幕裁剪区，
     * 再用仿射（正面同向 / 纸背在弧长向反向，即镜像）画页图切片。
     * 所有条带共用屏幕空间连续光带，避免逐带明暗形成横向色阶。
     *
     * <p>v1.1.5 改为四遍分层绘制（全部条带先铺底、再内容、再光带、
     * 最后纸背压暗）。旧版逐条带交错绘制时，条带多边形端点外扩
     * 0.75px 的重叠区里 alpha 内容被二次合成，在每条带边界压出周期
     * 深线（渲染台 B 帧实测约 3.5px 一条）；且下一条带的不透明底会
     * 盖掉上一条带边界处已画好的压暗/光带。分层后：不透明底仍用
     * 外扩路径防露缝，内容/光带/压暗一律用精确路径——相邻条带共享
     * 边界（CurlRoll 保证 t1[i]==t0[i+1]）严格拼接，alpha 既不重叠
     * 二次合成、也不被后画的底覆盖。</p>
     */
    private void drawRollStrips(Canvas canvas, CurlRoll.Result r, int pageIdx, Bitmap bmp) {
        LinearGradient surfaceShade = paperSurfaceGradient(r);
        // 第一遍：不透明底（外扩路径防露缝；正面=页底色、纸背=纸背色）。
        // 底与内容覆盖同界，底层页文字不会从翻起部分透出形成压叠。
        for (int i = 0; i < r.stripCount; i++) {
            if (r.stripPolyCount[i] < 3) continue;
            buildStripPath(stripPath, r, i, 0.75f);
            overlayPaint.setColor(r.back[i] ? paperBackColor : bgColor);
            canvas.drawPath(stripPath, overlayPaint);
        }
        // 第二遍：内容（精确路径裁剪）。纸背内容以较高 alpha 压在纸背
        // 底上，笔画墨色保持实，透印感来自镜像 + 底色灰暖而非整体灰化。
        for (int i = 0; i < r.stripCount; i++) {
            if (r.stripPolyCount[i] < 3) continue;
            buildStripPath(stripExactPath, r, i, 0f);
            canvas.save();
            canvas.clipPath(stripExactPath);
            buildStripMatrix(r, i);
            canvas.concat(stripMatrix);
            if (bmp != null) {
                bitmapPaint.setAlpha(r.contentA[i]);
                canvas.drawBitmap(bmp, 0, 0, bitmapPaint);
                bitmapPaint.setAlpha(255);
            } else {
                drawPageAt(canvas, pageIdx);
            }
            canvas.restore();
        }
        // 第三遍：屏幕空间连续光带（精确路径）。
        overlayPaint.setShader(surfaceShade);
        for (int i = 0; i < r.stripCount; i++) {
            if (r.stripPolyCount[i] < 3) continue;
            buildStripPath(stripExactPath, r, i, 0f);
            canvas.drawPath(stripExactPath, overlayPaint);
        }
        overlayPaint.setShader(null);
        // 第四遍：纸背压暗（精确路径，仅纸背条带）。
        overlayPaint.setColor(withAlpha(paperShadowTint, BACK_SHADE_ALPHA));
        for (int i = 0; i < r.stripCount; i++) {
            if (r.stripPolyCount[i] < 3 || !r.back[i]) continue;
            buildStripPath(stripExactPath, r, i, 0f);
            canvas.drawPath(stripExactPath, overlayPaint);
        }
    }

    /** 条带屏幕多边形：材料多边形各顶点按自身弧长在条带内插值投影；expand 为端点外扩量。 */
    private void buildStripPath(Path path, CurlRoll.Result r, int i, float expand) {
        int cnt = r.stripPolyCount[i];
        path.rewind();
        for (int k = 0; k < cnt; k++) {
            float vx = r.stripPolyX[i][k], vy = r.stripPolyY[i][k];
            float tm = (vx - r.mx) * r.nx + (vy - r.my) * r.ny;
            float beta = (vx - r.mx) * r.dx + (vy - r.my) * r.dy;
            float s = r.tangentT - tm;
            float tt = stripScreenT(r, i, s, expand);
            float sx = r.mx + tt * r.nx + beta * r.dx;
            float sy = r.my + tt * r.ny + beta * r.dy;
            if (k == 0) path.moveTo(sx, sy);
            else path.lineTo(sx, sy);
        }
        path.close();
    }

    /**
     * 卷面光带：外缘略暗、靠近迎光面提亮、卷根再压暗。所有条带引用同一
     * 屏幕空间渐变，条带只负责几何裁剪，不会再出现逐带颜色跳变。
     *
     * <p>v1.1.4：渐变轴覆盖到全部投影范围 [tangentT-r, max(tangentT,
     * depth)]。旧版只覆盖到切点 tangentT，垂落段条带（投影在切点之外）
     * 被 CLAMP 到末端 0x73 深灰罩，纸背字被压得极淡、整片成平灰板
     * （图3 实测）；现在切点之外渐隐为全透明中性，垂落段与卷面纸背
     * 同一浓淡口径。无垂落（depth&lt;=tangentT）时退化为旧四段渐变。</p>
     */
    private LinearGradient paperSurfaceGradient(CurlRoll.Result r) {
        float outerT = r.tangentT - r.radius;
        float endT = Math.max(r.tangentT, r.depth);
        float ax = r.mx + outerT * r.nx;
        float ay = r.my + outerT * r.ny;
        float bx = r.mx + endT * r.nx;
        float by = r.my + endT * r.ny;
        float hang = endT - r.tangentT;
        if (hang < 1f) {
            // 无垂落：卷面四段层次（v1.1.3 口径：外缘压暗、高光 0.18、
            // 卷根深压）
            return new LinearGradient(ax, ay, bx, by, new int[]{
                    withAlpha(paperShadowTint, 0x8A),
                    withAlpha(paperHighlightTint, 0x4D),
                    withAlpha(bgColor, 0x08),
                    withAlpha(paperShadowTint, 0x73)
            }, new float[]{0f, 0.18f, 0.68f, 1f}, Shader.TileMode.CLAMP);
        }
        float span = endT - outerT; // = radius + hang
        float pHi = 0.18f * r.radius / span;
        float pMid = 0.68f * r.radius / span;
        float pRoot = r.radius / span;
        float pFade = Math.min(1f, (r.radius + hang * 0.6f) / span);
        if (pFade < pRoot) pFade = pRoot;
        return new LinearGradient(ax, ay, bx, by, new int[]{
                withAlpha(paperShadowTint, 0x8A),
                withAlpha(paperHighlightTint, 0x4D),
                withAlpha(bgColor, 0x08),
                withAlpha(paperShadowTint, 0x73),
                withAlpha(paperShadowTint, 0),
                withAlpha(paperShadowTint, 0)
        }, new float[]{0f, pHi, pMid, pRoot, pFade, 1f}, Shader.TileMode.CLAMP);
    }

    /** 条带内一点的投影坐标：φ 在条带端点间线性插值；端点按 expand 外扩（底 0.75px 防露缝，内容/光带/压暗传 0）。 */
    private float stripScreenT(CurlRoll.Result r, int i, float s, float expand) {
        float s0 = r.s0[i], s1 = r.s1[i];
        float t0 = r.t0[i], t1 = r.t1[i];
        float span = s1 - s0;
        float f = span > 0.0001f ? (s - s0) / span : 0f;
        if (f < 0f) f = 0f;
        if (f > 1f) f = 1f;
        float t = t0 + (t1 - t0) * f;
        if (s <= s0 + 0.01f) t += (t0 <= t1 ? -expand : expand);
        else if (s >= s1 - 0.01f) t += (t1 >= t0 ? expand : -expand);
        return t;
    }

    /**
     * 条带内容仿射：材料点（弧长向 = 法线，页宽向 = 折线方向保持）映射到
     * 投影。正面端点同序；纸背端点互换——同一材料从背面看沿弧长向镜像，
     * 与平面折叠版的整页反射同构。
     */
    private void buildStripMatrix(CurlRoll.Result r, int i) {
        float s0 = r.s0[i], s1 = r.s1[i];
        float ax = r.mx + (r.tangentT - s0) * r.nx;
        float ay = r.my + (r.tangentT - s0) * r.ny;
        float cx = r.mx + (r.tangentT - s1) * r.nx;
        float cy = r.my + (r.tangentT - s1) * r.ny;
        float tA = r.t0[i], tC = r.t1[i];
        if (r.back[i]) { float tmp = tA; tA = tC; tC = tmp; }
        float L = 100f;
        polySrc[0] = ax; polySrc[1] = ay;
        polySrc[2] = ax + r.dx * L; polySrc[3] = ay + r.dy * L;
        polySrc[4] = cx; polySrc[5] = cy;
        float dax = r.mx + tA * r.nx, day = r.my + tA * r.ny;
        float dcx = r.mx + tC * r.nx, dcy = r.my + tC * r.ny;
        polyDst[0] = dax; polyDst[1] = day;
        polyDst[2] = dax + r.dx * L; polyDst[3] = day + r.dy * L;
        polyDst[4] = dcx; polyDst[5] = dcy;
        stripMatrix.setPolyToPoly(polySrc, 0, polyDst, 0, 3);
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
