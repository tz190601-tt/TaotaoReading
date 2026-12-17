package com.taotao.wanxiang.reader;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.Shader;

final class ReaderCurlRenderer {

    private final ReaderView view;

    ReaderCurlRenderer(ReaderView view) {
        this.view = view;
    }

    private void ensureCurlBitmaps(int targetIdx) {
        int w = view.getWidth(), h = view.getHeight();
        if (w <= 0 || h <= 0 || view.curlBitmapsDisabled) return;
        try {
            if (view.curPageBmp == null || view.curPageBmp.getWidth() != w || view.curPageBmp.getHeight() != h) {
                if (view.curPageBmp != null) view.curPageBmp.recycle();
                view.curPageBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                view.bmpForCurrent = -1;
            }
            if (view.targetPageBmp == null
                    || view.targetPageBmp.getWidth() != w || view.targetPageBmp.getHeight() != h) {
                if (view.targetPageBmp != null) view.targetPageBmp.recycle();
                view.targetPageBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                view.bmpForTarget = -1;
            }
            if (view.pageBitmapsDirty || view.bmpForCurrent != view.currentPage) {
                Canvas c = new Canvas(view.curPageBmp);
                view.drawPageAt(c, view.currentPage);
                view.bmpForCurrent = view.currentPage;
            }
            if (view.pageBitmapsDirty || view.bmpForTarget != targetIdx) {
                Canvas c = new Canvas(view.targetPageBmp);
                view.drawPageAt(c, targetIdx);
                view.bmpForTarget = targetIdx;
            }
            view.pageBitmapsDirty = false;
        } catch (OutOfMemoryError error) {
            view.recycleBitmaps();
            view.curlBitmapsDisabled = true;
        }
    }

    private void drawPageContent(Canvas canvas, int idx, Bitmap bmp) {
        if (bmp != null) canvas.drawBitmap(bmp, 0, 0, view.bitmapPaint);
        else view.drawPageAt(canvas, idx);
    }

    void drawCurl(Canvas canvas) {
        int target = view.currentPage - view.curlDir;
        if (target < 0 || target >= view.pages.size()) {
            view.drawPageAt(canvas, view.currentPage);
            return;
        }
        if (!view.curlBitmapsDisabled) {
            CurlMesh.compute(view.mesh, view.getWidth(), view.getHeight(), view.curlC.x, view.curlC.y, view.curlP.x, view.curlP.y);
            if (view.mesh.valid) {
                ensureCurlBitmaps(target);
                if (!view.curlBitmapsDisabled && view.curPageBmp != null) {
                    drawCurlMesh(canvas, target);
                    return;
                }

            } else {

                view.drawPageAt(canvas, view.currentPage);
                return;
            }
        }
        drawCurlFlat(canvas, target);
    }

    private void drawCurlMesh(Canvas canvas, int target) {
        drawPageContent(canvas, target, view.targetPageBmp);
        if (view.mesh.flatCount >= 3) {
            fillPath(view.regionPath, view.mesh.flatX, view.mesh.flatY, view.mesh.flatCount);
            canvas.save();
            canvas.clipPath(view.regionPath);
            drawPageContent(canvas, view.currentPage, view.curPageBmp);
            canvas.restore();
        }
        drawRollShadow(canvas, view.mesh, true);
        fillMeshColors();
        ensureSolidBmp();

        buildPassVerts(view.frontVerts, PASS_FRONT);
        view.meshPaint.setAlpha(255);
        canvas.drawBitmapMesh(view.curPageBmp, CurlMesh.COLS, CurlMesh.ROWS,
                view.frontVerts, 0, view.meshColors, 0, view.meshPaint);

        drawBackPass(canvas, PASS_BACK_ROLL);

        drawBackPass(canvas, PASS_FLAT);
        view.meshPaint.setAlpha(255);
    }

    private void drawBackPass(Canvas canvas, int pass) {
        buildPassVerts(view.backVerts, pass);
        if (view.solidBmp != null) {
            view.solidBmp.eraseColor(view.paperBackEffColor);
            view.meshPaint.setAlpha(255);
            canvas.drawBitmapMesh(view.solidBmp, CurlMesh.COLS, CurlMesh.ROWS,
                    view.backVerts, 0, null, 0, view.meshPaint);
        }
        view.meshPaint.setAlpha(pass == PASS_FLAT
                ? CurlMesh.FLAT_ALPHA : CurlMesh.BACK_ALPHA);
        canvas.drawBitmapMesh(view.curPageBmp, CurlMesh.COLS, CurlMesh.ROWS,
                view.backVerts, 0, view.meshColors, 0, view.meshPaint);
        if (view.solidBmp != null) {
            view.solidBmp.eraseColor(withAlpha(view.paperShadowTint, CurlMesh.BACK_TINT_ALPHA));
            view.meshPaint.setAlpha(255);
            canvas.drawBitmapMesh(view.solidBmp, CurlMesh.COLS, CurlMesh.ROWS,
                    view.backVerts, 0, null, 0, view.meshPaint);
        }
    }

    private static final int PASS_FRONT = 0;
    private static final int PASS_BACK_ROLL = 1;
    private static final int PASS_FLAT = 2;

    private void fillMeshColors() {
        for (int i = 0; i < CurlMesh.VERTS; i++) {
            int g = Math.round(view.mesh.shade[i] * 255f);
            if (g < 0) g = 0; else if (g > 255) g = 255;
            view.meshColors[i] = 0xFF000000 | (g << 16) | (g << 8) | g;
        }
    }

    private void buildPassVerts(float[] dst, int pass) {
        int cols = CurlMesh.COLS + 1;
        for (int j = 0; j <= CurlMesh.ROWS; j++) {
            int row = j * cols;

            int prev = -1;
            int[] near = view.passNearScratch;
            for (int i = 0; i < cols; i++) {
                if (isPassVert(row + i, pass)) prev = i;
                near[i] = prev;
            }
            int next = -1;
            for (int i = cols - 1; i >= 0; i--) {
                if (isPassVert(row + i, pass)) next = i;
                int l = near[i];
                int chosen;
                if (l < 0) chosen = next;
                else if (next < 0) chosen = l;
                else chosen = (i - l <= next - i) ? l : next;
                if (chosen < 0) chosen = 0;
                int src = (row + chosen) * 2;
                dst[(row + i) * 2] = view.mesh.verts[src];
                dst[(row + i) * 2 + 1] = view.mesh.verts[src + 1];
            }
        }
    }

    private boolean isPassVert(int idx, int pass) {
        float s = view.mesh.arcS[idx];
        switch (pass) {
            case PASS_FRONT:
                return view.mesh.facing[idx] == CurlMesh.FACE_FRONT && s > 0.001f;
            case PASS_BACK_ROLL:
                return view.mesh.facing[idx] == CurlMesh.FACE_BACK
                        && s <= view.mesh.bendS;
            case PASS_FLAT:
                return s > view.mesh.bendS;
            default:
                return false;
        }
    }

    private void ensureSolidBmp() {
        if (view.solidBmp == null) {
            try {
                view.solidBmp = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
            } catch (OutOfMemoryError error) {
                view.solidBmp = null;
            }
        }
    }

    private void drawRollShadow(Canvas canvas, CurlMesh.Result m, boolean flatContact) {
        CurlRoll.Result r = m.roll;
        float rad = r.radius;
        float silT = m.silhouetteT;
        float shadowLen = Math.max(rad * 3.2f, view.dp(12));
        float inner = silT - rad * 0.8f;
        float ax = r.mx + inner * r.nx;
        float ay = r.my + inner * r.ny;
        float bx = r.mx + (silT + shadowLen) * r.nx;
        float by = r.my + (silT + shadowLen) * r.ny;
        LinearGradient grad = new LinearGradient(ax, ay, bx, by,
                withAlpha(view.paperShadowTint, 0x59), withAlpha(view.paperShadowTint, 0),
                Shader.TileMode.CLAMP);
        view.shadowPaint.setShader(grad);
        canvas.save();

        clipHalfT(canvas, r, inner - 1f, true);
        clipHalfT(canvas, r, silT + shadowLen, false);
        canvas.drawRect(0, 0, view.getWidth(), view.getHeight(), view.shadowPaint);
        canvas.restore();
        view.shadowPaint.setShader(null);
        if (flatContact && m.flatCount >= 3) {
            float cx = r.mx + m.tangentT * r.nx;
            float cy = r.my + m.tangentT * r.ny;
            float ex = r.mx + (m.tangentT + m.bendRadius * 0.4f) * r.nx;
            float ey = r.my + (m.tangentT + m.bendRadius * 0.4f) * r.ny;
            LinearGradient cg = new LinearGradient(cx, cy, ex, ey,
                    withAlpha(view.paperShadowTint, 0x47), withAlpha(view.paperShadowTint, 0),
                    Shader.TileMode.CLAMP);
            view.shadowPaint.setShader(cg);
            fillPath(view.regionPath, m.flatX, m.flatY, m.flatCount);
            canvas.save();
            canvas.clipPath(view.regionPath);
            canvas.drawRect(0, 0, view.getWidth(), view.getHeight(), view.shadowPaint);
            canvas.restore();
            view.shadowPaint.setShader(null);
        }
    }

    private void clipHalfT(Canvas canvas, CurlRoll.Result r, float bound, boolean keepAbove) {

        float w = view.getWidth(), h = view.getHeight();
        float[] px = {0, w, w, 0};
        float[] py = {0, 0, h, h};
        view.stripPath.rewind();
        boolean started = false;
        for (int i = 0; i < 4; i++) {
            float curx = px[i], cury = py[i];
            float nxtx = px[(i + 1) % 4], nxty = py[(i + 1) % 4];
            float dc = (curx - r.mx) * r.nx + (cury - r.my) * r.ny;
            float dn = (nxtx - r.mx) * r.nx + (nxty - r.my) * r.ny;
            boolean curIn = keepAbove ? dc >= bound : dc <= bound;
            boolean nxtIn = keepAbove ? dn >= bound : dn <= bound;
            if (curIn) {
                if (!started) { view.stripPath.moveTo(curx, cury); started = true; }
                else view.stripPath.lineTo(curx, cury);
            }
            if (curIn != nxtIn) {
                float t = (bound - dc) / (dn - dc);
                float ix = curx + (nxtx - curx) * t;
                float iy = cury + (nxty - cury) * t;
                if (!started) { view.stripPath.moveTo(ix, iy); started = true; }
                else view.stripPath.lineTo(ix, iy);
            }
        }

        if (started) view.stripPath.close();
        canvas.clipPath(view.stripPath);
    }

    private static void fillPath(Path path, float[] xs, float[] ys, int n) {
        path.rewind();
        if (n <= 0) return;
        path.moveTo(xs[0], ys[0]);
        for (int i = 1; i < n; i++) path.lineTo(xs[i], ys[i]);
        path.close();
    }

    private void drawCurlFlat(Canvas canvas, int target) {
        PageCurlGeometry.Result g = PageCurlGeometry.compute(
                view.getWidth(), view.getHeight(), view.curlC.x, view.curlC.y, view.curlP.x, view.curlP.y);
        if (g == null || !g.valid) {

            view.drawPageAt(canvas, view.currentPage);
            return;
        }
        if (g.fullCover) {
            view.drawPageAt(canvas, target);
            return;
        }
        ensureCurlBitmaps(target);
        Path region = pathOf(g.regionX, g.regionY);
        Path flap = pathOf(g.flapX, g.flapY);
        Matrix reflect = new Matrix();
        reflect.setValues(new float[]{g.ra, g.rb, g.rc, g.rb, g.re, g.rf, 0, 0, 1});
        if (view.curlDir < 0) {

            drawPageContent(canvas, target, view.targetPageBmp);
            drawFlatShadow(canvas, g, region, true);
            canvas.save();
            canvas.clipOutPath(region);
            drawPageContent(canvas, view.currentPage, view.curPageBmp);
            canvas.restore();
            drawFlap(canvas, g, flap, reflect, view.currentPage, view.curPageBmp, 0x30);
        } else {

            drawPageContent(canvas, view.currentPage, view.curPageBmp);
            canvas.save();
            canvas.clipPath(region);
            drawPageContent(canvas, target, view.targetPageBmp);
            view.overlayPaint.setColor(withAlpha(view.bgColor, 0x99));
            canvas.drawPath(region, view.overlayPaint);
            canvas.restore();
            drawFlatShadow(canvas, g, region, false);
            drawFlap(canvas, g, flap, reflect, target, view.targetPageBmp, 0x1A);
        }
    }

    private void drawFlatShadow(Canvas canvas, PageCurlGeometry.Result g, Path region, boolean towardCorner) {
        float ex = towardCorner ? view.curlC.x : view.curlP.x;
        float ey = towardCorner ? view.curlC.y : view.curlP.y;
        LinearGradient grad = new LinearGradient(g.mx, g.my, ex, ey,
                0x4D000000, 0x00000000, Shader.TileMode.CLAMP);
        view.shadowPaint.setShader(grad);
        canvas.save();
        if (towardCorner) canvas.clipPath(region);
        else canvas.clipOutPath(region);
        canvas.drawRect(0, 0, view.getWidth(), view.getHeight(), view.shadowPaint);
        canvas.restore();
        view.shadowPaint.setShader(null);
    }

    private void drawFlap(Canvas canvas, PageCurlGeometry.Result g, Path flap, Matrix reflect,
                          int pageIdx, Bitmap bmp, int tintAlpha) {
        canvas.save();
        canvas.clipPath(flap);
        canvas.concat(reflect);
        drawPageContent(canvas, pageIdx, bmp);
        canvas.restore();
        canvas.save();
        canvas.clipPath(flap);
        view.overlayPaint.setColor(withAlpha(view.bgColor, tintAlpha));
        canvas.drawPath(flap, view.overlayPaint);
        LinearGradient grad = new LinearGradient(g.mx, g.my, view.curlP.x, view.curlP.y,
                new int[]{0x4A000000, 0x14FFFFFF, 0x0A000000, 0x59000000},
                new float[]{0f, 0.32f, 0.72f, 1f}, Shader.TileMode.CLAMP);
        view.shadowPaint.setShader(grad);
        canvas.drawPath(flap, view.shadowPaint);
        view.shadowPaint.setShader(null);
        canvas.restore();
        if (g.hasFoldSeg) {
            canvas.drawLine(g.segX1, g.segY1, g.segX2, g.segY2, view.foldLinePaint);
        }
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    static int mixColor(int from, int to, float ratio) {
        float f = Math.max(0f, Math.min(1f, ratio));
        int a = Math.round(Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * f);
        int r = Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * f);
        int g = Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * f);
        int b = Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * f);
        return Color.argb(a, r, g, b);
    }

    private static Path pathOf(float[] xs, float[] ys) {
        Path path = new Path();
        if (xs == null || xs.length == 0) return path;
        path.moveTo(xs[0], ys[0]);
        for (int i = 1; i < xs.length; i++) path.lineTo(xs[i], ys[i]);
        path.close();
        return path;
    }
}
