package com.taotao.wanxiang.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import com.taotao.wanxiang.util.Dimen;

public final class Icons {
    public static final int TAB_SHELF = 1;
    public static final int TAB_DISCOVER = 2;
    public static final int TAB_SOURCE = 3;
    public static final int TAB_MINE = 4;
    public static final int BACK = 5;
    public static final int PLUS = 6;
    public static final int SEARCH = 7;
    public static final int LIST = 8;
    public static final int GEAR = 9;
    public static final int CLOSE = 10;
    public static final int TRASH = 11;
    public static final int INFO = 12;
    public static final int CHECK = 13;
    public static final int BOOK_OPEN = 14;
    public static final int CHEVRON_RIGHT = 15;
    public static final int MOON = 16;
    public static final int SUN = 17;
    public static final int IMPORT_FILE = 18;
    public static final int PASTE = 19;
    public static final int REFRESH = 20;
    public static final int OVERVIEW = 21;
    public static final int TAB_VIDEO = 22;
    public static final int PLAY = 23;
    public static final int PAUSE = 24;
    public static final int PREV = 25;
    public static final int NEXT = 26;
    public static final int STAR = 27;
    public static final int LOCK = 28;
    public static final int TAB_HOME = 29;
    public static final int TAB_MUSIC = 30;
    public static final int HEART = 31;
    public static final int EDIT = 32;
    public static final int MORE = 33;
    public static final int SHUFFLE = 34;
    public static final int REPEAT = 35;

    private Icons() {}

    public static Drawable of(Context ctx, int type, int color, float sizeDp) {
        return make(ctx, type, color, sizeDp, false);
    }

    public static Drawable ofFilled(Context ctx, int type, int color, float sizeDp) {
        return make(ctx, type, color, sizeDp, true);
    }

    private static Drawable make(Context ctx, int type, int color, float sizeDp, boolean filled) {
        int px = Dimen.dp(ctx, sizeDp);
        LineIcon d = new LineIcon(type, color, px, filled);
        d.setBounds(0, 0, px, px);
        return d;
    }

    private static class LineIcon extends Drawable {
        private final int type;
        private int color;
        private final boolean filled;

        private final int sizePx;
        private final Paint paint;

        LineIcon(int type, int color, int sizePx, boolean filled) {
            this.type = type;
            this.color = color;
            this.sizePx = sizePx;
            this.filled = filled;
            paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public Drawable mutate() {

            return this;
        }

        @Override
        public void setTint(int tintColor) {
            this.color = tintColor;
            paint.setColor(tintColor);
            invalidateSelf();
        }

        @Override
        public ConstantState getConstantState() {

            final int capturedType = type;
            final int capturedColor = color;
            final int capturedSize = sizePx;
            final boolean capturedFilled = filled;
            return new ConstantState() {
                @Override
                public Drawable newDrawable() {
                    return new LineIcon(capturedType, capturedColor, capturedSize, capturedFilled);
                }

                @Override
                public int getChangingConfigurations() { return 0; }
            };
        }

        @Override
        public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }

        @Override
        public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); invalidateSelf(); }

        @Deprecated
        @Override
        public int getOpacity() { return PixelFormat.TRANSLUCENT; }

        @Override
        public int getIntrinsicWidth() { return sizePx; }

        @Override
        public int getIntrinsicHeight() { return sizePx; }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();

            int w = b.width() > 0 ? b.width() : sizePx;
            int left = b.width() > 0 ? b.left : 0;
            int top = b.width() > 0 ? b.top : 0;
            if (w <= 0) return;
            float s = w / 24f;
            canvas.save();
            canvas.translate(left, top);
            canvas.scale(s, s);

            paint.setStrokeWidth(1.7f);
            if (filled && drawFilledGlyph(canvas, type, paint)) {
                canvas.restore();
                return;
            }
            drawGlyph(canvas, type, paint);
            canvas.restore();
        }

        private static boolean drawFilledGlyph(Canvas c, int type, Paint p) {
            Paint fill = new Paint(p);
            fill.setStyle(Paint.Style.FILL);
            Path path = new Path();
            switch (type) {
                case TAB_SHELF:
                    c.drawRect(4.5f, 5f, 8.5f, 19f, fill);
                    c.drawRect(10f, 5f, 14f, 19f, fill);
                    path.moveTo(16.2f, 5.6f);
                    path.lineTo(19.8f, 7.2f);
                    path.lineTo(16.6f, 18.6f);
                    path.lineTo(13f, 17f);
                    path.close();
                    c.drawPath(path, fill);
                    return true;
                case TAB_DISCOVER: {
                    int save = c.saveLayer(0f, 0f, 24f, 24f, null);
                    c.drawCircle(12f, 12f, 8.5f, fill);
                    Paint clear = new Paint(Paint.ANTI_ALIAS_FLAG);
                    clear.setStyle(Paint.Style.FILL);
                    clear.setXfermode(new android.graphics.PorterDuffXfermode(
                            android.graphics.PorterDuff.Mode.CLEAR));
                    path.moveTo(15.8f, 8.2f);
                    path.lineTo(13.4f, 13.4f);
                    path.lineTo(8.2f, 15.8f);
                    path.lineTo(10.6f, 10.6f);
                    path.close();
                    c.drawPath(path, clear);
                    c.restoreToCount(save);
                    return true;
                }
                case TAB_SOURCE:
                    path.moveTo(12f, 3.8f);
                    path.lineTo(20f, 8.3f);
                    path.lineTo(12f, 12.8f);
                    path.lineTo(4f, 8.3f);
                    path.close();
                    c.drawPath(path, fill);
                    path.reset();
                    path.moveTo(4.8f, 12.4f);
                    path.lineTo(12f, 16.5f);
                    path.lineTo(19.2f, 12.4f);
                    path.lineTo(19.2f, 14.8f);
                    path.lineTo(12f, 18.9f);
                    path.lineTo(4.8f, 14.8f);
                    path.close();
                    c.drawPath(path, fill);
                    path.reset();
                    path.moveTo(4.8f, 16.8f);
                    path.lineTo(12f, 20.8f);
                    path.lineTo(19.2f, 16.8f);
                    path.lineTo(19.2f, 19.2f);
                    path.lineTo(12f, 23.2f);
                    path.lineTo(4.8f, 19.2f);
                    path.close();
                    c.drawPath(path, fill);
                    return true;
                case TAB_MINE:
                    c.drawCircle(12f, 8.2f, 3.6f, fill);
                    path.moveTo(4.8f, 20.4f);
                    path.quadTo(12f, 12.6f, 19.2f, 20.4f);
                    path.close();
                    c.drawPath(path, fill);
                    return true;
                case LIST:
                    c.drawRoundRect(8.4f, 5.9f, 20.4f, 8.1f, 1.1f, 1.1f, fill);
                    c.drawRoundRect(8.4f, 10.9f, 20.4f, 13.1f, 1.1f, 1.1f, fill);
                    c.drawRoundRect(8.4f, 15.9f, 20.4f, 18.1f, 1.1f, 1.1f, fill);
                    c.drawCircle(4.8f, 7f, 1.7f, fill);
                    c.drawCircle(4.8f, 12f, 1.7f, fill);
                    c.drawCircle(4.8f, 17f, 1.7f, fill);
                    return true;
                case OVERVIEW: {
                    int save = c.saveLayer(0f, 0f, 24f, 24f, null);
                    path.moveTo(12f, 6.2f);
                    path.cubicTo(9.2f, 4.6f, 6.2f, 4.6f, 4f, 5.4f);
                    path.lineTo(4f, 18.6f);
                    path.cubicTo(6.2f, 17.8f, 9.2f, 17.8f, 12f, 19.4f);
                    path.cubicTo(14.8f, 17.8f, 17.8f, 17.8f, 20f, 18.6f);
                    path.lineTo(20f, 5.4f);
                    path.cubicTo(17.8f, 4.6f, 14.8f, 4.6f, 12f, 6.2f);
                    path.close();
                    c.drawPath(path, fill);
                    Paint clear = new Paint(Paint.ANTI_ALIAS_FLAG);
                    clear.setStyle(Paint.Style.FILL);
                    clear.setXfermode(new android.graphics.PorterDuffXfermode(
                            android.graphics.PorterDuff.Mode.CLEAR));
                    c.drawRect(11.4f, 6f, 12.6f, 19.6f, clear);
                    c.restoreToCount(save);
                    c.drawPath(sparklePath(18.4f, 4.6f, 2.6f), fill);
                    return true;
                }
                case TAB_VIDEO: {
                    int save = c.saveLayer(0f, 0f, 24f, 24f, null);
                    c.drawRoundRect(3.6f, 5f, 20.4f, 19f, 2.4f, 2.4f, fill);
                    Paint clear = new Paint(Paint.ANTI_ALIAS_FLAG);
                    clear.setStyle(Paint.Style.FILL);
                    clear.setXfermode(new android.graphics.PorterDuffXfermode(
                            android.graphics.PorterDuff.Mode.CLEAR));
                    for (int i = 0; i < 3; i++) {
                        float y = 7.4f + i * 3.6f;
                        c.drawRoundRect(5.2f, y, 6.8f, y + 2f, 0.8f, 0.8f, clear);
                        c.drawRoundRect(17.2f, y, 18.8f, y + 2f, 0.8f, 0.8f, clear);
                    }
                    path.moveTo(10.2f, 9.2f);
                    path.lineTo(15.4f, 12f);
                    path.lineTo(10.2f, 14.8f);
                    path.close();
                    c.drawPath(path, clear);
                    c.restoreToCount(save);
                    return true;
                }
                case STAR:
                    c.drawPath(starPath(), fill);
                    return true;
                default:
                    return false;
            }
        }

        private static Path starPath() {
            Path path = new Path();
            path.moveTo(12f, 3.6f);
            path.lineTo(14.6f, 9.2f);
            path.lineTo(20.6f, 9.9f);
            path.lineTo(16.1f, 13.9f);
            path.lineTo(17.5f, 19.8f);
            path.lineTo(12f, 16.6f);
            path.lineTo(6.5f, 19.8f);
            path.lineTo(7.9f, 13.9f);
            path.lineTo(3.4f, 9.9f);
            path.lineTo(9.4f, 9.2f);
            path.close();
            return path;
        }

        private static Path sparklePath(float cx, float cy, float r) {
            Path path = new Path();
            float w = r * 0.32f;
            path.moveTo(cx, cy - r);
            path.lineTo(cx + w, cy - w);
            path.lineTo(cx + r, cy);
            path.lineTo(cx + w, cy + w);
            path.lineTo(cx, cy + r);
            path.lineTo(cx - w, cy + w);
            path.lineTo(cx - r, cy);
            path.lineTo(cx - w, cy - w);
            path.close();
            return path;
        }

        private static void drawGlyph(Canvas c, int type, Paint p) {
            Path path = new Path();
            switch (type) {
                case TAB_SHELF:

                    c.drawRect(4.5f, 5f, 8.5f, 19f, p);
                    c.drawRect(10f, 5f, 14f, 19f, p);
                    path.moveTo(16.2f, 5.6f);
                    path.lineTo(19.8f, 7.2f);
                    path.lineTo(16.6f, 18.6f);
                    path.lineTo(13f, 17f);
                    path.close();
                    c.drawPath(path, p);
                    break;
                case TAB_DISCOVER:
                    c.drawCircle(12f, 12f, 8.5f, p);
                    path.moveTo(15.8f, 8.2f);
                    path.lineTo(13.4f, 13.4f);
                    path.lineTo(8.2f, 15.8f);
                    path.lineTo(10.6f, 10.6f);
                    path.close();
                    c.drawPath(path, p);
                    break;
                case TAB_SOURCE:

                    path.moveTo(12f, 3.8f);
                    path.lineTo(20f, 8.3f);
                    path.lineTo(12f, 12.8f);
                    path.lineTo(4f, 8.3f);
                    path.close();
                    c.drawPath(path, p);
                    path.reset();
                    path.moveTo(4.8f, 13.2f);
                    path.lineTo(12f, 17.3f);
                    path.lineTo(19.2f, 13.2f);
                    c.drawPath(path, p);
                    path.reset();
                    path.moveTo(4.8f, 17.4f);
                    path.lineTo(12f, 21.2f);
                    path.lineTo(19.2f, 17.4f);
                    c.drawPath(path, p);
                    break;
                case TAB_MINE:
                    c.drawCircle(12f, 8.2f, 3.6f, p);
                    path.moveTo(4.8f, 20f);
                    path.quadTo(12f, 12.6f, 19.2f, 20f);
                    c.drawPath(path, p);
                    break;
                case BACK:
                    path.moveTo(14.8f, 5f);
                    path.lineTo(8f, 12f);
                    path.lineTo(14.8f, 19f);
                    c.drawPath(path, p);
                    break;
                case PLUS:
                    c.drawLine(12f, 5f, 12f, 19f, p);
                    c.drawLine(5f, 12f, 19f, 12f, p);
                    break;
                case SEARCH:
                    c.drawCircle(10.8f, 10.8f, 6.6f, p);
                    c.drawLine(15.6f, 15.6f, 20.4f, 20.4f, p);
                    break;
                case LIST:
                    c.drawLine(9f, 7f, 20f, 7f, p);
                    c.drawLine(9f, 12f, 20f, 12f, p);
                    c.drawLine(9f, 17f, 20f, 17f, p);
                    Paint fill = new Paint(p);
                    fill.setStyle(Paint.Style.FILL);
                    c.drawCircle(4.8f, 7f, 1.5f, fill);
                    c.drawCircle(4.8f, 12f, 1.5f, fill);
                    c.drawCircle(4.8f, 17f, 1.5f, fill);
                    break;
                case GEAR: {
                    c.drawCircle(12f, 12f, 3.1f, p);
                    for (int i = 0; i < 8; i++) {
                        double a = Math.PI / 4 * i + Math.PI / 8;
                        float x1 = 12f + (float) Math.cos(a) * 5.6f;
                        float y1 = 12f + (float) Math.sin(a) * 5.6f;
                        float x2 = 12f + (float) Math.cos(a) * 8.2f;
                        float y2 = 12f + (float) Math.sin(a) * 8.2f;
                        c.drawLine(x1, y1, x2, y2, p);
                    }
                    break;
                }
                case CLOSE:
                    c.drawLine(6f, 6f, 18f, 18f, p);
                    c.drawLine(18f, 6f, 6f, 18f, p);
                    break;
                case TRASH:
                    c.drawLine(4.5f, 7.5f, 19.5f, 7.5f, p);
                    path.moveTo(6.5f, 7.5f);
                    path.lineTo(7.6f, 19.5f);
                    path.lineTo(16.4f, 19.5f);
                    path.lineTo(17.5f, 7.5f);
                    c.drawPath(path, p);
                    c.drawLine(10f, 4.5f, 14f, 4.5f, p);
                    c.drawLine(10f, 11f, 10f, 16f, p);
                    c.drawLine(14f, 11f, 14f, 16f, p);
                    break;
                case INFO:
                    c.drawCircle(12f, 12f, 8.6f, p);
                    c.drawLine(12f, 11f, 12f, 16.4f, p);
                    Paint dot = new Paint(p);
                    dot.setStyle(Paint.Style.FILL);
                    c.drawCircle(12f, 7.8f, 1.4f, dot);
                    break;
                case CHECK:
                    path.moveTo(4.8f, 12.6f);
                    path.lineTo(9.8f, 17.4f);
                    path.lineTo(19.2f, 6.8f);
                    c.drawPath(path, p);
                    break;
                case BOOK_OPEN:
                    path.moveTo(12f, 6.2f);
                    path.cubicTo(9.2f, 4.6f, 6.2f, 4.6f, 4f, 5.4f);
                    path.lineTo(4f, 18.6f);
                    path.cubicTo(6.2f, 17.8f, 9.2f, 17.8f, 12f, 19.4f);
                    path.cubicTo(14.8f, 17.8f, 17.8f, 17.8f, 20f, 18.6f);
                    path.lineTo(20f, 5.4f);
                    path.cubicTo(17.8f, 4.6f, 14.8f, 4.6f, 12f, 6.2f);
                    c.drawPath(path, p);
                    c.drawLine(12f, 6.2f, 12f, 19.4f, p);
                    break;
                case CHEVRON_RIGHT:
                    path.moveTo(9.2f, 5f);
                    path.lineTo(16f, 12f);
                    path.lineTo(9.2f, 19f);
                    c.drawPath(path, p);
                    break;
                case MOON:
                    path.moveTo(19.5f, 15.5f);
                    path.cubicTo(14f, 19f, 6f, 15.5f, 5f, 8.5f);
                    path.cubicTo(4.6f, 6f, 5.4f, 4f, 6.6f, 3.6f);
                    path.cubicTo(5f, 7.5f, 8.5f, 11f, 12.5f, 11.8f);
                    path.cubicTo(15f, 12.4f, 17.8f, 12f, 19.5f, 15.5f);
                    c.drawPath(path, p);
                    break;
                case SUN:
                    c.drawCircle(12f, 12f, 4f, p);
                    for (int i = 0; i < 8; i++) {
                        double a = Math.PI / 4 * i;
                        float x1 = 12f + (float) Math.cos(a) * 6.4f;
                        float y1 = 12f + (float) Math.sin(a) * 6.4f;
                        float x2 = 12f + (float) Math.cos(a) * 8.6f;
                        float y2 = 12f + (float) Math.sin(a) * 8.6f;
                        c.drawLine(x1, y1, x2, y2, p);
                    }
                    break;
                case IMPORT_FILE:
                    path.moveTo(7f, 3.8f);
                    path.lineTo(14.5f, 3.8f);
                    path.lineTo(18.5f, 7.8f);
                    path.lineTo(18.5f, 20.2f);
                    path.lineTo(7f, 20.2f);
                    path.close();
                    c.drawPath(path, p);
                    c.drawLine(12.8f, 10.5f, 12.8f, 16.5f, p);
                    path.reset();
                    path.moveTo(9.8f, 13.8f);
                    path.lineTo(12.8f, 16.8f);
                    path.lineTo(15.8f, 13.8f);
                    c.drawPath(path, p);
                    break;
                case PASTE:
                    c.drawRect(6.5f, 5f, 17.5f, 20f, p);
                    path.moveTo(9.5f, 5f);
                    path.lineTo(9.5f, 3.6f);
                    path.lineTo(14.5f, 3.6f);
                    path.lineTo(14.5f, 5f);
                    c.drawPath(path, p);
                    c.drawLine(9.8f, 11f, 14.2f, 11f, p);
                    c.drawLine(9.8f, 14.6f, 14.2f, 14.6f, p);
                    break;
                case REFRESH: {
                    path.arcTo(4f, 4f, 20f, 20f, -60f, 260f, false);
                    c.drawPath(path, p);
                    path.reset();
                    path.moveTo(18.6f, 3.4f);
                    path.lineTo(18.2f, 8.6f);
                    path.lineTo(13.4f, 7.2f);
                    c.drawPath(path, p);
                    break;
                }
                case OVERVIEW:
                    path.moveTo(12f, 6.2f);
                    path.cubicTo(9.2f, 4.6f, 6.2f, 4.6f, 4f, 5.4f);
                    path.lineTo(4f, 18.6f);
                    path.cubicTo(6.2f, 17.8f, 9.2f, 17.8f, 12f, 19.4f);
                    path.cubicTo(14.8f, 17.8f, 17.8f, 17.8f, 20f, 18.6f);
                    path.lineTo(20f, 5.4f);
                    path.cubicTo(17.8f, 4.6f, 14.8f, 4.6f, 12f, 6.2f);
                    c.drawPath(path, p);
                    c.drawLine(12f, 6.2f, 12f, 19.4f, p);
                    Paint spark = new Paint(p);
                    spark.setStyle(Paint.Style.FILL);
                    c.drawPath(sparklePath(18.4f, 4.6f, 2.6f), spark);
                    break;
                case TAB_VIDEO:
                    c.drawRoundRect(3.6f, 5f, 20.4f, 19f, 2.4f, 2.4f, p);
                    c.drawLine(7.6f, 5f, 7.6f, 19f, p);
                    c.drawLine(16.4f, 5f, 16.4f, 19f, p);
                    c.drawLine(3.6f, 9.6f, 7.6f, 9.6f, p);
                    c.drawLine(3.6f, 14.4f, 7.6f, 14.4f, p);
                    c.drawLine(16.4f, 9.6f, 20.4f, 9.6f, p);
                    c.drawLine(16.4f, 14.4f, 20.4f, 14.4f, p);
                    path.moveTo(10.4f, 9.4f);
                    path.lineTo(14.8f, 12f);
                    path.lineTo(10.4f, 14.6f);
                    path.close();
                    c.drawPath(path, p);
                    break;
                case PLAY: {
                    Paint fillPlay = new Paint(p);
                    fillPlay.setStyle(Paint.Style.FILL);
                    path.moveTo(7f, 4.6f);
                    path.lineTo(19.4f, 12f);
                    path.lineTo(7f, 19.4f);
                    path.close();
                    c.drawPath(path, fillPlay);
                    break;
                }
                case PAUSE: {
                    Paint fillPause = new Paint(p);
                    fillPause.setStyle(Paint.Style.FILL);
                    c.drawRoundRect(6f, 4.8f, 9.6f, 19.2f, 1.2f, 1.2f, fillPause);
                    c.drawRoundRect(14.4f, 4.8f, 18f, 19.2f, 1.2f, 1.2f, fillPause);
                    break;
                }
                case PREV: {
                    Paint fillPrev = new Paint(p);
                    fillPrev.setStyle(Paint.Style.FILL);
                    c.drawRoundRect(5f, 5f, 7.4f, 19f, 1f, 1f, fillPrev);
                    path.moveTo(19f, 5f);
                    path.lineTo(9.4f, 12f);
                    path.lineTo(19f, 19f);
                    path.close();
                    c.drawPath(path, fillPrev);
                    break;
                }
                case NEXT: {
                    Paint fillNext = new Paint(p);
                    fillNext.setStyle(Paint.Style.FILL);
                    c.drawRoundRect(16.6f, 5f, 19f, 19f, 1f, 1f, fillNext);
                    path.moveTo(5f, 5f);
                    path.lineTo(14.6f, 12f);
                    path.lineTo(5f, 19f);
                    path.close();
                    c.drawPath(path, fillNext);
                    break;
                }
                case STAR:
                    c.drawPath(starPath(), p);
                    break;
                case LOCK:
                    c.drawRoundRect(5.5f, 10.5f, 18.5f, 20f, 2f, 2f, p);
                    path.moveTo(8.5f, 10.5f);
                    path.lineTo(8.5f, 7.5f);
                    path.arcTo(new android.graphics.RectF(8.5f, 4f, 15.5f, 11f), 180f, 180f);
                    path.lineTo(15.5f, 10.5f);
                    c.drawPath(path, p);
                    c.drawCircle(12f, 15.2f, 1.6f, p);
                    break;
                case TAB_HOME:
                    path.moveTo(4f, 11f);
                    path.lineTo(12f, 4f);
                    path.lineTo(20f, 11f);
                    c.drawPath(path, p);
                    path.reset();
                    path.moveTo(6f, 9.6f);
                    path.lineTo(6f, 20f);
                    path.lineTo(18f, 20f);
                    path.lineTo(18f, 9.6f);
                    c.drawPath(path, p);
                    c.drawRoundRect(10f, 14f, 14f, 20f, 1f, 1f, p);
                    break;
                case TAB_MUSIC:
                    path.moveTo(9f, 18.4f);
                    path.lineTo(9f, 5.4f);
                    path.lineTo(19f, 3.8f);
                    path.lineTo(19f, 16.4f);
                    c.drawPath(path, p);
                    c.drawCircle(6.6f, 18.4f, 2.6f, p);
                    c.drawCircle(16.6f, 16.4f, 2.6f, p);
                    break;
                case HEART:
                    path.moveTo(12f, 20f);
                    path.cubicTo(5f, 15.4f, 3.4f, 11.6f, 3.4f, 8.8f);
                    path.cubicTo(3.4f, 5.9f, 5.6f, 4f, 8.2f, 4f);
                    path.cubicTo(10f, 4f, 11.4f, 5f, 12f, 6.4f);
                    path.cubicTo(12.6f, 5f, 14f, 4f, 15.8f, 4f);
                    path.cubicTo(18.4f, 4f, 20.6f, 5.9f, 20.6f, 8.8f);
                    path.cubicTo(20.6f, 11.6f, 19f, 15.4f, 12f, 20f);
                    path.close();
                    c.drawPath(path, p);
                    break;
                case EDIT:
                    path.moveTo(4f, 20f);
                    path.lineTo(5.2f, 15.6f);
                    path.lineTo(16.8f, 4f);
                    path.lineTo(20f, 7.2f);
                    path.lineTo(8.4f, 18.8f);
                    path.close();
                    c.drawPath(path, p);
                    c.drawLine(14.8f, 6f, 18f, 9.2f, p);
                    break;
                case MORE: {
                    Paint fillMore = new Paint(p);
                    fillMore.setStyle(Paint.Style.FILL);
                    c.drawCircle(5f, 12f, 1.7f, fillMore);
                    c.drawCircle(12f, 12f, 1.7f, fillMore);
                    c.drawCircle(19f, 12f, 1.7f, fillMore);
                    break;
                }
                case SHUFFLE:
                    path.moveTo(3.6f, 6.4f);
                    path.lineTo(8f, 6.4f);
                    path.cubicTo(12f, 6.4f, 12f, 17.6f, 16f, 17.6f);
                    path.lineTo(20.4f, 17.6f);
                    c.drawPath(path, p);
                    path.reset();
                    path.moveTo(3.6f, 17.6f);
                    path.lineTo(8f, 17.6f);
                    path.cubicTo(10.4f, 17.6f, 11.4f, 14.6f, 12.8f, 12f);
                    c.drawPath(path, p);
                    path.reset();
                    path.moveTo(13.6f, 10.4f);
                    path.cubicTo(14.6f, 8.2f, 15.4f, 6.4f, 20.4f, 6.4f);
                    c.drawPath(path, p);
                    path.reset();
                    path.moveTo(17.4f, 3.8f);
                    path.lineTo(20.6f, 6.4f);
                    path.lineTo(17.4f, 9f);
                    c.drawPath(path, p);
                    path.reset();
                    path.moveTo(17.4f, 15f);
                    path.lineTo(20.6f, 17.6f);
                    path.lineTo(17.4f, 20.2f);
                    c.drawPath(path, p);
                    break;
                case REPEAT:
                    path.moveTo(17.4f, 5.4f);
                    path.lineTo(20.4f, 8.4f);
                    path.lineTo(17.4f, 11.4f);
                    c.drawPath(path, p);
                    path.reset();
                    path.moveTo(20.4f, 8.4f);
                    path.lineTo(8f, 8.4f);
                    path.cubicTo(5f, 8.4f, 3.6f, 10.4f, 3.6f, 13f);
                    c.drawPath(path, p);
                    path.reset();
                    path.moveTo(6.6f, 18.6f);
                    path.lineTo(3.6f, 15.6f);
                    path.lineTo(6.6f, 12.6f);
                    c.drawPath(path, p);
                    path.reset();
                    path.moveTo(3.6f, 15.6f);
                    path.lineTo(16f, 15.6f);
                    path.cubicTo(19f, 15.6f, 20.4f, 13.6f, 20.4f, 11f);
                    c.drawPath(path, p);
                    break;
                default:
                    c.drawCircle(12f, 12f, 8f, p);
                    break;
            }
        }
    }
}
