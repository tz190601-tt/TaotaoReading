package com.taotao.wanxiang.reader;

public final class CurlRoll {

    public static final int MAX_STRIPS = 256;

    public static final float STRIP_STEP_RAD = 0.09f;

    private static final float STRIP_MIN_STEP_PX = 3.0f;

    private static final int MAX_POLY = 7;

    public static final class Result {
        public boolean valid;

        public float mx, my, nx, ny, dx, dy;

        public float depth;

        public float radius;

        public float tangentT;

        public float cornerS;

        public float cornerTheta;

        public float progress;

        public int regionCount;
        public final float[] regionX = new float[MAX_POLY];
        public final float[] regionY = new float[MAX_POLY];

        public int flatCount;
        public final float[] flatX = new float[MAX_POLY];
        public final float[] flatY = new float[MAX_POLY];

        public int stripCount;

        public final float[] stripBounds = new float[MAX_STRIPS + 1];

        public final float[] s0 = new float[MAX_STRIPS];
        public final float[] s1 = new float[MAX_STRIPS];
        public final float[] t0 = new float[MAX_STRIPS];
        public final float[] t1 = new float[MAX_STRIPS];

        public final boolean[] back = new boolean[MAX_STRIPS];

        public final int[] contentA = new int[MAX_STRIPS];

        public final int[] stripPolyCount = new int[MAX_STRIPS];
        public final float[][] stripPolyX = new float[MAX_STRIPS][MAX_POLY];
        public final float[][] stripPolyY = new float[MAX_STRIPS][MAX_POLY];

        private final float[] clipX = new float[MAX_POLY + 1];
        private final float[] clipY = new float[MAX_POLY + 1];
        private final float[] clipX2 = new float[MAX_POLY + 1];
        private final float[] clipY2 = new float[MAX_POLY + 1];
    }

    private CurlRoll() {}

    public static void compute(Result out, float w, float h,
                               float cx, float cy, float px, float py) {
        out.valid = false;
        out.stripCount = 0;
        out.regionCount = 0;
        out.flatCount = 0;
        if (!(w > 0) || !(h > 0)) return;
        if (!isFinite(cx) || !isFinite(cy) || !isFinite(px) || !isFinite(py)) return;
        float vx = px - cx, vy = py - cy;
        float len2 = vx * vx + vy * vy;
        if (!isFinite(len2) || len2 < 4f) return;
        float len = (float) Math.sqrt(len2);
        float depth = len / 2f;
        float mx = (cx + px) / 2f, my = (cy + py) / 2f;
        float nx = vx / len, ny = vy / len;
        float dx = -ny, dy = nx;

        float radius = Math.min(depth * 0.42f, w * 0.055f);

        float radiusFloor = Math.min(w * 0.02f, depth * 0.85f);
        if (radius < radiusFloor) radius = radiusFloor;
        if (!(radius > 0.25f)) radius = 0.25f;

        float tangentT;
        double piR = Math.PI * radius;
        if (depth >= piR) {

            tangentT = (float) piR;
        } else {

            float lo = -depth, hi = (float) (2.0 * piR) - depth;
            for (int i = 0; i < 28; i++) {
                float mid = (lo + hi) / 2f;
                float f = mid - radius * (float) Math.sin((mid + depth) / radius) - depth;
                if (f > 0) hi = mid; else lo = mid;
            }
            tangentT = (lo + hi) / 2f;
        }
        float cornerS = tangentT + depth;
        float cornerTheta = cornerS / radius;

        out.mx = mx; out.my = my;
        out.nx = nx; out.ny = ny;
        out.dx = dx; out.dy = dy;
        out.depth = depth;
        out.radius = radius;
        out.tangentT = tangentT;
        out.cornerS = cornerS;
        out.cornerTheta = cornerTheta;

        out.regionCount = clipRectByT(out, w, h, Float.NEGATIVE_INFINITY, tangentT,
                out.regionX, out.regionY);
        out.flatCount = clipRectByT(out, w, h, tangentT, Float.POSITIVE_INFINITY,
                out.flatX, out.flatY);
        double pageArea = (double) w * h;
        out.progress = (float) Math.max(0.0, Math.min(1.0,
                Math.abs(polygonArea(out.regionX, out.regionY, out.regionCount)) / pageArea));

        int count = buildStripBounds(out, cornerS, radius);
        out.stripCount = count;
        float full = (float) (2.0 * Math.PI * radius);
        for (int i = 0; i < count; i++) {
            float a = out.stripBounds[i];
            float b = out.stripBounds[i + 1];
            out.s0[i] = a;
            out.s1[i] = b;
            out.t0[i] = screenT(out, a);
            out.t1[i] = screenT(out, b);
            float mid = (a + b) / 2f;
            float thetaMid = mid / radius;

            boolean isBack = mid >= full || thetaMid >= Math.PI / 2.0;
            out.back[i] = isBack;
            out.contentA[i] = contentAlpha(mid, isBack, full);

            out.stripPolyCount[i] = clipRectByT(out, w, h, tangentT - b, tangentT - a,
                    out.stripPolyX[i], out.stripPolyY[i]);
        }
        out.valid = true;
    }

    private static int buildStripBounds(Result out, float cornerS, float radius) {
        float step = Math.max(radius * STRIP_STEP_RAD, STRIP_MIN_STEP_PX);
        for (int attempt = 0; attempt < 24; attempt++) {
            int n = fillStripBounds(out.stripBounds, cornerS, radius, step);
            if (n >= 1) return n;
            step *= 1.3f;
        }
        out.stripBounds[0] = 0f;
        out.stripBounds[1] = cornerS;
        return 1;
    }

    private static int fillStripBounds(float[] bounds, float cornerS, float radius, float step) {
        float[] crit = new float[6];
        int cn = 0;
        crit[cn++] = 0f;
        for (int k = 1; k <= 4; k++) {
            float cs = (float) (k * Math.PI / 2.0 * radius);
            if (cs > 0.001f && cs < cornerS - 0.001f) crit[cn++] = cs;
        }
        crit[cn++] = cornerS;
        int n = 0;
        bounds[0] = 0f;
        for (int j = 0; j + 1 < cn; j++) {
            float a = crit[j], b = crit[j + 1];
            int sub = Math.max(1, (int) Math.ceil((b - a) / step));
            for (int i = 1; i <= sub; i++) {
                if (n + 1 > MAX_STRIPS) return -1;
                n++;
                bounds[n] = (i == sub) ? b : a + (b - a) * i / sub;
            }
        }
        return n;
    }

    public static float screenT(Result r, float s) {
        float full = (float) (2.0 * Math.PI * r.radius);
        if (s <= full) {
            return r.tangentT - r.radius * (float) Math.sin(s / r.radius);
        }
        return r.tangentT + (s - full);
    }

    public static void surfacePoint(Result r, float s, float[] out2) {
        float full = (float) (2.0 * Math.PI * r.radius);
        if (s <= full) {
            double theta = s / r.radius;
            out2[0] = r.tangentT - r.radius * (float) Math.sin(theta);
            out2[1] = r.radius * (1f - (float) Math.cos(theta));
        } else {
            out2[0] = r.tangentT + (s - full);
            out2[1] = 0f;
        }
    }

    public static final int BACK_ALPHA = 128;

    public static final int HANGING_ALPHA = 110;

    static int contentAlpha(float mid, boolean isBack, float full) {
        if (!isBack) {
            return 255;
        }
        return mid < full ? BACK_ALPHA : HANGING_ALPHA;
    }

    private static int clipRectByT(Result r, float w, float h, float tMin, float tMax,
                                   float[] outX, float[] outY) {
        float[] cx = r.clipX, cy = r.clipY;
        cx[0] = 0; cy[0] = 0;
        cx[1] = w; cy[1] = 0;
        cx[2] = w; cy[2] = h;
        cx[3] = 0; cy[3] = h;
        int n = clipSide(r, cx, cy, 4, tMin, true);
        if (n < 3) return 0;

        System.arraycopy(r.clipX2, 0, cx, 0, n);
        System.arraycopy(r.clipY2, 0, cy, 0, n);
        n = clipSide(r, cx, cy, n, tMax, false);
        if (n < 3) return 0;
        System.arraycopy(r.clipX2, 0, outX, 0, n);
        System.arraycopy(r.clipY2, 0, outY, 0, n);
        return n;
    }

    private static int clipSide(Result r, float[] xs, float[] ys, int n,
                                float bound, boolean keepAbove) {
        if (Float.isInfinite(bound)) {
            System.arraycopy(xs, 0, r.clipX2, 0, n);
            System.arraycopy(ys, 0, r.clipY2, 0, n);
            return n;
        }
        float[] ox = r.clipX2, oy = r.clipY2;
        int m = 0;
        for (int i = 0; i < n; i++) {
            float curx = xs[i], cury = ys[i];
            float nxtx = xs[(i + 1) % n], nxty = ys[(i + 1) % n];
            float dc = (curx - r.mx) * r.nx + (cury - r.my) * r.ny;
            float dn = (nxtx - r.mx) * r.nx + (nxty - r.my) * r.ny;
            boolean curIn = keepAbove ? dc >= bound - 0.01f : dc <= bound + 0.01f;
            boolean nxtIn = keepAbove ? dn >= bound - 0.01f : dn <= bound + 0.01f;
            if (curIn) { ox[m] = curx; oy[m] = cury; m++; }
            if (curIn != nxtIn) {
                float t = (bound - dc) / (dn - dc);
                ox[m] = curx + (nxtx - curx) * t;
                oy[m] = cury + (nxty - cury) * t;
                m++;
            }
        }
        return m;
    }

    private static double polygonArea(float[] xs, float[] ys, int n) {
        double s = 0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            s += (double) xs[i] * ys[j] - (double) xs[j] * ys[i];
        }
        return s / 2.0;
    }

    private static boolean isFinite(float v) {
        return !Float.isNaN(v) && !Float.isInfinite(v);
    }
}
