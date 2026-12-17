package com.taotao.wanxiang.glass;

import android.annotation.TargetApi;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.view.View;

@TargetApi(31)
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
