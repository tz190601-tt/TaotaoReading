/* Adapted from Dimezis/BlurView under Apache-2.0. Package and integration changed for TaotaoReading. */
package com.taotao.wanxiang.glass.blur;

import android.graphics.Bitmap;
import android.graphics.Canvas;

public class BlurViewCanvas extends Canvas {
    public BlurViewCanvas(Bitmap bitmap) {
        super(bitmap);
    }
}
