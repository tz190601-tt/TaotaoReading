package com.taotao.reading.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

import com.taotao.reading.data.Book;
import com.taotao.reading.util.Dimen;

/**
 * 书籍封面（3:4）：有在线封面图时绘制图片；否则按书名生成稳定渐变占位封面 + 书名文字，
 * 底部压一条阅读进度线。保证书架永不出现破图。
 */
public class CoverView extends View {
    private Book book;
    private Bitmap bitmap;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /**
     * 封面位图专用画笔：与 {@link #paint} 分开。v1.0.2 修复发白根因——旧实现
     * 画位图与画描边/进度共用同一支 paint，onDraw 末尾描边把 paint 的颜色设成
     * 0x1A000000（alpha=26），该状态跨帧残留，下一帧 drawBitmap 时 Paint 的
     * alpha 被一并应用，封面整体被压到约一成不透明度，看起来像蒙了层白雾。
     * 本画笔只在构造时定死属性（抗锯齿 + 双线性过滤 + 不透明），永不改色。
     */
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final android.graphics.Rect srcRect = new android.graphics.Rect();
    private final RectF dstRect = new RectF();
    private final TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint authorPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private final RectF rect = new RectF();
    // 占位渐变缓存：按 (宽,高,起止色) 复用，避免每次 onDraw 新建 LinearGradient
    private LinearGradient cachedGradient;
    private int gradW = -1, gradH = -1, gradC0, gradC1;

    public CoverView(Context context) {
        super(context);
        titlePaint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        titlePaint.setColor(0xFFFFFFFF);
        authorPaint.setColor(0xCCFFFFFF);
    }

    public void setBook(Book b) {
        this.book = b;
        this.bitmap = null;
        if (b != null && b.coverUrl != null && !b.coverUrl.isEmpty()) {
            Bitmap hit = CoverLoader.peek(b.coverUrl);
            if (hit != null) {
                bitmap = hit;
            } else {
                final String url = b.coverUrl;
                CoverLoader.load(url, (u, bmp) -> {
                    if (book != null && url.equals(book.coverUrl)) {
                        bitmap = bmp;
                        invalidate();
                    }
                });
            }
        }
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = (int) (w * 4f / 3f);
        setMeasuredDimension(w, resolveSize(h, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float radius = Dimen.dp(getContext(), Design.RADIUS_COVER);
        rect.set(0, 0, w, h);
        clipPath.reset();
        clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clipPath);

        if (bitmap != null && !bitmap.isRecycled()) {
            // centerCrop 绘制：从原图中央裁出与画布同宽高比的源矩形，拉满整个封面框。
            // v1.0.2 修复：旧实现用 drawBitmap(bitmap, x, y, paint) 按原图原始
            // 像素尺寸贴图（算出的 dw/dh 只用于算偏移、从未真正缩放），小图只占
            // 左上角一块、大图溢出被裁，都不是铺满效果。
            float[] src = centerCropSrc(bitmap.getWidth(), bitmap.getHeight(), w, h);
            srcRect.set(Math.round(src[0]), Math.round(src[1]),
                    Math.round(src[2]), Math.round(src[3]));
            dstRect.set(0, 0, w, h);
            canvas.drawBitmap(bitmap, srcRect, dstRect, bitmapPaint);
        } else if (book != null) {
            int[] grad = Design.coverGradient(book.name == null ? "" : book.name);
            if (cachedGradient == null || gradW != w || gradH != h
                    || gradC0 != grad[0] || gradC1 != grad[1]) {
                cachedGradient = new LinearGradient(0, 0, w * 0.3f, h,
                        grad[0], grad[1], Shader.TileMode.CLAMP);
                gradW = w; gradH = h; gradC0 = grad[0]; gradC1 = grad[1];
            }
            paint.setShader(cachedGradient);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawRect(rect, paint);
            paint.setShader(null);
            drawPlaceholderText(canvas, w, h);
        } else {
            paint.setColor(Design.coverFallback);
            canvas.drawRect(rect, paint);
        }

        // 阅读进度：底部细线
        if (book != null && book.totalChapters > 0 && book.lastChapterIndex > 0) {
            float p = Math.min(1f, (book.lastChapterIndex + 1f) / book.totalChapters);
            paint.setColor(0x66000000);
            canvas.drawRect(0, h - Dimen.dp(getContext(), 3), w, h, paint);
            paint.setColor(Design.accent);
            canvas.drawRect(0, h - Dimen.dp(getContext(), 3), w * p, h, paint);
        }
        canvas.restore();

        // 轻投影感描边
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, Dimen.dp(getContext(), 0.6f)));
        paint.setColor(Design.dark ? 0x33FFFFFF : 0x1A000000);
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** centerCrop 源裁剪矩形计算在 {@link CoverCrop}（纯数学，可 JVM 自测）。 */
    static float[] centerCropSrc(int bw, int bh, int vw, int vh) {
        return CoverCrop.centerCropSrc(bw, bh, vw, vh);
    }

    private void drawPlaceholderText(Canvas canvas, int w, int h) {
        String name = book.name == null ? "未命名" : book.name;
        float pad = w * 0.12f;
        titlePaint.setTextSize(w * 0.155f);
        // 最多 4 行，逐字断行（中文书名按字宽断行自然）
        float maxW = w - pad * 2;
        float lineH = titlePaint.getTextSize() * 1.3f;
        float y = h * 0.16f + titlePaint.getTextSize();
        int idx = 0, lines = 0;
        while (idx < name.length() && lines < 4) {
            int count = titlePaint.breakText(name, idx, name.length(), true, maxW, null);
            if (count <= 0) count = 1;
            String line = name.substring(idx, idx + count);
            if (lines == 3 && idx + count < name.length()) {
                line = TextUtils.ellipsize(line, titlePaint, maxW, TextUtils.TruncateAt.END).toString();
            }
            canvas.drawText(line, pad, y, titlePaint);
            y += lineH;
            idx += count;
            lines++;
        }
        if (book.author != null && !book.author.isEmpty()) {
            authorPaint.setTextSize(w * 0.095f);
            String a = TextUtils.ellipsize(book.author, authorPaint, maxW, TextUtils.TruncateAt.END).toString();
            canvas.drawText(a, pad, h - h * 0.08f, authorPaint);
        }
    }
}
