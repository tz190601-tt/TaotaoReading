package com.taotao.wanxiang.reader;

public final class PageCurlGeometry {

    public static final class Result {
        public boolean valid;

        public boolean fullCover;

        public float mx, my;

        public float nx, ny;

        public float dx, dy;

        public float depth;

        public float progress;

        public float[] regionX, regionY;

        public float[] flapX, flapY;

        public float ra, rb, rc, re, rf;

        public boolean hasFoldSeg;
        public float segX1, segY1, segX2, segY2;
    }

    private PageCurlGeometry() {}

    public static Result compute(float w, float h, float cx, float cy, float px, float py) {
        Result r = new Result();
        if (!(w > 0) || !(h > 0)) return r;
        if (!isFinite(cx) || !isFinite(cy) || !isFinite(px) || !isFinite(py)) return r;
        float vx = px - cx, vy = py - cy;
        float len2 = vx * vx + vy * vy;
        if (!isFinite(len2) || len2 < 4f) return r;
        float mx = (cx + px) / 2f, my = (cy + py) / 2f;
        float len = (float) Math.sqrt(len2);
        float nx = vx / len, ny = vy / len;
        float dx = -ny, dy = nx;

        float[] rx = {0, w, w, 0};
        float[] ry = {0, 0, h, h};
        float[][] clipped = clipHalfPlane(rx, ry, mx, my, nx, ny);
        if (clipped == null || clipped[0].length < 3) return r;
        float[] regionX = clipped[0], regionY = clipped[1];

        double area = Math.abs(polygonArea(regionX, regionY));
        double pageArea = (double) w * h;

        r.mx = mx; r.my = my;
        r.nx = nx; r.ny = ny;
        r.dx = dx; r.dy = dy;
        r.depth = len / 2f;
        r.regionX = regionX; r.regionY = regionY;
        r.progress = (float) Math.max(0.0, Math.min(1.0, area / pageArea));
        r.fullCover = area >= pageArea * 0.999;

        float a = dx * dx - nx * nx;
        float b = dx * dy - nx * ny;
        float e = dy * dy - ny * ny;
        r.ra = a; r.rb = b; r.re = e;
        r.rc = mx - (a * mx + b * my);
        r.rf = my - (b * mx + e * my);

        int n = regionX.length;
        r.flapX = new float[n];
        r.flapY = new float[n];
        for (int i = 0; i < n; i++) {
            float d = (regionX[i] - mx) * nx + (regionY[i] - my) * ny;
            r.flapX[i] = regionX[i] - 2f * d * nx;
            r.flapY[i] = regionY[i] - 2f * d * ny;
        }

        int found = 0;
        for (int i = 0; i < n; i++) {
            float d = (regionX[i] - mx) * nx + (regionY[i] - my) * ny;
            if (Math.abs(d) <= 1.5f) {
                if (found == 0) {
                    r.segX1 = regionX[i]; r.segY1 = regionY[i]; found = 1;
                } else if (Math.abs(regionX[i] - r.segX1) > 1f || Math.abs(regionY[i] - r.segY1) > 1f) {
                    r.segX2 = regionX[i]; r.segY2 = regionY[i]; found = 2; break;
                }
            }
        }
        r.hasFoldSeg = found == 2;
        r.valid = true;
        return r;
    }

    public static float[] reflectPoint(Result r, float x, float y) {
        return new float[]{r.ra * x + r.rb * y + r.rc, r.rb * x + r.re * y + r.rf};
    }

    private static boolean isFinite(float v) {
        return !Float.isNaN(v) && !Float.isInfinite(v);
    }

    private static float[][] clipHalfPlane(float[] xs, float[] ys, float mx, float my, float nx, float ny) {
        int n = xs.length;
        float[] ox = new float[n + 1];
        float[] oy = new float[n + 1];
        int m = 0;
        for (int i = 0; i < n; i++) {
            float curx = xs[i], cury = ys[i];
            float nxtx = xs[(i + 1) % n], nxty = ys[(i + 1) % n];
            float dc = (curx - mx) * nx + (cury - my) * ny;
            float dn = (nxtx - mx) * nx + (nxty - my) * ny;
            boolean curIn = dc <= 0.01f, nxtIn = dn <= 0.01f;
            if (curIn) { ox[m] = curx; oy[m] = cury; m++; }
            if (curIn != nxtIn) {
                float t = dc / (dc - dn);
                ox[m] = curx + (nxtx - curx) * t;
                oy[m] = cury + (nxty - cury) * t;
                m++;
            }
        }
        if (m < 3) return null;
        float[] fx = new float[m], fy = new float[m];
        System.arraycopy(ox, 0, fx, 0, m);
        System.arraycopy(oy, 0, fy, 0, m);
        return new float[][]{fx, fy};
    }

    private static double polygonArea(float[] xs, float[] ys) {
        double s = 0;
        for (int i = 0; i < xs.length; i++) {
            int j = (i + 1) % xs.length;
            s += (double) xs[i] * ys[j] - (double) xs[j] * ys[i];
        }
        return s / 2.0;
    }
}
