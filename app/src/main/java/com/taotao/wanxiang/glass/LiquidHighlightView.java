package com.taotao.wanxiang.glass;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;

public class LiquidHighlightView extends View {

    private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path roundRectPath = new Path();
    private float cornerRadiusPx;
    private Shader highlightShader;
    private boolean darkMode;

    public LiquidHighlightView(Context context) {
        super(context);
        highlightPaint.setStyle(Paint.Style.FILL);
        highlightPaint.setAlpha(128);
        setClickable(false);
    }

    public void setDarkMode(boolean dark) {
        if (darkMode == dark) {
            return;
        }
        darkMode = dark;
        rebuildHighlightShader();
        invalidate();
    }

    public void setCornerRadiusPx(float radiusPx) {
        if (radiusPx == cornerRadiusPx) {
            return;
        }
        this.cornerRadiusPx = radiusPx;
        rebuildPath();
        rebuildHighlightShader();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        rebuildPath();
        rebuildHighlightShader();
    }

    private void rebuildPath() {
        roundRectPath.reset();
        if (getWidth() == 0 || getHeight() == 0) {
            return;
        }
        roundRectPath.addRoundRect(0, 0, getWidth(), getHeight(),
                cornerRadiusPx, cornerRadiusPx, Path.Direction.CW);
    }

    private void rebuildHighlightShader() {
        highlightShader = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && getWidth() > 0 && getHeight() > 0) {
            highlightShader = Api33Effects.highlightShader(
                    getWidth(), getHeight(), cornerRadiusPx, darkMode);
        }
        highlightPaint.setShader(highlightShader);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (highlightShader == null || getWidth() == 0 || getHeight() == 0) {
            return;
        }
        canvas.drawPath(roundRectPath, highlightPaint);
    }
}
