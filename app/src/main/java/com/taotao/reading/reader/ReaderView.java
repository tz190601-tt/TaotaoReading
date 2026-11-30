package com.taotao.reading.reader;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.ArrayList;
import java.util.List;

/**
 * Canvas 自绘分页阅读视图。
 * 点击三分区：左=上一页、右=下一页（内部处理并回调 onPageChanged）、中=onTapZone(1) 呼出菜单。
 * 翻页：手写 ValueAnimator 平移动画（250ms）+ 水平拖动跟手。
 */
public class ReaderView extends View {

    public interface Listener {
        void onTapZone(int zone);
        void onPageChanged(int pageIndex, int pageCount);
    }

    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint metaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String text = "";
    private String chapterTitle = "";
    private ReaderSettings settings = new ReaderSettings();
    private List<Paginator.Page> pages = new ArrayList<Paginator.Page>();
    private int currentPage = 0;
    private int bgColor = 0xFFFFFFFF, fgColor = 0xFF1F1F1F;
    private Listener listener;

    // 动画/拖动状态
    private ValueAnimator animator;
    private float shiftX = 0f;       // 当前绘制平移（拖动或动画驱动）
    private boolean animating = false;
    private int animDir = 0;         // -1 下一页, +1 上一页
    private float downX, downY, lastX;
    private long downTime;
    private boolean dragging = false;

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
        applyColors();
    }
    private void applyColors() {
        bgColor = settings.bgColor(); fgColor = settings.fgColor();
        textPaint.setColor(fgColor);
        metaPaint.setColor(fgColor);
    }
    public void setListener(Listener l) { listener = l; }
    public void setChapterTitle(String t) { chapterTitle = t == null ? "" : t; invalidate(); }
    public void setColors(int bg, int fg) { bgColor = bg; fgColor = fg; textPaint.setColor(fg); metaPaint.setColor(fg); invalidate(); }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
    private float sp(float v) { return v * getResources().getDisplayMetrics().scaledDensity; }
    private int marginPx() { return (int) dp(settings.marginDp); }
    private int headerPx() { return (int) dp(34); }
    private int footerPx() { return (int) dp(30); }
    private int lineHeightPx() { return Math.max(1, (int) (sp(settings.fontSizeSp) * settings.lineSpacing)); }
    private int contentW() { return Math.max(0, getWidth() - marginPx() * 2); }
    private int contentH() { return Math.max(0, getHeight() - headerPx() - footerPx()); }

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
        int off = getCurrentPageStartOffset();
        if (s != null) settings = s;
        textPaint.setTextSize(sp(settings.fontSizeSp));
        applyColors();
        repaginate(off);
    }

    private void repaginate(int keepOffset) {
        if (getWidth() <= 0 || getHeight() <= 0) { pages = new ArrayList<Paginator.Page>(); currentPage = 0; invalidate(); return; }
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
        if ((w != ow || h != oh) && text != null && !text.isEmpty()) repaginate(getCurrentPageStartOffset());
    }

    public int getCurrentPageStartOffset() {
        if (pages.isEmpty() || currentPage < 0 || currentPage >= pages.size()) return 0;
        return pages.get(currentPage).startOffset;
    }
    public int getCurrentPageIndex() { return pages.isEmpty() ? 0 : currentPage; }
    public int getPageCount() { return pages.size(); }

    public boolean nextPage() {
        if (animating) return true; // 动画中忽略重复触发
        if (pages.isEmpty() || currentPage >= pages.size() - 1) return false;
        startAnim(-1, 0f);
        return true;
    }
    public boolean prevPage() {
        if (animating) return true;
        if (pages.isEmpty() || currentPage <= 0) return false;
        startAnim(1, 0f);
        return true;
    }

    private void cancelAnim() { if (animator != null) animator.cancel(); animator = null; animating = false; shiftX = 0f; }

    /** dir=-1 下一页（内容左移），dir=+1 上一页。fromShift 为拖动释放时的起始位移。 */
    private void startAnim(final int dir, float fromShift) {
        final int target = currentPage - dir; // dir=-1 -> +1 页
        if (target < 0 || target >= pages.size()) { startRebound(fromShift); return; }
        animating = true; animDir = dir;
        final float end = dir < 0 ? -getWidth() : getWidth();
        animator = ValueAnimator.ofFloat(fromShift, end);
        animator.setDuration(250);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) { shiftX = (Float) a.getAnimatedValue(); invalidate(); }
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                currentPage = target; shiftX = 0f; animating = false; animDir = 0;
                invalidate();
                if (listener != null) listener.onPageChanged(currentPage, pages.size());
            }
            @Override public void onAnimationCancel(android.animation.Animator a) { shiftX = 0f; animating = false; }
        });
        animator.start();
    }
    private void startRebound(float fromShift) {
        if (fromShift == 0f) return;
        animating = true;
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

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (pages.isEmpty()) {
            // 无内容时点击中区仍呼出菜单
            if (e.getAction() == MotionEvent.ACTION_UP && listener != null) listener.onTapZone(1);
            return true;
        }
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
                if (animator != null) animator.cancel();
                downX = lastX = e.getX(); downY = e.getY(); downTime = System.currentTimeMillis();
                dragging = false; shiftX = 0f;
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - downX;
                if (Math.abs(dx) > dp(4)) dragging = true;
                if (dragging) {
                    // 边界阻尼：无相邻页时位移减半
                    if ((dx < 0 && currentPage >= pages.size() - 1) || (dx > 0 && currentPage <= 0)) dx /= 2f;
                    shiftX = dx; lastX = e.getX(); invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                long dt = Math.max(1, System.currentTimeMillis() - downTime);
                if (!dragging && Math.abs(dx) < dp(10) && Math.abs(dy) < dp(10)) {
                    handleTap(e.getX());
                } else if (dragging) {
                    float vel = Math.abs(dx) / dt; // px/ms
                    boolean complete = Math.abs(dx) > getWidth() / 4f || vel > 0.8f;
                    if (complete && dx < 0) { if (!tryAnimFromDrag(-1)) startRebound(shiftX); }
                    else if (complete && dx > 0) { if (!tryAnimFromDrag(1)) startRebound(shiftX); }
                    else startRebound(shiftX);
                }
                dragging = false;
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                if (dragging) startRebound(shiftX);
                dragging = false;
                return true;
        }
        return super.onTouchEvent(e);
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
        drawPageWithMeta(canvas, currentPage, shiftX);
        if (shiftX < 0 && currentPage + 1 < pages.size()) drawPageWithMeta(canvas, currentPage + 1, shiftX + getWidth());
        if (shiftX > 0 && currentPage - 1 >= 0) drawPageWithMeta(canvas, currentPage - 1, shiftX - getWidth());
    }

    private void drawPageWithMeta(Canvas canvas, int idx, float dx) {
        if (idx < 0 || idx >= pages.size()) return;
        canvas.save();
        canvas.translate(dx, 0);
        // 背景（相邻页也要铺满，避免拖动时透出旧背景）
        canvas.drawColor(bgColor);
        Paginator.Page p = pages.get(idx);
        float x = marginPx();
        float y = headerPx() + sp(settings.fontSizeSp); // 首行基线
        float lh = lineHeightPx();
        for (Paginator.Line ln : p.lines) {
            if (ln.end > ln.start) {
                canvas.drawText(text, ln.start, ln.end, x, y, textPaint);
            }
            y += lh;
            // 段落间距：空行已占一行；paragraphSpacing 时段末额外半行（仅视觉，偏移不变）
            if (settings.paragraphSpacing && ln.end < text.length() && text.charAt(ln.end) == '\n') y += lh * 0.3f;
        }
        // 页眉：章节标题（左上，小字弱化）
        metaPaint.setTextSize(sp(11));
        metaPaint.setAlpha(120);
        if (!chapterTitle.isEmpty()) canvas.drawText(chapterTitle, x, dp(20), metaPaint);
        // 页脚：页码 x/y（右下）
        String pg = (idx + 1) + "/" + pages.size();
        float tw = metaPaint.measureText(pg);
        canvas.drawText(pg, getWidth() - marginPx() - tw, getHeight() - dp(10), metaPaint);
        metaPaint.setAlpha(255);
        canvas.restore();
    }
}
