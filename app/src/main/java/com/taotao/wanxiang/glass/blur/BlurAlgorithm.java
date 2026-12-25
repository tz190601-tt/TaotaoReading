/* Adapted from Dimezis/BlurView under Apache-2.0. Package and integration changed for TaotaoReading. */
package com.taotao.wanxiang.glass.blur;

import android.graphics.Bitmap;
import android.graphics.Canvas;

public interface BlurAlgorithm {

    Bitmap blur(Bitmap bitmap, float blurRadius);

    void destroy();

    boolean canModifyBitmap();

        Bitmap.Config getSupportedBitmapConfig();

    void render(Canvas canvas, Bitmap bitmap);
}
