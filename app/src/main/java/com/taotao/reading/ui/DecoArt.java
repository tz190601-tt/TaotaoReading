package com.taotao.reading.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import com.taotao.reading.util.Dimen;

/**
 * 主题装饰元素：全部用 Canvas/Path 代码自绘的原创简笔造型，不使用任何外部图片素材。
 *
 * <p>当前提供：粉色蝴蝶结、简笔小猫脸（圆脸 + 三角耳 + 胡须 + 鼻尖，右耳别蝴蝶结）、
 * 小爱心。绘制在 48x48 网格内，颜色取粉系定值（奶油粉填充 + 深粉描线），
 * 深色模式下描线自动提亮。固有尺寸在构造时定死（吸取 Icons 的教训：
 * 不依赖 bounds，否则框架复制出的实例会画不出来）。</p>
 */
public final class DecoArt {

    // 粉系定值
    private static final int PINK_FILL = 0xFFF78FB3;   // 蝴蝶结主填充
    private static final int PINK_DEEP = 0xFFE7548A;   // 描线 / 结心
    private static final int PINK_LIGHT = 0xFFFFC7D9;  // 高光 / 内耳
    private static final int LINE_LIGHT = 0xFF7A4A56;  // 浅色模式猫脸描线（棕粉）
    private static final int LINE_DARK = 0xFFF3C6D3;   // 深色模式猫脸描线

    private DecoArt() {}

    /** 粉色蝴蝶结（页头点缀 / 主题预览卡）。 */
    public static Drawable bow(Context ctx, float sizeDp) {
        return new DecoDrawable(ctx, DecoDrawable.BOW, 0, sizeDp);
    }

    /** 简笔小猫脸（空状态插图主角）。 */
    public static Drawable catFace(Context ctx, float sizeDp) {
        return new DecoDrawable(ctx, DecoDrawable.CAT, 0, sizeDp);
    }

    /** 小爱心（指定颜色填充）。 */
    public static Drawable heart(Context ctx, int color, float sizeDp) {
        return new DecoDrawable(ctx, DecoDrawable.HEART, color, sizeDp);
    }

    private static final class DecoDrawable extends Drawable {
        static final int BOW = 1;
        static final int CAT = 2;
        static final int HEART = 3;

        private final int kind;
        private final int color;
        private final int sizePx;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);

        DecoDrawable(Context ctx, int kind, int color, float sizeDp) {
            this.kind = kind;
            this.color = color;
            this.sizePx = Math.max(1, Dimen.dp(ctx, sizeDp));
            fill.setStyle(Paint.Style.FILL);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public Drawable mutate() { return this; }

        @Override
        public ConstantState getConstantState() {
            final int k = kind, c = color, s = sizePx;
            return new ConstantState() {
                @Override public Drawable newDrawable() {
                    DecoDrawable d = new DecoDrawable(k, c, s);
                    return d;
                }
                @Override public int getChangingConfigurations() { return 0; }
            };
        }

        // 直接按像素尺寸构造（供 ConstantState 复制）
        private DecoDrawable(int kind, int color, int sizePx) {
            this.kind = kind;
            this.color = color;
            this.sizePx = Math.max(1, sizePx);
            fill.setStyle(Paint.Style.FILL);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override public void setAlpha(int alpha) {
            fill.setAlpha(alpha); stroke.setAlpha(alpha); line.setAlpha(alpha);
        }

        @Override public void setColorFilter(ColorFilter cf) {
            fill.setColorFilter(cf); stroke.setColorFilter(cf); line.setColorFilter(cf);
        }

        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        @Override public int getIntrinsicWidth() { return sizePx; }
        @Override public int getIntrinsicHeight() { return sizePx; }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            int w = b.width() > 0 ? b.width() : sizePx;
            int left = b.width() > 0 ? b.left : 0;
            int top = b.width() > 0 ? b.top : 0;
            if (w <= 0) return;
            float s = w / 48f;
            canvas.save();
            canvas.translate(left, top);
            canvas.scale(s, s);
            switch (kind) {
                case BOW: drawBow(canvas, 24f, 24f, 1f); break;
                case CAT: drawCat(canvas); break;
                case HEART: drawHeart(canvas, 24f, 25f, 1f, color); break;
                default: break;
            }
            canvas.restore();
        }

        /**
         * 蝴蝶结：左右两片缎带环 + 中央结心 + 两条小飘带。
         * 以 (cx, cy) 为结心，scale 控制整体大小（48 网格内满幅约 40 宽）。
         */
        private void drawBow(Canvas c, float cx, float cy, float scale) {
            c.save();
            c.translate(cx, cy);
            c.scale(scale, scale);
            c.translate(-24f, -24f);

            Path loop = new Path();
            // 左环：从结心向左上张开的泪滴形
            loop.moveTo(23f, 24f);
            loop.cubicTo(14f, 12f, 4f, 10f, 3.4f, 17f);
            loop.cubicTo(3f, 22f, 8f, 26f, 23f, 24f);
            // 右环（镜像）
            Path loopR = new Path();
            loopR.moveTo(25f, 24f);
            loopR.cubicTo(34f, 12f, 44f, 10f, 44.6f, 17f);
            loopR.cubicTo(45f, 22f, 40f, 26f, 25f, 24f);

            fill.setColor(PINK_FILL);
            c.drawPath(loop, fill);
            c.drawPath(loopR, fill);

            // 环内阴影小片（增加层次）
            fill.setColor(PINK_LIGHT);
            Path inner = new Path();
            inner.moveTo(21f, 23.4f);
            inner.cubicTo(15f, 16f, 9f, 14.6f, 8.6f, 18f);
            inner.cubicTo(8.3f, 20.6f, 12f, 22.6f, 21f, 23.4f);
            c.drawPath(inner, fill);
            Path innerR = new Path();
            innerR.moveTo(27f, 23.4f);
            innerR.cubicTo(33f, 16f, 39f, 14.6f, 39.4f, 18f);
            innerR.cubicTo(39.7f, 20.6f, 36f, 22.6f, 27f, 23.4f);
            c.drawPath(innerR, fill);

            // 两条小飘带
            stroke.setColor(PINK_DEEP);
            stroke.setStrokeWidth(2.6f);
            Path tail = new Path();
            tail.moveTo(21f, 27f);
            tail.lineTo(17.5f, 35f);
            tail.lineTo(21.5f, 33.6f);
            tail.lineTo(24f, 36.4f);
            c.drawPath(tail, stroke);
            Path tailR = new Path();
            tailR.moveTo(27f, 27f);
            tailR.lineTo(30.5f, 35f);
            tailR.lineTo(26.5f, 33.6f);
            tailR.lineTo(24f, 36.4f);
            c.drawPath(tailR, stroke);

            // 外轮廓描线
            stroke.setStrokeWidth(2.2f);
            c.drawPath(loop, stroke);
            c.drawPath(loopR, stroke);

            // 结心
            fill.setColor(PINK_DEEP);
            c.drawCircle(24f, 24f, 4.6f, fill);
            fill.setColor(0xFFFFD9E6);
            c.drawCircle(22.6f, 22.4f, 1.5f, fill);
            c.restore();
        }

        /** 简笔小猫脸：圆脸、三角耳、点眼、粉鼻、小嘴、三对胡须，右耳一枚蝴蝶结。 */
        private void drawCat(Canvas c) {
            int lineColor = Design.dark ? LINE_DARK : LINE_LIGHT;
            line.setColor(lineColor);
            line.setStrokeWidth(2.4f);

            // 耳朵（先画，压在脸轮廓下层）
            Path earL = new Path();
            earL.moveTo(11f, 15f);
            earL.lineTo(9.6f, 5.4f);
            earL.lineTo(19.5f, 9.6f);
            earL.close();
            Path earR = new Path();
            earR.moveTo(37f, 15f);
            earR.lineTo(38.4f, 5.4f);
            earR.lineTo(28.5f, 9.6f);
            earR.close();
            fill.setColor(Design.dark ? 0xFF3C2B32 : Color.WHITE);
            c.drawPath(earL, fill);
            c.drawPath(earR, fill);
            fill.setColor(PINK_LIGHT);
            Path earInL = new Path();
            earInL.moveTo(12.6f, 13.4f);
            earInL.lineTo(11.8f, 8.2f);
            earInL.lineTo(17.4f, 10.6f);
            earInL.close();
            c.drawPath(earInL, fill);
            c.drawPath(earL, line);
            c.drawPath(earR, line);

            // 脸（圆润椭圆）
            fill.setColor(Design.dark ? 0xFF3C2B32 : Color.WHITE);
            c.drawOval(6.5f, 11f, 41.5f, 41f, fill);
            c.drawOval(6.5f, 11f, 41.5f, 41f, line);

            // 眼睛（圆点）
            fill.setColor(lineColor);
            c.drawCircle(17.5f, 25f, 1.9f, fill);
            c.drawCircle(30.5f, 25f, 1.9f, fill);

            // 鼻子（粉色小椭圆）+ 嘴（两瓣小弧）
            fill.setColor(PINK_DEEP);
            c.drawOval(22.2f, 29.2f, 25.8f, 32f, fill);
            line.setStrokeWidth(1.7f);
            Path mouth = new Path();
            mouth.moveTo(24f, 32f);
            mouth.cubicTo(22.8f, 34.2f, 20.4f, 34.4f, 19.2f, 33f);
            mouth.moveTo(24f, 32f);
            mouth.cubicTo(25.2f, 34.2f, 27.6f, 34.4f, 28.8f, 33f);
            c.drawPath(mouth, line);

            // 胡须（左右各三根）
            line.setStrokeWidth(1.6f);
            c.drawLine(3.4f, 27.5f, 11.5f, 28.6f, line);
            c.drawLine(3.8f, 31.6f, 11.5f, 31.4f, line);
            c.drawLine(4.6f, 35.4f, 11.8f, 34f, line);
            c.drawLine(44.6f, 27.5f, 36.5f, 28.6f, line);
            c.drawLine(44.2f, 31.6f, 36.5f, 31.4f, line);
            c.drawLine(43.4f, 35.4f, 36.2f, 34f, line);

            // 右耳蝴蝶结（缩小版，落在右耳根部）
            drawBow(c, 36.5f, 9.5f, 0.42f);
        }

        /** 小爱心：两瓣贝塞尔 + 尖角收尾。 */
        private void drawHeart(Canvas c, float cx, float cy, float scale, int color) {
            c.save();
            c.translate(cx, cy);
            c.scale(scale, scale);
            c.translate(-24f, -24f);
            Path h = new Path();
            h.moveTo(24f, 38f);
            h.cubicTo(8f, 26f, 7f, 15f, 13.5f, 11.6f);
            h.cubicTo(18.4f, 9f, 23f, 12.4f, 24f, 17f);
            h.cubicTo(25f, 12.4f, 29.6f, 9f, 34.5f, 11.6f);
            h.cubicTo(41f, 15f, 40f, 26f, 24f, 38f);
            fill.setColor(color != 0 ? color : PINK_FILL);
            c.drawPath(h, fill);
            c.restore();
        }
    }
}
