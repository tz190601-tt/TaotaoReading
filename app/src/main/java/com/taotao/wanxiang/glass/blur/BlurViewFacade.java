package com.taotao.wanxiang.glass.blur;

import android.graphics.drawable.Drawable;

public interface BlurViewFacade {

    BlurViewFacade setBlurEnabled(boolean enabled);

    BlurViewFacade setBlurAutoUpdate(boolean enabled);

    BlurViewFacade setFrameClearDrawable(Drawable frameClearDrawable);

    BlurViewFacade setBlurRadius(float radius);

    BlurViewFacade setOverlayColor(int overlayColor);
}
