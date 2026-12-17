package com.taotao.wanxiang.reader;

public final class BendFold {

    public static final double THETA_MAX = Math.toRadians(140.0);

    public static final float RADIUS_FACTOR = 2.5f;

    private static final int MAX_POLY = 7;

    public static final class Result {
        public boolean valid;

        public float radius;

        public float bendS;

        public float tangentT;

        public float cornerS;

        public float cornerTheta;

        public float silhouetteT;

        public float progress;

        public int regionCount;
        public final float[] regionX = new float[MAX_POLY];
        public final float[] regionY = new float[MAX_POLY];

        public int flatCount;
        public final float[] flatX = new float[MAX_POLY];
        public final float[] flatY = new float[MAX_POLY];

        private float mx, my, nx, ny;

        private final float[] clipX = new float[MAX_POLY + 1];
        private final float[] clipY = new float[MAX_POLY + 1];
        private final float[] clipX2 = new float[MAX_POLY + 1];
        private final float[] clipY2 = new float[MAX_POLY + 1];
    }

    private BendFold() {}

    public static void compute(Result out, CurlRoll.Result base, float w, float h) {
        out.valid = false;
        out.regionCount = 0;
        out.flatCount = 0;
        if (base == null || !base.valid) return;
        if (!(w > 0) || !(h > 0)) return;
        float depth = base.depth;
        float R = RADIUS_FACTOR * base.radius;
        if (!(R > 0f) || Float.isNaN(R)) return;
        out.radius = R;
        out.bendS = R * (float) THETA_MAX;
        out.mx = base.mx; out.my = base.my;
        out.nx = base.nx; out.ny = base.ny;

        float lo = -depth;
        float hi = 3f * depth + out.bendS + R;
        for (int i = 0; i < 60; i++) {
            float mid = (lo + hi) / 2f;
            if (surfacePhi(mid, R, out.bendS, mid + depth) > depth) hi = mid;
            else lo = mid;
        }
        out.tangentT = (lo + hi) / 2f;
        out.cornerS = out.tangentT + depth;
        out.cornerTheta = (float) Math.min(out.cornerS / R, THETA_MAX);
        out.silhouetteT = out.tangentT - R;

        out.regionCount = clipRectByT(out, w, h, Float.NEGATIVE_INFINITY, out.tangentT,
                out.regionX, out.regionY);
        out.flatCount = clipRectByT(out, w, h, out.tangentT, Float.POSITIVE_INFINITY,
                out.flatX, out.flatY);
        double pageArea = (double) w * h;
        out.progress = (float) Math.max(0.0, Math.min(1.0,
                Math.abs(polygonArea(out.regionX, out.regionY, out.regionCount)) / pageArea));
        out.valid = true;
    }

    private static float surfacePhi(float tangentT, float R, float bendS, float s) {
        if (s <= bendS) {
            return tangentT - R * (float) Math.sin(s / R);
        }
        float phiB = tangentT - R * (float) Math.sin(THETA_MAX);
        return phiB + (s - bendS) * (float) (-Math.cos(THETA_MAX));
    }

    public static void surfacePoint(Result r, float s, float[] out2) {
        if (s <= 0f) {

            out2[0] = r.tangentT - s;
            out2[1] = 0f;
            return;
        }
        if (s <= r.bendS) {
            double th = s / r.radius;
            out2[0] = r.tangentT - r.radius * (float) Math.sin(th);
            out2[1] = r.radius * (1f - (float) Math.cos(th));
            return;
        }
        float phiB = r.tangentT - r.radius * (float) Math.sin(THETA_MAX);
        float zB = r.radius * (1f - (float) Math.cos(THETA_MAX));
        float rest = s - r.bendS;
        out2[0] = phiB + rest * (float) (-Math.cos(THETA_MAX));
        out2[1] = zB + rest * (float) Math.sin(THETA_MAX);
    }

    public static float thetaAt(Result r, float s) {
        if (s <= 0f) return 0f;
        return (float) Math.min(s / r.radius, THETA_MAX);
    }

    public static boolean isFlat(Result r, float s) {
        return s > r.bendS;
    }

    static float brightness(float theta, boolean back, boolean flat) {
        if (flat) return 0.88f;
        if (!back) {
            return (float) (0.86 + 0.14 * Math.cos(theta));
        }
        return (float) (0.80 - 0.10 * Math.cos(theta));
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
}
