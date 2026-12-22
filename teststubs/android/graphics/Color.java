package android.graphics;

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

    public static void RGBToHSV(int red, int green, int blue, float[] hsv) {
        float r = red / 255f;
        float g = green / 255f;
        float b = blue / 255f;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float delta = max - min;
        float hue = 0f;
        if (delta > 0f) {
            if (max == r) hue = 60f * (((g - b) / delta) % 6f);
            else if (max == g) hue = 60f * ((b - r) / delta + 2f);
            else hue = 60f * ((r - g) / delta + 4f);
        }
        if (hue < 0f) hue += 360f;
        hsv[0] = hue;
        hsv[1] = max == 0f ? 0f : delta / max;
        hsv[2] = max;
    }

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
