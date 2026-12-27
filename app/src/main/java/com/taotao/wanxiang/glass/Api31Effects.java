package com.taotao.wanxiang.glass;

import androidx.annotation.RequiresApi;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.view.View;

@RequiresApi(31)
final class Api31Effects {

    private Api31Effects() {}

    static RenderEffect blurChain(float radiusPx) {
        return RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP);
    }

    static void apply(View view, RenderEffect effect) {
        view.setRenderEffect(effect);
    }

    static void clear(View view) {
        view.setRenderEffect(null);
    }
}
