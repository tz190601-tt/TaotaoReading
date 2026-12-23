package com.taotao.wanxiang.reader;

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

import com.taotao.wanxiang.util.AdaptiveLayout;

import java.util.ArrayList;
import java.util.List;

public class ReaderView extends View {

    public interface Listener {
        void onTapZone(int zone);
        void onPageChanged(int pageIndex, int pageCount);
        default void onLongPress() {
        }
    }

    static final long LONG_PRESS_MS = 550;

    public static boolean isLongPressMove(float dx, float dy, float slopPx) {
        return Math.abs(dx) > slopPx || Math.abs(dy) > slopPx;
    }

    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint metaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint overlayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint foldLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private String text = "";
    private String chapterTitle = "";
    private ReaderSettings settings = new ReaderSettings();
    List<Paginator.Page> pages = new ArrayList<Paginator.Page>();
    int currentPage = 0;
    int bgColor = 0xFFFFFFFF, fgColor = 0xFF1F1F1F;
    int paperShadowTint = 0xFF8A7A60;
    private int paperHighlightTint = 0xFFF8F1E1;
    private int paperBackColor = 0xFFFFFDF8;

    int paperBackEffColor = 0xFFFFFDF8;
    private Listener listener;
    private int topInsetPx = 0;

    private boolean glDriven = false;

    private final Object pageRenderLock = new Object();

    private final GlPageCache<Bitmap> glPageCache = new GlPageCache<>(2);

    public static final class GlPageBitmap {
        public final Bitmap bitmap;
        public final boolean cached;

        GlPageBitmap(Bitmap bitmap, boolean cached) {
            this.bitmap = bitmap;
            this.cached = cached;
        }
    }

    static final class RenderSnapshot {
        String text;
        String chapterTitle;
        List<Paginator.Page> pages;
        ReaderSettings settings;
        int bgColor;
        int topInsetPx;
        int width;
        int height;
        float density;
        float scaledDensity;
    }

    private RenderSnapshot snapshotLocked() {
        RenderSnapshot s = new RenderSnapshot();
        s.text = text;
        s.chapterTitle = chapterTitle;
        s.pages = pages;
        s.settings = copySettings(settings);
        s.bgColor = bgColor;
        s.topInsetPx = topInsetPx;
        s.width = getWidth();
        s.height = getHeight();
        s.density = getResources().getDisplayMetrics().density;
        s.scaledDensity = getResources().getDisplayMetrics().scaledDensity;
        return s;
    }

    static ReaderSettings copySettings(ReaderSettings src) {
        ReaderSettings s = new ReaderSettings();
        if (src == null) return s;
        s.fontSizeSp = src.fontSizeSp;
        s.lineSpacing = src.lineSpacing;
        s.marginDp = src.marginDp;
        s.paragraphSpacing = src.paragraphSpacing;
        s.theme = src.theme;
        s.pageAnim = src.pageAnim;
        s.brightness = src.brightness;
        s.fontFamily = src.fontFamily;
        s.eyeCare = src.eyeCare;
        s.themeBeforeEyeCare = src.themeBeforeEyeCare;
        s.autoReadSpeedIdx = src.autoReadSpeedIdx;
        return s;
    }

    static final int ASYNC_PAGINATE_MIN_CHARS = 60_000;

    static boolean shouldPaginateAsync(int textLength) {
        return textLength > ASYNC_PAGINATE_MIN_CHARS;
    }

    private int paginateGeneration;
    private volatile boolean paginating;

    public boolean isPaginating() { return paginating; }
    private static final java.util.concurrent.ExecutorService PAGINATE_POOL =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread th = new Thread(r, "reader-paginate");
                th.setDaemon(true);
                return th;
            });

    private ValueAnimator animator;
    private float shiftX = 0f;
    private boolean animating = false;

    private boolean animCancelled = false;

    private int pendingOffset = -1;
    private int animDir = 0;
    private float downX, downY, lastX;
    private long downTime;
    private boolean dragging = false;
    private int dragMode = 0;
    private boolean longPressed = false;
    private final android.os.Handler longPressHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable longPressTask = new Runnable() {
        @Override public void run() {
            if (!dragging && !pages.isEmpty()) {
                longPressed = true;
                performHapticFeedback(
                        android.view.HapticFeedbackConstants.LONG_PRESS);
                if (listener != null) listener.onLongPress();
            }
        }
    };

    private void cancelLongPressTask() {
        longPressHandler.removeCallbacks(longPressTask);
    }

    private boolean curlActive = false;
    int curlDir = 0;
    private boolean curlCornerAnchor = false;
    private final float[] effP = new float[2];
    final PointF curlP = new PointF();
    final PointF curlC = new PointF();

    final CurlMesh.Result mesh = new CurlMesh.Result();
    final Path stripPath = new Path();
    final Path regionPath = new Path();
    final Paint meshPaint = new Paint(Paint.FILTER_BITMAP_FLAG);

    final float[] frontVerts = new float[CurlMesh.VERTS * 2];
    final float[] backVerts = new float[CurlMesh.VERTS * 2];

    final int[] meshColors = new int[CurlMesh.VERTS];
    final int[] passNearScratch = new int[CurlMesh.COLS + 1];

    Bitmap solidBmp;

    Bitmap curPageBmp, targetPageBmp;
    int bmpForCurrent = -1, bmpForTarget = -1;
    boolean pageBitmapsDirty = true;
    boolean curlBitmapsDisabled = false;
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

            int c = textPaint.breakText(s, start, s.length(), true, maxWidthPx, null);
            return Math.max(0, c);
        }

        @Override public boolean fits(String s, int start, int end, float maxWidthPx) {
            return textPaint.measureText(s, start, end) <= maxWidthPx + 0.01f;
        }
    };

    private final ReaderCurlRenderer curlRenderer = new ReaderCurlRenderer(this);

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
        paperShadowTint = ReaderCurlRenderer.mixColor(bgColor, fgColor, 0.32f);
        paperHighlightTint = ReaderCurlRenderer.mixColor(bgColor, 0xFFFFFFFF, 0.66f);
        paperBackColor = ReaderCurlRenderer.mixColor(bgColor, 0xFFFFFFFF, settings.isDark() ? 0.08f : 0.28f);
        paperBackEffColor = ReaderCurlRenderer.mixColor(paperBackColor, paperShadowTint, CurlMesh.BACK_GRAY_RATIO);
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

    public void setTopInset(int px) {
        int v = Math.max(0, px);
        if (v == topInsetPx) return;
        synchronized (pageRenderLock) { topInsetPx = v; }
        glPageCache.invalidateAll();
        repaginate(getCurrentPageStartOffset());
    }
    public void setChapterTitle(String t) {
        glPageCache.invalidateAll();
        synchronized (pageRenderLock) {
            chapterTitle = t == null ? "" : t;
            pageBitmapsDirty = true;
        }
        invalidate();
    }
    public void setColors(int bg, int fg) {
        glPageCache.invalidateAll();
        synchronized (pageRenderLock) {
            bgColor = bg; fgColor = fg;
            textPaint.setColor(fg); metaPaint.setColor(fg);
            pageBitmapsDirty = true;
        }
        invalidate();
    }

    float dp(float v) { return v * getResources().getDisplayMetrics().density; }
    private float sp(float v) { return v * getResources().getDisplayMetrics().scaledDensity; }
    private int marginPx() { return (int) dp(settings.marginDp); }
    private int headerPx() { return (int) dp(34); }
    private int footerPx() { return (int) dp(30); }
    private int lineHeightPx() { return Math.max(1, (int) (sp(settings.fontSizeSp) * settings.lineSpacing)); }
    private int contentW() {
        return AdaptiveLayout.readerContentWidthPx(getWidth(), marginPx(),
                (int) dp(AdaptiveLayout.READER_MAX_CONTENT_DP));
    }
    private int contentH() { return Math.max(0, getHeight() - topInsetPx - headerPx() - footerPx()); }

    private int indentPx() { return Math.max(0, Math.round(textPaint.measureText("　　"))); }

    private int paraGapPx() { return settings.paragraphSpacing ? Math.round(lineHeightPx() * 0.5f) : 0; }

    public void setContent(String chapterText, ReaderSettings s, int startOffset) {
        glPageCache.invalidateAll();
        cancelAnim();
        synchronized (pageRenderLock) {
            text = chapterText == null ? "" : chapterText;
            if (s != null) settings = s;
            curlBitmapsDisabled = false;
            textPaint.setTextSize(sp(settings.fontSizeSp));
            applyTypeface();
            applyColors();
            rememberLayoutState(settings);
        }
        repaginate(startOffset);
        updateAccessibilityDescription();
    }

    public void applySettings(ReaderSettings s) {
        glPageCache.invalidateAll();
        cancelAnim();
        int off = getCurrentPageStartOffset();
        boolean needsRepaginate = s != null && layoutChanged(s);
        synchronized (pageRenderLock) {
            if (s != null) settings = s;
            textPaint.setTextSize(sp(settings.fontSizeSp));
            applyTypeface();
            applyColors();
            pageBitmapsDirty = true;
        }
        if (needsRepaginate) {
            rememberLayoutState(settings);
            repaginate(off);
        } else {
            invalidate();
        }
        updateAccessibilityDescription();
    }

    private void repaginate(int keepOffset) {

        cancelAnim();
        synchronized (pageRenderLock) {
            repaginateLocked(keepOffset);
        }
    }

    private void repaginateLocked(int keepOffset) {
        pageBitmapsDirty = true;

        textPaint.setLetterSpacing(0f);
        if (getWidth() <= 0 || getHeight() <= 0) {
            pendingOffset = keepOffset;
            pages = new ArrayList<Paginator.Page>();
            currentPage = 0;
            invalidate();
            return;
        }
        pendingOffset = -1;
        if (shouldPaginateAsync(text.length())) {

            final int gen = ++paginateGeneration;
            paginating = true;
            final RenderSnapshot snap = snapshotLocked();
            final Paint measurePaint = new Paint(textPaint);
            measurePaint.setLetterSpacing(0f);
            final int keep = keepOffset;
            pages = new ArrayList<Paginator.Page>();
            currentPage = 0;
            invalidate();
            PAGINATE_POOL.execute(new Runnable() {
                @Override public void run() {
                    Paginator.Measurer m = new Paginator.Measurer() {
                        @Override public int fitChars(String str, int start, float maxW) {
                            if (start >= str.length()) return 0;
                            return Math.max(0, measurePaint.breakText(
                                    str, start, str.length(), true, maxW, null));
                        }
                        @Override public boolean fits(String str, int start, int end, float maxW) {
                            return measurePaint.measureText(str, start, end) <= maxW + 0.01f;
                        }
                    };
                    Paginator.LayoutOptions o = new Paginator.LayoutOptions();
                    o.paraGapPx = paraGapPx(snap);
                    o.firstLineIndentPx = Math.max(0,
                            Math.round(measurePaint.measureText("　　")));
                    int margin = (int) (snap.settings.marginDp * snap.density);
                    int contentW = AdaptiveLayout.readerContentWidthPx(snap.width,
                            margin,
                            (int) (AdaptiveLayout.READER_MAX_CONTENT_DP
                                    * snap.density));
                    int lineH = Math.max(1, (int) (snap.settings.fontSizeSp
                            * snap.scaledDensity * snap.settings.lineSpacing));
                    int contentH = Math.max(0, snap.height - snap.topInsetPx
                            - (int) (34 * snap.density) - (int) (30 * snap.density));
                    final List<Paginator.Page> result = Paginator.paginate(
                            snap.text, m, contentW, lineH, contentH, o);
                    post(new Runnable() {
                        @Override public void run() {
                            synchronized (pageRenderLock) {
                                if (gen != paginateGeneration) return;
                                paginating = false;
                                if (snap.width != getWidth() || snap.height != getHeight()) {
                                    return;
                                }
                                pages = result;
                                currentPage = pageForOffset(result, keep);
                                pageBitmapsDirty = true;
                            }
                            updateAccessibilityDescription();
                            invalidate();
                            if (listener != null && !pages.isEmpty()) {
                                listener.onPageChanged(currentPage, pages.size());
                            }
                        }
                    });
                }
            });
            return;
        }
        paginateGeneration++;
        paginating = false;
        Paginator.LayoutOptions opts = new Paginator.LayoutOptions();
        opts.paraGapPx = paraGapPx();
        opts.firstLineIndentPx = indentPx();
        pages = Paginator.paginate(text, measurer, contentW(), lineHeightPx(), contentH(), opts);
        currentPage = pageForOffset(pages, keepOffset);
        updateAccessibilityDescription();
        invalidate();
    }

    static int pageForOffset(List<Paginator.Page> pages, int offset) {
        int result = 0;
        for (int i = 0; i < pages.size(); i++) {
            if (offset >= pages.get(i).startOffset
                    && offset < Math.max(pages.get(i).endOffset, pages.get(i).startOffset + 1)) {
                return i;
            }
            if (offset >= pages.get(i).startOffset) result = i;
        }
        return result;
    }

    private int paraGapPx(RenderSnapshot s) {
        if (!s.settings.paragraphSpacing) return 0;
        int lineH = Math.max(1, (int) (s.settings.fontSizeSp
                * s.scaledDensity * s.settings.lineSpacing));
        return Math.round(lineH * 0.5f);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        pageBitmapsDirty = true;
        if (w != ow || h != oh) curlBitmapsDisabled = false;
        if ((w != ow || h != oh) && text != null && !text.isEmpty()) {

            repaginate(pendingOffset >= 0 ? pendingOffset : getCurrentPageStartOffset());
        }
    }

    @Override protected void onDetachedFromWindow() {

        cancelAnim();
        recycleBitmaps();
        glPageCache.invalidateAll();
        super.onDetachedFromWindow();
    }

    void recycleBitmaps() {
        if (curPageBmp != null) { curPageBmp.recycle(); curPageBmp = null; }
        if (targetPageBmp != null) { targetPageBmp.recycle(); targetPageBmp = null; }

        if (solidBmp != null) { solidBmp.recycle(); solidBmp = null; }
        bmpForCurrent = -1; bmpForTarget = -1;
        pageBitmapsDirty = true;
    }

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
    public int getCurrentPageEndOffset() {
        if (pages.isEmpty() || currentPage < 0 || currentPage >= pages.size()) return 0;
        return pages.get(currentPage).endOffset;
    }
    public int getCurrentPageIndex() { return pages.isEmpty() ? 0 : currentPage; }
    public int getPageCount() { return pages.size(); }

    public int pageIndexForOffset(int offset) {
        if (pages.isEmpty()) return 0;
        int result = 0;
        for (int i = 0; i < pages.size(); i++) {
            if (offset >= pages.get(i).startOffset && offset < Math.max(pages.get(i).endOffset, pages.get(i).startOffset + 1)) return i;
            if (offset >= pages.get(i).startOffset) result = i;
        }
        return result;
    }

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

    public void setGlDriven(boolean v) {
        if (v == glDriven) return;
        glDriven = v;
        if (v) cancelAnim();
    }

    public boolean isGlDriven() { return glDriven; }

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

    public boolean setCurrentPageIndex(int idx) {
        return turnPageInstant(idx);
    }

    public GlPageBitmap renderPageBitmap(int idx, int chapterIndex, Object owner) {
        if (getWidth() <= 0 || getHeight() <= 0) return null;
        final RenderSnapshot snap;
        final Paint snapTextPaint;
        final Paint snapMetaPaint;
        synchronized (pageRenderLock) {
            if (idx < 0 || idx >= pages.size()) return null;

            snap = snapshotLocked();
            snapTextPaint = new Paint(textPaint);
            snapMetaPaint = new Paint(metaPaint);
        }
        long stamp = GlPageCache.layoutStamp(
                snap.settings.fontSizeSp, snap.settings.lineSpacing,
                snap.settings.marginDp, snap.settings.paragraphSpacing,
                snap.settings.theme, snap.settings.fontFamily,
                snap.settings.eyeCare, snap.bgColor, snap.topInsetPx,
                snap.chapterTitle);
        GlPageCache.Key key = new GlPageCache.Key(chapterIndex, idx,
                snap.pages.size(), stamp, snap.width, snap.height);
        try {
            Bitmap cached = glPageCache.get(key, owner);
            if (cached != null && !cached.isRecycled()
                    && cached.getWidth() == snap.width
                    && cached.getHeight() == snap.height) {
                cached.eraseColor(snap.bgColor);
                Canvas c = new Canvas(cached);
                drawPageAt(c, idx, snap, snapTextPaint, snapMetaPaint);
                return new GlPageBitmap(cached, true);
            }
            Bitmap bmp = Bitmap.createBitmap(snap.width, snap.height, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            drawPageAt(c, idx, snap, snapTextPaint, snapMetaPaint);
            glPageCache.put(key, owner, bmp);
            return new GlPageBitmap(bmp, true);
        } catch (OutOfMemoryError e) {
            try {
                Bitmap blank = Bitmap.createBitmap(Math.max(1, snap.width),
                        Math.max(1, snap.height), Bitmap.Config.ARGB_8888);
                blank.eraseColor(snap.bgColor);
                return new GlPageBitmap(blank, false);
            } catch (OutOfMemoryError e2) {
                return null;
            }
        }
    }

    public boolean nextPage() {
        if (glDriven) {
            if (pages.isEmpty() || currentPage >= pages.size() - 1) return false;
            return turnPageInstant(currentPage + 1);
        }
        if (animating && animator == null) animating = false;
        if (animating) return true;
        if (pages.isEmpty() || currentPage >= pages.size() - 1) return false;
        if (isCurl()) startCurlAuto(-1); else startAnim(-1, 0f);
        return true;
    }
    public boolean prevPage() {
        if (glDriven) {
            if (pages.isEmpty() || currentPage <= 0) return false;
            return turnPageInstant(currentPage - 1);
        }
        if (animating && animator == null) animating = false;
        if (animating) return true;
        if (pages.isEmpty() || currentPage <= 0) return false;
        if (isCurl()) startCurlAuto(1); else startAnim(1, 0f);
        return true;
    }

    private void cancelAnim() {
        if (animator != null) animator.cancel();
        animator = null; animating = false; shiftX = 0f; curlActive = false; dragMode = 0;
    }

    private void startAnim(final int dir, float fromShift) {
        final int target = currentPage - dir;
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

    private void startCurlAuto(int dir) {
        float w = getWidth(), h = getHeight();
        curlDir = dir;
        curlC.set(dir < 0 ? w : 0, h);
        curlP.set(curlC.x, curlC.y);
        curlCornerAnchor = false;
        curlActive = true;
        startCurlAnim(dir < 0 ? 0 : w, h, true, 380);
    }

    private void startCurlAnim(float endX, float endY, final boolean complete, long duration) {
        final int target = currentPage - curlDir;
        if (complete && (target < 0 || target >= pages.size())) {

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

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (pages.isEmpty()) {

            if (e.getAction() == MotionEvent.ACTION_UP && listener != null) listener.onTapZone(1);
            return true;
        }
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
                cancelAnim();
                downX = lastX = e.getX(); downY = e.getY(); downTime = System.currentTimeMillis();
                dragging = false; dragMode = 0; shiftX = 0f;
                longPressed = false;
                cancelLongPressTask();
                longPressHandler.postDelayed(longPressTask, LONG_PRESS_MS);
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                if (isLongPressMove(dx, dy, dp(10))) cancelLongPressTask();

                if (!dragging && CurlGesture.isHorizontalDrag(dx, dy, dp(10))) dragging = true;
                if (dragging) {
                    if (dragMode == 0) {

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

                        if ((dx < 0 && currentPage >= pages.size() - 1) || (dx > 0 && currentPage <= 0)) dx /= 2f;
                        shiftX = dx; lastX = e.getX(); invalidate();
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                cancelLongPressTask();
                if (longPressed) {
                    longPressed = false;
                    dragging = false; dragMode = 0;
                    return true;
                }
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                long dt = Math.max(1, System.currentTimeMillis() - downTime);
                if (!dragging && CurlGesture.isTap(dx, dy, dp(10))) {
                    performClick();
                    handleTap(e.getX());
                } else if (dragging && dragMode == 2) {
                    float vel = Math.abs(dx) / dt;
                    float progress = getWidth() > 0 ? Math.abs(curlC.x - curlP.x) / getWidth() : 0f;
                    boolean complete = progress > 0.28f || vel > 0.8f;
                    if (complete) {
                        startCurlAnim(curlC.x > getWidth() / 2f ? 0 : getWidth(), curlC.y, true, 300);
                    } else {
                        startCurlAnim(curlC.x, curlC.y, false, 220);
                    }
                } else if (dragging) {
                    float vel = Math.abs(dx) / dt;
                    boolean complete = Math.abs(dx) > getWidth() / 4f || vel > 0.8f;
                    if (complete && dx < 0) { if (!tryAnimFromDrag(-1)) startRebound(shiftX); }
                    else if (complete && dx > 0) { if (!tryAnimFromDrag(1)) startRebound(shiftX); }
                    else startRebound(shiftX);
                }
                dragging = false; dragMode = 0;
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                cancelLongPressTask();
                longPressed = false;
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
        if (curlActive) {
            curlRenderer.drawCurl(canvas);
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

    void drawPageAt(Canvas canvas, int idx) {

        drawPageAt(canvas, idx, snapshotLocked(), textPaint, metaPaint);
    }

    private void drawPageAt(Canvas canvas, int idx, RenderSnapshot snap,
                            Paint textPaint, Paint metaPaint) {
        if (idx < 0 || idx >= snap.pages.size()) return;

        canvas.drawColor(snap.bgColor);
        Paginator.Page p = snap.pages.get(idx);
        int margin = (int) (snap.settings.marginDp * snap.density);
        int contentW = AdaptiveLayout.readerContentWidthPx(snap.width, margin,
                (int) (AdaptiveLayout.READER_MAX_CONTENT_DP * snap.density));
        float x = AdaptiveLayout.readerContentLeftPx(snap.width, contentW);
        float y = snap.topInsetPx + (int) (34 * snap.density)
                + snap.settings.fontSizeSp * snap.scaledDensity;
        float lh = Math.max(1, (int) (snap.settings.fontSizeSp
                * snap.scaledDensity * snap.settings.lineSpacing));
        int gap = paraGapPx(snap);
        for (Paginator.Line ln : p.lines) {
            if (ln.end > ln.start) {

                float lx = x + ln.indentPx;
                float avail = contentW - ln.indentPx;
                float spacingEm = 0f;
                int n = Justify.glyphCount(snap.text, ln.start, ln.end);
                if (!ln.paraLast && n > 1) {
                    textPaint.setLetterSpacing(0f);
                    float w = textPaint.measureText(snap.text, ln.start, ln.end);
                    spacingEm = Justify.letterSpacingEm(w, avail, n, textPaint.getTextSize());
                }
                textPaint.setLetterSpacing(spacingEm);
                canvas.drawText(snap.text, ln.start, ln.end, lx, y, textPaint);
            }
            y += lh;

            if (ln.paraLast) y += gap;
        }
        textPaint.setLetterSpacing(0f);

        metaPaint.setTextSize(11 * snap.scaledDensity);
        metaPaint.setAlpha(120);
        if (!snap.chapterTitle.isEmpty()) {
            canvas.drawText(snap.chapterTitle, x,
                    snap.topInsetPx + 20 * snap.density, metaPaint);
        }

        String pg = (idx + 1) + "/" + snap.pages.size();
        float tw = metaPaint.measureText(pg);
        canvas.drawText(pg, x + contentW - tw,
                snap.height - 10 * snap.density, metaPaint);
        metaPaint.setAlpha(255);
    }

}
