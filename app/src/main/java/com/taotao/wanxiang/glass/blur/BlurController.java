package com.taotao.wanxiang.glass.blur;

import android.graphics.Canvas;

public interface BlurController extends BlurViewFacade {

    float DEFAULT_SCALE_FACTOR = 4f;
    float DEFAULT_BLUR_RADIUS = 16f;

    boolean draw(Canvas canvas);

    void updateBlurViewSize();

    void destroy();
}
