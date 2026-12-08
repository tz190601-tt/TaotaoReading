package android.graphics;

/**
 * JVM 自测专用桩：android.jar 里的 Color 方法全是抛 "Stub!" 的占位实现，
 * 凡静态初始化调用了 Color.rgb/argb 的类（如 AppThemes 的色板）在 JVM 上
 * 连类初始化都过不了。本桩按 Android 官方语义实现位运算版本，仅供自测
 * 编译时放在 android.jar 之前遮蔽原类——绝不进 app/src、绝不打进 APK。
 */
public final class Color {
    public static final int WHITE = 0xFFFFFFFF;
    public static final int BLACK = 0xFF000000;
    public static final int TRANSPARENT = 0;
    public static final int RED = 0xFFFF0000;
    public static final int GREEN = 0xFF00FF00;
    public static final int BLUE = 0xFF0000FF;
    public static final int GRAY = 0xFF888888;
    public static final int LTGRAY = 0xFFCCCCCC;
    public static final int DKGRAY = 0xFF444444;
    public static final int YELLOW = 0xFFFFFF00;
    public static final int CYAN = 0xFF00FFFF;
    public static final int MAGENTA = 0xFFFF00FF;

    private Color() {}

    public static int rgb(int red, int green, int blue) {
        return (0xFF << 24) | (red << 16) | (green << 8) | blue;
    }

    // v2.2.0：Api33Effects 的高光 shader 接线用到 Color.valueOf——本桩
    // 不保存浮点分量（自测从不执行该路径），仅为编译期签名存在而补，
    // 返回的实例不得用于任何数值断言
    public static Color valueOf(float red, float green, float blue, float alpha) {
        return new Color();
    }

    public static Color valueOf(int color) {
        return new Color();
    }

    public static int argb(int alpha, int red, int green, int blue) {
        return (alpha << 24) | (red << 16) | (green << 8) | blue;
    }

    public static int alpha(int color) { return color >>> 24; }
    public static int red(int color) { return (color >> 16) & 0xFF; }
    public static int green(int color) { return (color >> 8) & 0xFF; }
    public static int blue(int color) { return color & 0xFF; }

    public static int HSVToColor(float[] hsv) {
        return HSVToColor(0xFF, hsv);
    }

    public static int HSVToColor(int alpha, float[] hsv) {
        if (hsv == null || hsv.length < 3) {
            throw new IllegalArgumentException("hsv");
        }
        float hue = ((hsv[0] % 360f) + 360f) % 360f;
        float saturation = Math.max(0f, Math.min(1f, hsv[1]));
        float value = Math.max(0f, Math.min(1f, hsv[2]));
        int sector = (int) (hue / 60f) % 6;
        float fraction = hue / 60f - (float) Math.floor(hue / 60f);
        float p = value * (1f - saturation);
        float q = value * (1f - saturation * fraction);
        float t = value * (1f - saturation * (1f - fraction));
        float r;
        float g;
        float b;
        switch (sector) {
            case 0: r = value; g = t; b = p; break;
            case 1: r = q; g = value; b = p; break;
            case 2: r = p; g = value; b = t; break;
            case 3: r = p; g = q; b = value; break;
            case 4: r = t; g = p; b = value; break;
            default: r = value; g = p; b = q; break;
        }
        return argb(alpha, Math.round(r * 255f), Math.round(g * 255f), Math.round(b * 255f));
    }
}
