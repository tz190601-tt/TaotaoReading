package com.taotao.reading.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import com.taotao.reading.util.Dimen;

/**
 * 全 App 统一线性图标（24x24 网格、圆头描边），程序化绘制，避免引入额外资源文件，
 * 保证风格一致、颜色可随主题切换。用法：Icons.of(ctx, Icons.SEARCH, color, 24)。
 */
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

    private Icons() {}

    public static Drawable of(Context ctx, int type, int color, float sizeDp) {
        int px = Dimen.dp(ctx, sizeDp);
        // Kitty 主题下全 App 图标统一走圆润粗线风格（Design.deco 由主题应用时写入，
        // 非 Kitty 主题 kitty=false，图形与旧版逐像素一致）
        LineIcon d = new LineIcon(type, color, px, Design.deco == Design.DECO_KITTY);
        d.setBounds(0, 0, px, px);
        return d;
    }

    /**
     * 底栏专用：给 Kitty 风格图标开关「选中装饰」（右上角小蝴蝶结）。
     * 由 GlassTabBar 在刷新选中态时调用；非 LineIcon 或非 Kitty 图标调用无副作用。
     */
    public static void setTabDeco(Drawable d, boolean on) {
        if (d instanceof LineIcon) {
            LineIcon li = (LineIcon) d;
            if (li.decoOn != on) {
                li.decoOn = on;
                li.invalidateSelf();
            }
        }
    }

    private static class LineIcon extends Drawable {
        private final int type;
        private int color;
        /** 固有尺寸（px）：构造时确定，永不依赖 bounds——框架经 ConstantState 复制出的
         *  新实例 bounds 为空，若 intrinsic 读 bounds 会得到 0，ImageView 直接跳过绘制。 */
        private final int sizePx;
        /** Kitty 主题风格：更粗的圆头线条；选中装饰（小蝴蝶结）仅在此风格下绘制。 */
        private final boolean kitty;
        private boolean decoOn;
        private final Paint paint;

        LineIcon(int type, int color, int sizePx, boolean kitty) {
            this.type = type;
            this.color = color;
            this.sizePx = sizePx;
            this.kitty = kitty;
            paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public Drawable mutate() {
            // 独立实例，无共享状态，直接返回自身即可（颜色通过 setColorFilter/setTint 调整）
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
            // 捕获 type/color/sizePx/kitty/decoOn，newDrawable() 完整恢复（color 取调用时刻的当前值）
            final int capturedType = type;
            final int capturedColor = color;
            final int capturedSize = sizePx;
            final boolean capturedKitty = kitty;
            final boolean capturedDeco = decoOn;
            return new ConstantState() {
                @Override
                public Drawable newDrawable() {
                    LineIcon d = new LineIcon(capturedType, capturedColor, capturedSize, capturedKitty);
                    d.decoOn = capturedDeco;
                    return d;
                }

                @Override
                public int getChangingConfigurations() { return 0; }
            };
        }

        @Override
        public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }

        @Override
        public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); invalidateSelf(); }

        @Override
        public int getOpacity() { return PixelFormat.TRANSLUCENT; }

        @Override
        public int getIntrinsicWidth() { return sizePx; }

        @Override
        public int getIntrinsicHeight() { return sizePx; }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            // bounds 为空（框架复制的新实例尚未布局）时回退到固有尺寸绘制
            int w = b.width() > 0 ? b.width() : sizePx;
            int left = b.width() > 0 ? b.left : 0;
            int top = b.width() > 0 ? b.top : 0;
            if (w <= 0) return;
            float s = w / 24f;
            canvas.save();
            canvas.translate(left, top);
            canvas.scale(s, s);
            // 在 24 网格内描边宽约 1.7 个网格单位（随图标尺寸等比缩放）；
            // Kitty 风格加粗到 2.15，圆头圆角下视觉更圆润
            paint.setStrokeWidth(kitty ? 2.15f : 1.7f);
            drawGlyph(canvas, type, paint);
            if (kitty && decoOn) {
                drawMiniBow(canvas, paint);
            }
            canvas.restore();
        }

        /** 选中装饰：右上角一枚实心小蝴蝶结（两片环 + 结心），与图标同色（底栏还会整体套主题色滤镜）。 */
        private static void drawMiniBow(Canvas c, Paint strokePaint) {
            Paint fill = new Paint(strokePaint);
            fill.setStyle(Paint.Style.FILL);
            Path left = new Path();
            left.moveTo(19.4f, 5f);
            left.lineTo(16f, 2.7f);
            left.lineTo(16f, 7.3f);
            left.close();
            Path right = new Path();
            right.moveTo(19.4f, 5f);
            right.lineTo(22.8f, 2.7f);
            right.lineTo(22.8f, 7.3f);
            right.close();
            c.drawPath(left, fill);
            c.drawPath(right, fill);
            c.drawCircle(19.4f, 5f, 1.35f, fill);
        }

        private static void drawGlyph(Canvas c, int type, Paint p) {
            Path path = new Path();
            switch (type) {
                case TAB_SHELF:
                    // 两本直立书 + 一本斜靠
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
                    // 层叠（书源）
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
                default:
                    c.drawCircle(12f, 12f, 8f, p);
                    break;
            }
        }
    }
}
