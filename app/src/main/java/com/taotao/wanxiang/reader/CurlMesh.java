package com.taotao.wanxiang.reader;

public final class CurlMesh {

    public static final int COLS = 192;

    public static final int ROWS = 224;
    public static final int VERTS = (COLS + 1) * (ROWS + 1);

    public static final int BACK_ALPHA = 185;

    public static final int FLAT_ALPHA = 165;

    public static final int BACK_TINT_ALPHA = 0x10;

    public static final float BACK_GRAY_RATIO = 0.16f;

    public static final byte FACE_FRONT = 0;
    public static final byte FACE_BACK = 1;

    public static final class Result {
        public boolean valid;

        public final CurlRoll.Result roll = new CurlRoll.Result();

        public final BendFold.Result bend = new BendFold.Result();
        public float mx, my, nx, ny, dx, dy;
        public float depth, radius, tangentT, cornerS, cornerTheta, progress;

        public float bendRadius;

        public float bendS;

        public float silhouetteT;

        public int flatCount;
        public final float[] flatX = new float[7];
        public final float[] flatY = new float[7];

        public final float[] verts = new float[VERTS * 2];

        public final float[] vertsZ = new float[VERTS];

        public final float[] arcS = new float[VERTS];

        public final byte[] facing = new byte[VERTS];

        public final float[] shade = new float[VERTS];

        private final float[] surf = new float[2];
    }

    private CurlMesh() {}

    public static void compute(Result out, float w, float h,
                               float cx, float cy, float px, float py) {
        out.valid = false;
        CurlRoll.compute(out.roll, w, h, cx, cy, px, py);
        if (!out.roll.valid) return;
        BendFold.compute(out.bend, out.roll, w, h);
        if (!out.bend.valid) return;
        CurlRoll.Result r = out.roll;
        BendFold.Result b = out.bend;
        out.mx = r.mx; out.my = r.my;
        out.nx = r.nx; out.ny = r.ny;
        out.dx = r.dx; out.dy = r.dy;
        out.depth = r.depth;
        out.radius = r.radius;
        out.tangentT = b.tangentT;
        out.cornerS = b.cornerS;
        out.cornerTheta = b.cornerTheta;
        out.progress = b.progress;
        out.bendRadius = b.radius;
        out.bendS = b.bendS;
        out.silhouetteT = b.silhouetteT;
        out.flatCount = b.flatCount;
        System.arraycopy(b.flatX, 0, out.flatX, 0, b.flatX.length);
        System.arraycopy(b.flatY, 0, out.flatY, 0, b.flatY.length);

        int idx = 0;
        for (int j = 0; j <= ROWS; j++) {
            float by = h * j / ROWS;
            for (int i = 0; i <= COLS; i++, idx++) {
                float bx = w * i / COLS;
                float relx = bx - r.mx, rely = by - r.my;
                float t = relx * r.nx + rely * r.ny;
                float beta = relx * r.dx + rely * r.dy;
                float s = b.tangentT - t;
                out.arcS[idx] = s;
                if (s <= 0f) {
                    out.verts[idx * 2] = bx;
                    out.verts[idx * 2 + 1] = by;
                    out.vertsZ[idx] = 0f;
                    out.facing[idx] = FACE_FRONT;
                    out.shade[idx] = 1f;
                    continue;
                }
                BendFold.surfacePoint(b, s, out.surf);
                float phi = out.surf[0];
                out.verts[idx * 2] = r.mx + phi * r.nx + beta * r.dx;
                out.verts[idx * 2 + 1] = r.my + phi * r.ny + beta * r.dy;
                out.vertsZ[idx] = out.surf[1];
                boolean flat = BendFold.isFlat(b, s);
                float theta = BendFold.thetaAt(b, s);
                boolean back = flat || theta >= (float) (Math.PI / 2.0);
                out.facing[idx] = back ? FACE_BACK : FACE_FRONT;
                out.shade[idx] = BendFold.brightness(theta, back, flat);
            }
        }
        out.valid = true;
    }
}
