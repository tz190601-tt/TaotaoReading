package com.taotao.reading.glass;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;

/**
 * 液态玻璃高光层（v2.2.0）：叠在 {@link LiquidGlassView} 之上、内容之下，
 * 用 Kyant DefaultHighlight 的 AGSL shader（白、45°、falloff 1、alpha 0.5，
 * 见 {@link Api33Effects#highlightShader}）沿圆角矩形边缘打一圈 rim 高光。
 * shader 本身不吃内容输入、只按 SDF 梯度分布，故单独一层绘制、不进
 * RenderEffect 链，避免高光被折射糊掉（与 GlassSpike 的分层一致）。
 *
 * <p>仅在 API 33+ 实例化；低版本回退档的高光由 GlassHelper 的
 * GlassDrawable 顶部高光 + 渐变描边承担，本类不参与。</p>
 */
public class LiquidHighlightView extends View {

    private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path roundRectPath = new Path();
    private float cornerRadiusPx;
    private Shader highlightShader;

    public LiquidHighlightView(Context context) {
        super(context);
        highlightPaint.setStyle(Paint.Style.FILL);
        highlightPaint.setAlpha(128); // Kyant Default 高光 alpha 0.5
        setClickable(false);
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
                    getWidth(), getHeight(), cornerRadiusPx);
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
