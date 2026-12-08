package com.taotao.reading.glass;

import android.graphics.Color;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;

/**
 * API 33+ effect plumbing: Kyant's AGSL lens refraction + edge highlight via
 * android.graphics.RuntimeShader. Only invoked after an SDK_INT >= TIRAMISU
 * check by callers, so RuntimeShader is never touched on older devices.
 *
 * Chain order mirrors Kyant's BackdropEffectScope: effects accumulate in call
 * order, i.e. blur is applied first and the lens shader samples the blurred
 * backdrop: chain = createChainEffect(lens, blur).
 */
final class Api33Effects {

    private Api33Effects() {}

    /**
     * Builds blur -> lens chain for a glass surface of the given size.
     * Uniform wiring follows Kyant's Lens.kt: refractionAmount is negated,
     * cornerRadii = [topLeft, topRight, bottomRight, bottomLeft], offset is
     * (0,0) because our backdrop is drawn in the surface's own local coords.
     */
    static RenderEffect lensChain(float blurRadiusPx, float width, float height,
                                  float cornerRadiusPx, float refractionHeightPx,
                                  float refractionAmountPx) {
        RuntimeShader shader = new RuntimeShader(GlassShaders.REFRACTION_AGSL);
        shader.setFloatUniform("size", width, height);
        shader.setFloatUniform("offset", 0f, 0f);
        shader.setFloatUniform("cornerRadii",
                cornerRadiusPx, cornerRadiusPx, cornerRadiusPx, cornerRadiusPx);
        shader.setFloatUniform("refractionHeight", refractionHeightPx);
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

    /**
     * Kyant's DefaultHighlight as a plain Paint shader (it takes no content
     * input). Defaults from HighlightStyle.kt: white, angle 45deg, falloff 1;
     * the style alpha (0.5) is applied by the caller via Paint alpha.
     */
    static Shader highlightShader(float width, float height, float cornerRadiusPx) {
        RuntimeShader shader = new RuntimeShader(GlassShaders.HIGHLIGHT_AGSL);
        shader.setFloatUniform("size", width, height);
        shader.setFloatUniform("cornerRadii",
                cornerRadiusPx, cornerRadiusPx, cornerRadiusPx, cornerRadiusPx);
        shader.setColorUniform("color", Color.valueOf(1f, 1f, 1f, 1f));
        shader.setFloatUniform("angle", (float) (45.0 * Math.PI / 180.0));
        shader.setFloatUniform("falloff", 1f);
        return shader;
    }
}
