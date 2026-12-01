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
 * <p>当前提供：粉色蝴蝶结、白猫脸（1.0.1 重绘：白宽椭圆脸 + 竖椭圆黑眼 + 黄椭圆鼻 +
 * 无嘴 + 每侧三根胡须 + 右耳大蝴蝶结）。绘制在 48x48 网格内，颜色取粉系定值。
 * 固有尺寸在构造时定死（吸取 Icons 的教训：
 * 不依赖 bounds，否则框架复制出的实例会画不出来）。</p>
 */
public final class DecoArt {

    // 粉系定值
    private static final int PINK_FILL = 0xFFF971A5;   // 蝴蝶结主填充（1.0.1 略加深，更接近经典红粉）
    private static final int PINK_DEEP = 0xFFE7548A;   // 描线 / 结心
    private static final int PINK_LIGHT = 0xFFFFC7D9;  // 高光 / 内耳

    private DecoArt() {}

    /** 粉色蝴蝶结（页头点缀 / 主题预览卡）。 */
    public static Drawable bow(Context ctx, float sizeDp) {
        return new DecoDrawable(ctx, DecoDrawable.BOW, sizeDp);
    }

    /** 简笔小猫脸（空状态插图主角）。 */
    public static Drawable catFace(Context ctx, float sizeDp) {
        return new DecoDrawable(ctx, DecoDrawable.CAT, sizeDp);
    }

    // 1.0 清理：heart()/HEART 图形零调用（全局检索确认），连同 drawHeart 与
    // 仅为它服务的 color 参数一并删除

    private static final class DecoDrawable extends Drawable {
        static final int BOW = 1;
        static final int CAT = 2;

        private final int kind;
        private final int sizePx;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);

        DecoDrawable(Context ctx, int kind, float sizeDp) {
            this.kind = kind;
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
            final int k = kind, s = sizePx;
            return new ConstantState() {
                @Override public Drawable newDrawable() {
                    DecoDrawable d = new DecoDrawable(k, s);
                    return d;
                }
                @Override public int getChangingConfigurations() { return 0; }
            };
        }

        // 直接按像素尺寸构造（供 ConstantState 复制）
        private DecoDrawable(int kind, int sizePx) {
            this.kind = kind;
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
            invalidateSelf();
        }

        @Override public void setColorFilter(ColorFilter cf) {
            fill.setColorFilter(cf); stroke.setColorFilter(cf); line.setColorFilter(cf);
            invalidateSelf();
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

        /**
         * 小猫脸（1.0.1 按经典白猫形象重绘）：白色宽椭圆脸、深色轮廓、竖椭圆黑眼、
         * 黄色椭圆小鼻子、没有嘴巴、每侧三根胡须、右耳上方一枚大蝴蝶结。
         * 深色模式下脸保持奶白（经典形象在深底上更醒目），不随底色变深。
         */
        private void drawCat(Canvas c) {
            int lineColor = 0xFF46303A; // 深梅棕轮廓（近黑但带暖意，浅/深底都成立）
            line.setColor(lineColor);

            // 耳朵（先画，压在脸轮廓下层）：略圆的三角耳
            Path earL = new Path();
            earL.moveTo(10.5f, 14.5f);
            earL.lineTo(8.6f, 4.6f);
            earL.lineTo(20f, 9.2f);
            earL.close();
            Path earR = new Path();
            earR.moveTo(37.5f, 14.5f);
            earR.lineTo(39.4f, 4.6f);
            earR.lineTo(28f, 9.2f);
            earR.close();
            fill.setColor(0xFFFFFBFC);
            c.drawPath(earL, fill);
            c.drawPath(earR, fill);
            // 内耳（浅粉小三角）
            fill.setColor(PINK_LIGHT);
            Path earInL = new Path();
            earInL.moveTo(12.2f, 12.6f);
            earInL.lineTo(11.2f, 7.6f);
            earInL.lineTo(17.2f, 10.2f);
            earInL.close();
            c.drawPath(earInL, fill);
            Path earInR = new Path();
            earInR.moveTo(35.8f, 12.6f);
            earInR.lineTo(36.8f, 7.6f);
            earInR.lineTo(30.8f, 10.2f);
            earInR.close();
            c.drawPath(earInR, fill);
            line.setStrokeWidth(2.5f);
            c.drawPath(earL, line);
            c.drawPath(earR, line);

            // 脸：圆润的宽椭圆（横宽纵扁，比例更接近经典形象）
            fill.setColor(0xFFFFFBFC);
            c.drawOval(5f, 10.5f, 43f, 42f, fill);
            c.drawOval(5f, 10.5f, 43f, 42f, line);

            // 眼睛：竖椭圆黑点（高大于宽）
            fill.setColor(0xFF2B1B21);
            c.drawOval(16.1f, 22.6f, 18.7f, 27.8f, fill);
            c.drawOval(29.3f, 22.6f, 31.9f, 27.8f, fill);

            // 鼻子：黄色小椭圆，居中、略低于眼睛，细描边
            fill.setColor(0xFFFFC93C);
            c.drawOval(21.5f, 28.1f, 26.5f, 31.5f, fill);
            line.setStrokeWidth(1.1f);
            c.drawOval(21.5f, 28.1f, 26.5f, 31.5f, line);
            // 经典形象没有嘴巴：鼻下不画任何线条

            // 胡须：每侧三根（上扬 / 水平 / 下斜），深色、中等粗细
            line.setStrokeWidth(1.7f);
            c.drawLine(2.6f, 24.2f, 11f, 25.8f, line);
            c.drawLine(2.2f, 28.8f, 11f, 29.2f, line);
            c.drawLine(3f, 33.4f, 11.2f, 32.4f, line);
            c.drawLine(45.4f, 24.2f, 37f, 25.8f, line);
            c.drawLine(45.8f, 28.8f, 37f, 29.2f, line);
            c.drawLine(45f, 33.4f, 36.8f, 32.4f, line);

            // 右耳上方的大蝴蝶结（经典位置：压在右耳尖外侧）
            drawBow(c, 36.8f, 7.6f, 0.55f);
        }
    }
}
