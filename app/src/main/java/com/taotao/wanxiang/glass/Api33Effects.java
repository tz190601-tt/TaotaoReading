package com.taotao.wanxiang.glass;

import androidx.annotation.RequiresApi;
import android.graphics.Color;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;

@RequiresApi(33)
final class Api33Effects {

    private Api33Effects() {}

    static RenderEffect lensChain(float blurRadiusPx, float width, float height,
                                  float cornerRadiusPx, float refractionHeightPx,
                                  float refractionAmountPx) {
        RuntimeShader shader = new RuntimeShader(GlassShaders.REFRACTION_AGSL);
        shader.setFloatUniform("size", width, height);
        shader.setFloatUniform("offset", 0f, 0f);
        shader.setFloatUniform("cornerRadii",
                cornerRadiusPx, cornerRadiusPx, cornerRadiusPx, cornerRadiusPx);
        shader.setFloatUniform("refractionHeight", Math.min(refractionHeightPx,
                Math.min(cornerRadiusPx, Math.min(width, height) * 0.5f) * 0.75f));
        shader.setFloatUniform("refractionAmount", -refractionAmountPx);
        shader.setFloatUniform("depthEffect", 0f);
        RenderEffect lens = RenderEffect.createRuntimeShaderEffect(shader, "content");
        if (blurRadiusPx > 0f) {
            RenderEffect blur = RenderEffect.createBlurEffect(
                    blurRadiusPx, blurRadiusPx, Shader.TileMode.CLAMP);
            return RenderEffect.createChainEffect(lens, blur);
        }
        return lens;
    }

    static Shader highlightShader(float width, float height, float cornerRadiusPx, boolean dark) {
        RuntimeShader shader = new RuntimeShader(GlassShaders.HIGHLIGHT_AGSL);
        shader.setFloatUniform("size", width, height);
        shader.setFloatUniform("cornerRadii",
                cornerRadiusPx, cornerRadiusPx, cornerRadiusPx, cornerRadiusPx);
        shader.setColorUniform("color", dark
                ? Color.valueOf(1f, 1f, 1f, 0.45f)
                : Color.valueOf(1f, 1f, 1f, 1f));
        shader.setFloatUniform("angle", (float) (45.0 * Math.PI / 180.0));
        shader.setFloatUniform("falloff", dark ? 2.2f : 1f);
        shader.setFloatUniform("floorLevel", dark ? 0.06f : 0.5f);
        return shader;
    }
}
