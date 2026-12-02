package com.taotao.reading.reader;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.ArrayList;
import java.util.List;

/**
 * Canvas 自绘分页阅读视图。
 * 点击三分区：左=上一页、右=下一页（内部处理并回调 onPageChanged）、中=onTapZone(1) 呼出菜单。
 * 翻页动画由 ReaderSettings.pageAnim 决定：0=滑动（平移 + 拖动跟手），1=仿真（贝塞尔卷页近似）。
 *
 * <p>仿真卷页几何：以页角 C（触点在下半屏取下角、上半屏取上角；右角=下一页、左角=上一页）
 * 与触点 P 的垂直平分线为折痕，当前页被折起区域 R = 页面矩形被折痕半平面截出的含 C 多边形；
 * flap = R 关于折痕的镜像，flap 内以反射矩阵绘制纸面内容。每帧至多绘制两页文本，无离屏 Bitmap。</p>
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
    private String text = "";
    private String chapterTitle = "";
    private ReaderSettings settings = new ReaderSettings();
    private List<Paginator.Page> pages = new ArrayList<Paginator.Page>();
    private int currentPage = 0;
    private int bgColor = 0xFFFFFFFF, fgColor = 0xFF1F1F1F;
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
    private final PointF curlP = new PointF(); // 触点（卷起角的镜像位置）
    private final PointF curlC = new PointF(); // 卷起角点

    private final Paginator.Measurer measurer = new Paginator.Measurer() {
        @Override public int fitChars(String s, int start, float maxWidthPx) {
            if (start >= s.length()) return 0;
            // Paint.breakText 返回可放入宽度的字符数
            int c = textPaint.breakText(s, start, s.length(), true, maxWidthPx, null);
            return Math.max(0, c);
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
        textPaint.setColor(fgColor);
        metaPaint.setColor(fgColor);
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
    public void setChapterTitle(String t) { chapterTitle = t == null ? "" : t; invalidate(); }
    public void setColors(int bg, int fg) { bgColor = bg; fgColor = fg; textPaint.setColor(fg); metaPaint.setColor(fg); invalidate(); }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
    private float sp(float v) { return v * getResources().getDisplayMetrics().scaledDensity; }
    private int marginPx() { return (int) dp(settings.marginDp); }
    private int headerPx() { return (int) dp(34); }
    private int footerPx() { return (int) dp(30); }
    private int lineHeightPx() { return Math.max(1, (int) (sp(settings.fontSizeSp) * settings.lineSpacing)); }
    private int contentW() { return Math.max(0, getWidth() - marginPx() * 2); }
    private int contentH() { return Math.max(0, getHeight() - topInsetPx - headerPx() - footerPx()); }

    /** 设置正文并分页，定位到包含 startOffset 的页。 */
    public void setContent(String chapterText, ReaderSettings s, int startOffset) {
        cancelAnim();
        text = chapterText == null ? "" : chapterText;
        if (s != null) settings = s;
        textPaint.setTextSize(sp(settings.fontSizeSp));
        applyColors();
        repaginate(startOffset);
    }

    /** 仅更新设置并重新分页，保持当前偏移。 */
    public void applySettings(ReaderSettings s) {
        cancelAnim();
        int off = getCurrentPageStartOffset();
        if (s != null) settings = s;
        textPaint.setTextSize(sp(settings.fontSizeSp));
        applyColors();
        repaginate(off);
    }

    private void repaginate(int keepOffset) {
        if (getWidth() <= 0 || getHeight() <= 0) {
            pendingOffset = keepOffset;
            pages = new ArrayList<Paginator.Page>();
            currentPage = 0;
            invalidate();
            return;
        }
        pendingOffset = -1;
        pages = Paginator.paginate(text, measurer, contentW(), lineHeightPx(), contentH());
        currentPage = 0;
        for (int i = 0; i < pages.size(); i++) {
            if (keepOffset >= pages.get(i).startOffset && keepOffset < Math.max(pages.get(i).endOffset, pages.get(i).startOffset + 1)) { currentPage = i; break; }
            if (keepOffset >= pages.get(i).startOffset) currentPage = i;
        }
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if ((w != ow || h != oh) && text != null && !text.isEmpty()) {
            // 首次有尺寸且此前零尺寸时暂存过续读偏移：用它分页而不是章首
            repaginate(pendingOffset >= 0 ? pendingOffset : getCurrentPageStartOffset());
        }
    }

    @Override protected void onDetachedFromWindow() {
        // 销毁/分离时停掉翻页动画，避免结束回调打到已分离的 View 与宿主
        cancelAnim();
        super.onDetachedFromWindow();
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
                if (Math.abs(dx) > dp(4)) dragging = true;
                if (dragging) {
                    if (dragMode == 0) {
                        // 首次拖动定模式：仿真开启且拖动方向有相邻页时走卷页，否则滑动跟手
                        boolean hasAdj = dx < 0 ? currentPage < pages.size() - 1 : currentPage > 0;
                        if (isCurl() && hasAdj) {
                            dragMode = 2;
                            curlDir = dx < 0 ? -1 : 1;
                            curlC.set(dx < 0 ? getWidth() : 0, downY > getHeight() / 2f ? getHeight() : 0);
                            curlP.set(clampCurlX(e.getX()), clampCurlY(e.getY()));
                            curlActive = true;
                        } else {
                            dragMode = 1;
                        }
                    }
                    if (dragMode == 2) {
                        curlP.set(clampCurlX(e.getX()), clampCurlY(e.getY()));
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
                if (!dragging && Math.abs(dx) < dp(10) && Math.abs(dy) < dp(10)) {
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
     * 仿真（clip / 反射矩阵下）共用。
     */
    private void drawPageAt(Canvas canvas, int idx) {
        if (idx < 0 || idx >= pages.size()) return;
        // 背景（相邻页也要铺满，避免拖动时透出旧背景）
        canvas.drawColor(bgColor);
        Paginator.Page p = pages.get(idx);
        float x = marginPx();
        float y = topInsetPx + headerPx() + sp(settings.fontSizeSp); // 首行基线
        float lh = lineHeightPx();
        for (Paginator.Line ln : p.lines) {
            if (ln.end > ln.start) {
                // 两端对齐（v1.0.7）：版心左右边距本就相等，但每行按字宽取整
                // 排字后右侧总差不到一个字宽没排满，右留白被系统性放大近一倍，
                // 视觉上正文像整体偏移（真机截图量算：左留白 48、右约 84）。
                // 非段末行把剩余宽度均摊进字距，使满行恰好撑满版心、左右
                // 留白严格相等；段末行（其后是换行/章末）保持左对齐自然收尾。
                // 行首禁则并入的行天然宽于版心（slack<0），不处理。
                float spacing = 0f;
                boolean paraEnd = ln.end >= text.length() || text.charAt(ln.end) == '\n';
                int n = ln.end - ln.start;
                if (!paraEnd && n > 1) {
                    float w = textPaint.measureText(text, ln.start, ln.end);
                    float slack = contentW() - w;
                    if (slack > 0.5f && slack < sp(settings.fontSizeSp) * 1.5f) {
                        spacing = slack / (n - 1);
                    }
                }
                textPaint.setLetterSpacing(spacing);
                canvas.drawText(text, ln.start, ln.end, x, y, textPaint);
            }
            y += lh;
            // 段落间距：空行已占一行；paragraphSpacing 时段末额外半行（仅视觉，偏移不变）
            if (settings.paragraphSpacing && ln.end < text.length() && text.charAt(ln.end) == '\n') y += lh * 0.3f;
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
    // 仿真卷页绘制
    // ------------------------------------------------------------------

    /** 一帧卷页几何：R 区域、flap 多边形、反射矩阵、折痕中点与折痕段端点。 */
    private static class CurlGeom {
        Path region;
        Path flap;
        Matrix reflect;
        float mx, my;      // 折痕上一点（P 与 C 的中点）
        float[] foldSeg;   // 折痕与矩形交段端点 {x1,y1,x2,y2}，无则 null
        boolean fullCover; // R 覆盖整页（折痕已扫出页面）
    }

    private void drawCurl(Canvas canvas) {
        int target = currentPage - curlDir;
        if (target < 0 || target >= pages.size()) {
            drawPageAt(canvas, currentPage);
            return;
        }
        CurlGeom g = computeCurlGeom();
        if (g == null) {
            // P 与角点重合（尚未卷起）或折痕无有效交点：只画当前页，不花屏
            drawPageAt(canvas, currentPage);
            return;
        }
        if (g.fullCover) {
            drawPageAt(canvas, target);
            return;
        }
        if (curlDir < 0) {
            // 下一页：先画目标页整页，当前页 clip 掉 R 露出目标页
            drawPageAt(canvas, target);
            canvas.save();
            canvas.clipOutPath(g.region);
            drawPageAt(canvas, currentPage);
            canvas.restore();
            drawFoldShadow(canvas, g);
            // flap = 当前页纸背（反射绘制当前页内容 + 半透明白 + 折痕阴影）
            drawFlap(canvas, g, currentPage, 0x59FFFFFF);
        } else {
            // 上一页：base 画当前页；R 区为上一页纸背近似（上一页内容 + 半透明白）；
            // flap 为上一页正面内容的反射，与下一页方向视觉自洽
            drawPageAt(canvas, currentPage);
            canvas.save();
            canvas.clipPath(g.region);
            drawPageAt(canvas, target);
            overlayPaint.setColor(0xA6FFFFFF);
            canvas.drawPath(g.region, overlayPaint);
            canvas.restore();
            drawFoldShadow(canvas, g);
            drawFlap(canvas, g, target, 0x2EFFFFFF);
        }
    }

    /** R 区域内沿折痕的渐变阴影（折痕处暗、向角点透明）+ 折痕描边。 */
    private void drawFoldShadow(Canvas canvas, CurlGeom g) {
        LinearGradient grad = new LinearGradient(g.mx, g.my, curlC.x, curlC.y,
                0x4D000000, 0x00000000, Shader.TileMode.CLAMP);
        shadowPaint.setShader(grad);
        canvas.save();
        canvas.clipPath(g.region);
        canvas.drawPath(g.region, shadowPaint);
        canvas.restore();
        shadowPaint.setShader(null);
        if (g.foldSeg != null) {
            canvas.drawLine(g.foldSeg[0], g.foldSeg[1], g.foldSeg[2], g.foldSeg[3], foldLinePaint);
        }
    }

    /** 翻起的纸 flap：clip 到 flap 多边形后用反射矩阵画纸面内容，再叠纸色与折痕附近阴影梯度。 */
    private void drawFlap(Canvas canvas, CurlGeom g, int pageIdx, int tintColor) {
        canvas.save();
        canvas.clipPath(g.flap);
        canvas.concat(g.reflect);
        drawPageAt(canvas, pageIdx);
        canvas.restore();
        canvas.save();
        canvas.clipPath(g.flap);
        overlayPaint.setColor(tintColor);
        canvas.drawPath(g.flap, overlayPaint);
        // 折痕附近阴影：从折痕中点向 P（角点镜像）渐变
        LinearGradient grad = new LinearGradient(g.mx, g.my, curlP.x, curlP.y,
                0x38000000, 0x00000000, Shader.TileMode.CLAMP);
        shadowPaint.setShader(grad);
        canvas.drawPath(g.flap, shadowPaint);
        shadowPaint.setShader(null);
        canvas.restore();
    }

    /**
     * 由当前 curlP / curlC 计算卷页几何：折痕为 P–C 垂直平分线，
     * R = 页面矩形 ∩ 含 C 的半平面（Sutherland–Hodgman 裁剪）。
     * P≈C 或 R 退化（&lt;3 点）时返回 null，调用方退化为单页绘制。
     */
    private CurlGeom computeCurlGeom() {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return null;
        float nx = curlP.x - curlC.x, ny = curlP.y - curlC.y;
        float len2 = nx * nx + ny * ny;
        if (len2 < 4f) return null; // P 与 C 几乎重合，还没卷起来
        float mx = (curlP.x + curlC.x) / 2f, my = (curlP.y + curlC.y) / 2f;

        List<PointF> rect = new ArrayList<PointF>(4);
        rect.add(new PointF(0, 0));
        rect.add(new PointF(w, 0));
        rect.add(new PointF(w, h));
        rect.add(new PointF(0, h));
        List<PointF> r = clipHalfPlane(rect, mx, my, nx, ny);
        if (r.size() < 3) return null;

        CurlGeom g = new CurlGeom();
        g.mx = mx; g.my = my;
        g.region = pathOf(r);
        // R 面积 ≈ 整页面积 => 折痕已扫出，整页都是被折起区域
        g.fullCover = Math.abs(polygonArea(r)) >= w * h * 0.999f;

        float len = (float) Math.sqrt(len2);
        float ux = nx / len, uy = ny / len;   // 折痕法线单位向量（C -> P 方向）
        float dx = -uy, dy = ux;              // 折痕方向单位向量
        float a = dx * dx - dy * dy, b = 2f * dx * dy;
        float c = mx - (a * mx + b * my);
        float e = dy * dy - dx * dx;
        float f = my - (b * mx + e * my);
        Matrix reflect = new Matrix();
        reflect.setValues(new float[]{a, b, c, b, e, f, 0, 0, 1});
        g.reflect = reflect;

        // flap 多边形 = R 各顶点关于折痕的镜像（C 的镜像恰为 P）
        List<PointF> fl = new ArrayList<PointF>(r.size());
        for (PointF p : r) {
            float d = (p.x - mx) * ux + (p.y - my) * uy;
            fl.add(new PointF(p.x - 2f * d * ux, p.y - 2f * d * uy));
        }
        g.flap = pathOf(fl);

        // 折痕段端点：R 顶点中落在折痕上（到折痕距离 ~0）的点，取前两个
        float[] seg = new float[4];
        int found = 0;
        for (PointF p : r) {
            float d = (p.x - mx) * ux + (p.y - my) * uy;
            if (Math.abs(d) <= 1.5f) {
                if (found == 0) { seg[0] = p.x; seg[1] = p.y; found = 1; }
                else if (found == 1 && (Math.abs(p.x - seg[0]) > 1f || Math.abs(p.y - seg[1]) > 1f)) {
                    seg[2] = p.x; seg[3] = p.y; found = 2; break;
                }
            }
        }
        g.foldSeg = found == 2 ? seg : null;
        return g;
    }

    /** 半平面裁剪：保留 (X-M)·n &lt;= 0 一侧（角点 C 所在侧）。 */
    private static List<PointF> clipHalfPlane(List<PointF> poly, float mx, float my, float nx, float ny) {
        List<PointF> out = new ArrayList<PointF>();
        int n = poly.size();
        for (int i = 0; i < n; i++) {
            PointF cur = poly.get(i);
            PointF nxt = poly.get((i + 1) % n);
            float dc = (cur.x - mx) * nx + (cur.y - my) * ny;
            float dn = (nxt.x - mx) * nx + (nxt.y - my) * ny;
            boolean curIn = dc <= 0.01f, nxtIn = dn <= 0.01f;
            if (curIn) out.add(cur);
            if (curIn != nxtIn) {
                float t = dc / (dc - dn);
                out.add(new PointF(cur.x + (nxt.x - cur.x) * t, cur.y + (nxt.y - cur.y) * t));
            }
        }
        return out;
    }

    private static Path pathOf(List<PointF> pts) {
        Path path = new Path();
        if (pts.isEmpty()) return path;
        path.moveTo(pts.get(0).x, pts.get(0).y);
        for (int i = 1; i < pts.size(); i++) path.lineTo(pts.get(i).x, pts.get(i).y);
        path.close();
        return path;
    }

    private static float polygonArea(List<PointF> pts) {
        float s = 0f;
        for (int i = 0; i < pts.size(); i++) {
            PointF p = pts.get(i), q = pts.get((i + 1) % pts.size());
            s += p.x * q.y - q.x * p.y;
        }
        return s / 2f;
    }
}
