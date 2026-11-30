package com.taotao.reading.glass.blur;

import android.graphics.Bitmap;
import android.graphics.Canvas;


// Serves purely as a marker of a Canvas used in BlurView
// to skip drawing itself and other BlurViews on the View hierarchy snapshot
public class BlurViewCanvas extends Canvas {
    public BlurViewCanvas(Bitmap bitmap) {
        super(bitmap);
    }
}
