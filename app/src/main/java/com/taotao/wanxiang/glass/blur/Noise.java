/* Adapted from Dimezis/BlurView under Apache-2.0. Package and integration changed for TaotaoReading. */
package com.taotao.wanxiang.glass.blur;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;

class Noise {
    private static Paint noisePaint;

    static void apply(Canvas canvas, int width, int height) {
        initPaint();
        if (noisePaint == null) {

            return;
        }
        canvas.drawRect(0, 0, width, height, noisePaint);
    }

    private static void initPaint() {
        if (noisePaint == null) {
            Bitmap alphaBitmap = getNoiseBitmap();
            if (alphaBitmap == null) {
                return;
            }
            noisePaint = new Paint();
            noisePaint.setAntiAlias(true);
            noisePaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
            noisePaint.setShader(new BitmapShader(alphaBitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        }
    }

    private static Bitmap getNoiseBitmap() {
        final int size = 64;
        int[] pixels = new int[size * size];
        int seed = 0x6D2B79F5;
        for (int i = 0; i < pixels.length; i++) {
            seed ^= seed << 13;
            seed ^= seed >>> 17;
            seed ^= seed << 5;
            int alpha = 6 + ((seed >>> 24) & 15);
            pixels[i] = (alpha << 24) | 0x59D7FF;
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888);
    }
}
