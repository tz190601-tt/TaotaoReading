package com.taotao.wanxiang.glass;

public final class GlassRimTest {
    public static void main(String[] args) {
        String shader = GlassShaders.HIGHLIGHT_AGSL;
        if (!shader.contains("float inset = -sdRoundedRect(centeredCoord, halfSize, radius)")
                || !shader.contains("smoothstep(0.0, max(1.0, radius * 0.32), inset)")
                || !shader.contains("mix(floorLevel * 0.36, intensity * side, rim * rim)")
                || !shader.contains("radius * 0.075")
                || !shader.contains("mix(light, max(light, intensity), glint)")
                || !shader.contains("color.rgb * color.a")) {
            throw new AssertionError("高光必须沿真实圆角衰减，输出预乘颜色");
        }
        for (double radius : new double[]{24, 30, 45.5, 57.5}) {
            for (double floor : new double[]{0.06, 0.5}) {
                double previous = 1;
                for (double inset = 0; inset <= radius; inset += 0.25) {
                    double t = Math.min(1, inset / (radius * 0.32));
                    double rim = 1 - t * t * (3 - 2 * t);
                    double contrast = (1 - floor) * rim * rim;
                    if (contrast > previous || (inset >= radius / 3 && contrast != 0)
                            || (inset == 0 && contrast == 0)) {
                        throw new AssertionError("圆角内侧不能残留方向光斑");
                    }
                    previous = contrast;
                }
            }
        }
    }
}
