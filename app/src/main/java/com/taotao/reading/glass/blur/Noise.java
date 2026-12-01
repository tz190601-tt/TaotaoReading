package com.taotao.reading.glass.blur;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;


class Noise {
    private static Paint noisePaint;

    static void apply(Canvas canvas, Context context, int width, int height) {
        initPaint(context);
        if (noisePaint == null) {
            // 噪点图资源解码失败时跳过噪点层，不让装饰效果拖垮绘制
            return;
        }
        canvas.drawRect(0, 0, width, height, noisePaint);
    }

    private static void initPaint(Context context) {
        if (noisePaint == null) {
            Bitmap alphaBitmap = getNoiseBitmap(context);
            if (alphaBitmap == null) {
                return;
            }
            noisePaint = new Paint();
            noisePaint.setAntiAlias(true);
            noisePaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
            noisePaint.setShader(new BitmapShader(alphaBitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        }
    }

        private static Bitmap getNoiseBitmap(Context context) {
        Bitmap bitmap = BitmapFactory.decodeResource(context.getResources(), com.taotao.reading.R.drawable.blue_noise);
        // 1.0 审查修复（vendor）：解码失败返回 null 时原代码直接 NPE
        if (bitmap == null) {
            return null;
        }
        Bitmap alphaBitmap = Bitmap.createBitmap(bitmap.getWidth(), bitmap.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(alphaBitmap);
        Paint paint = new Paint();
        paint.setAlpha(38); // 15% opacity
        canvas.drawBitmap(bitmap, 0, 0, paint);
        return alphaBitmap;
    }
}
