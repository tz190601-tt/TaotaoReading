package com.taotao.wanxiang.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.taotao.wanxiang.util.Dimen;

public class ProgressRingView extends View {

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();
    private float ratio;
    private float strokePx;

    public ProgressRingView(Context ctx) {
        this(ctx, 3f);
    }

    public ProgressRingView(Context ctx, float strokeDp) {
        super(ctx);
        strokePx = Dimen.dp(ctx, strokeDp);
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(strokePx);
        trackPaint.setColor(android.graphics.Color.argb(Design.dark ? 0x55 : 0x40,
                android.graphics.Color.red(Design.accent),
                android.graphics.Color.green(Design.accent),
                android.graphics.Color.blue(Design.accent)));
        progressPaint.setStyle(Paint.Style.STROKE);
        progressPaint.setStrokeWidth(strokePx);
        progressPaint.setStrokeCap(Paint.Cap.ROUND);
        progressPaint.setColor(Design.accent);
    }

    public void setRatio(float value) {
        ratio = Math.max(0f, Math.min(1f, value));
        invalidate();
    }

    public float getRatio() {
        return ratio;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float inset = strokePx / 2f + 1f;
        arcRect.set(inset, inset, getWidth() - inset, getHeight() - inset);
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(android.graphics.Color.argb(Design.dark ? 0x22 : 0x18,
                android.graphics.Color.red(Design.accent),
                android.graphics.Color.green(Design.accent),
                android.graphics.Color.blue(Design.accent)));
        canvas.drawCircle(getWidth() / 2f, getHeight() / 2f,
                Math.min(getWidth(), getHeight()) / 2f - inset, fillPaint);
        canvas.drawArc(arcRect, 0f, 360f, false, trackPaint);
        if (ratio > 0f) {
            canvas.drawArc(arcRect, -90f, 360f * ratio, false, progressPaint);
        }
    }
}
