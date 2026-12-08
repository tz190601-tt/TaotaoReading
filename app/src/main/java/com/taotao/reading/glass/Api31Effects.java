package com.taotao.reading.glass;

import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.view.View;

/**
 * API 31+ effect plumbing (RenderEffect blur). Kept in its own class so that
 * no class loaded on older devices references RenderEffect in its own code.
 * All entry points are only invoked after an SDK_INT >= S check by callers.
 */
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
