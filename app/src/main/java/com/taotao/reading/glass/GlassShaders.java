/*
 * AGSL shader strings ported from Kyant0/AndroidLiquidGlass (the "Backdrop" library),
 * file: backdrop/src/commonMain/kotlin/com/kyant/backdrop/internal/Shaders.kt
 * (default branch "kmp", fetched 2026-12-08).
 *
 * Copyright 2025 Kyant
 * Licensed under the Apache License, Version 2.0. See
 * docs/third-party/android-liquid-glass/NOTICES.md in this project.
 * Ported into TaotaoReading v2.2.0 from the verified GlassSpike prototype.
 *
 * Porting notes (Java / native View adaptation):
 *  - The AGSL sources below (RoundedRectSDF, RoundedRectRefractionShaderString,
 *    DefaultHighlightShaderString) are reproduced verbatim; AGSL is
 *    platform-neutral shader code and needs no Kotlin/Compose runtime.
 *  - Uniform wiring follows backdrop/src/commonMain/kotlin/com/kyant/backdrop/
 *    effects/Lens.kt: refractionAmount is negated, cornerRadii order is
 *    [topLeft, topRight, bottomRight, bottomLeft], highlight defaults follow
 *    highlight/HighlightStyle.kt (white, angle 45 degrees, falloff 1).
 *  - In Compose the backdrop is captured into a graphics layer; here the
 *    backdrop is drawn by a plain View (see LiquidGlassView), so the
 *    "offset" uniform is (0, 0) and "size" is the glass view's own size.
 */
package com.taotao.reading.glass;

public final class GlassShaders {

    private GlassShaders() {}

    // ---- Verbatim from Kyant Shaders.kt: RoundedRectSDF ----
    private static final String ROUNDED_RECT_SDF =
            "float radiusAt(float2 centeredCoord, float4 radii) {\n" +
            "    if (centeredCoord.x >= 0.0) {\n" +
            "        if (centeredCoord.y <= 0.0) return radii.y;\n" +
            "        else return radii.z;\n" +
            "    } else {\n" +
            "        if (centeredCoord.y <= 0.0) return radii.x;\n" +
            "        else return radii.w;\n" +
            "    }\n" +
            "}\n" +
            "\n" +
            "float sdRoundedRect(float2 coord, float2 halfSize, float radius) {\n" +
            "    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));\n" +
            "    float outside = length(max(cornerCoord, 0.0)) - radius;\n" +
            "    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);\n" +
            "    return outside + inside;\n" +
            "}\n" +
            "\n" +
            "float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {\n" +
            "    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));\n" +
            "    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {\n" +
            "        return sign(coord) * normalize(max(cornerCoord, 0.0));\n" +
            "    } else {\n" +
            "        float gradX = step(cornerCoord.y, cornerCoord.x);\n" +
            "        return sign(coord) * float2(gradX, 1.0 - gradX);\n" +
            "    }\n" +
            "}";

    // ---- Verbatim from Kyant Shaders.kt: RoundedRectRefractionShaderString ----
    public static final String REFRACTION_AGSL =
            "uniform shader content;\n" +
            "\n" +
            "uniform float2 size;\n" +
            "uniform float2 offset;\n" +
            "uniform float4 cornerRadii;\n" +
            "uniform float refractionHeight;\n" +
            "uniform float refractionAmount;\n" +
            "uniform float depthEffect;\n" +
            "\n" +
            ROUNDED_RECT_SDF + "\n" +
            "\n" +
            "float circleMap(float x) {\n" +
            "    return 1.0 - sqrt(1.0 - x * x);\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 coord) {\n" +
            "    float2 halfSize = size * 0.5;\n" +
            "    float2 centeredCoord = (coord + offset) - halfSize;\n" +
            "    float radius = radiusAt(centeredCoord, cornerRadii);\n" +
            "    \n" +
            "    float sd = sdRoundedRect(centeredCoord, halfSize, radius);\n" +
            "    if (-sd >= refractionHeight) {\n" +
            "        return content.eval(coord);\n" +
            "    }\n" +
            "    sd = min(sd, 0.0);\n" +
            "    \n" +
            "    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;\n" +
            "    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));\n" +
            "    float2 grad = normalize(gradSdRoundedRect(centeredCoord, halfSize, gradRadius) + depthEffect * normalize(centeredCoord));\n" +
            "    \n" +
            "    float2 refractedCoord = coord + d * grad;\n" +
            "    return content.eval(refractedCoord);\n" +
            "}";

    // ---- Verbatim from Kyant Shaders.kt: DefaultHighlightShaderString ----
    public static final String HIGHLIGHT_AGSL =
            "uniform float2 size;\n" +
            "uniform float4 cornerRadii;\n" +
            "layout(color) uniform half4 color;\n" +
            "uniform float angle;\n" +
            "uniform float falloff;\n" +
            "\n" +
            ROUNDED_RECT_SDF + "\n" +
            "\n" +
            "half4 main(float2 coord) {\n" +
            "    float2 halfSize = size * 0.5;\n" +
            "    float2 centeredCoord = coord - halfSize;\n" +
            "    float radius = radiusAt(centeredCoord, cornerRadii);\n" +
            "    \n" +
            "    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));\n" +
            "    float2 grad = gradSdRoundedRect(centeredCoord, halfSize, gradRadius);\n" +
            "    float2 normal = float2(cos(angle), sin(angle));\n" +
            "    float d = dot(grad, normal);\n" +
            "    float intensity = pow(abs(d), falloff);\n" +
            "    return color * intensity;\n" +
            "}";
}
