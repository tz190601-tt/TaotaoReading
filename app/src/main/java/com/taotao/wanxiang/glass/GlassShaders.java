/*
 * Copyright 2025 Kyant
 * Modified by TaotaoReading contributors: Java integration, directional rim lighting and edge falloff.
 * Licensed under the Apache License, Version 2.0. See
 * docs/third-party/android-liquid-glass/NOTICES.md in this project.
 */
package com.taotao.wanxiang.glass;

public final class GlassShaders {

    private GlassShaders() {}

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
            "        float2 m = max(cornerCoord, 0.0);\n" +
            "        float mLen = length(m);\n" +
            "        if (mLen > 0.0) return sign(coord) * (m / mLen);\n" +
            "        return float2(0.0, 1.0);\n" +
            "    } else {\n" +
            "        float gradX = step(cornerCoord.y, cornerCoord.x);\n" +
            "        return sign(coord) * float2(gradX, 1.0 - gradX);\n" +
            "    }\n" +
            "}";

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
            "    float2 radial = centeredCoord / max(length(centeredCoord), 0.001);\n" +
            "    float2 grad = normalize(gradSdRoundedRect(centeredCoord, halfSize, radius) + depthEffect * radial);\n" +
            "    \n" +
            "    float2 refractedCoord = coord + d * grad;\n" +
            "    return content.eval(refractedCoord);\n" +
            "}";

    public static final String HIGHLIGHT_AGSL =
            "uniform float2 size;\n" +
            "uniform float4 cornerRadii;\n" +
            "layout(color) uniform half4 color;\n" +
            "uniform float angle;\n" +
            "uniform float falloff;\n" +
            "uniform float floorLevel;\n" +
            "\n" +
            ROUNDED_RECT_SDF + "\n" +
            "\n" +
            "half4 main(float2 coord) {\n" +
            "    float2 halfSize = size * 0.5;\n" +
            "    float2 centeredCoord = coord - halfSize;\n" +
            "    float radius = radiusAt(centeredCoord, cornerRadii);\n" +
            "    \n" +
            "    float inset = -sdRoundedRect(centeredCoord, halfSize, radius);\n" +
            "    float rim = 1.0 - smoothstep(0.0, max(1.0, radius * 0.32), inset);\n" +
            "    float2 grad = gradSdRoundedRect(centeredCoord, halfSize, radius);\n" +
            "    float2 normal = float2(cos(angle), sin(angle));\n" +
            "    float d = dot(grad, normal);\n" +
            "    float intensity = floorLevel + (1.0 - floorLevel) * pow(abs(d), falloff);\n" +
            "    float side = 0.74 + 0.26 * smoothstep(-0.7, 0.7, d);\n" +
            "    float glint = 1.0 - smoothstep(0.0, max(1.0, radius * 0.075), inset);\n" +
            "    float light = mix(floorLevel * 0.36, intensity * side, rim * rim);\n" +
            "    light = mix(light, max(light, intensity), glint);\n" +
            "    return half4(color.rgb * color.a, color.a) * light;\n" +
            "}";
}
