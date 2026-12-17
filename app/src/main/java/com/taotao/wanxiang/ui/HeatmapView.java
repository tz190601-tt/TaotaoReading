package com.taotao.wanxiang.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.taotao.wanxiang.data.ReadingStats;
import com.taotao.wanxiang.util.Dimen;

public class HeatmapView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF cellRect = new RectF();
    private final float gapPx;
    private long[] cells = new long[ReadingStats.HEATMAP_WEEKS * 7];
    private long today;
    private long startDay;

    public HeatmapView(Context ctx) {
        super(ctx);
        gapPx = Dimen.dp(ctx, 3);
    }

    public void setData(long[] cells, long startDay, long today) {
        if (cells != null && cells.length == this.cells.length) {
            this.cells = cells;
        }
        this.startDay = startDay;
        this.today = today;
        invalidate();
    }

    private float cellSize(int width) {
        return (width - gapPx * (ReadingStats.HEATMAP_WEEKS - 1)) / ReadingStats.HEATMAP_WEEKS;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        float cell = cellSize(width);
        int height = (int) Math.ceil(cell * 7 + gapPx * 6);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cell = cellSize(getWidth());
        float radius = cell * 0.25f;
        for (int col = 0; col < ReadingStats.HEATMAP_WEEKS; col++) {
            for (int row = 0; row < 7; row++) {
                int index = col * 7 + row;
                long day = startDay + index;
                paint.setColor(colorForLevel(ReadingStats.heatLevel(cells[index]),
                        day > today));
                float left = col * (cell + gapPx);
                float top = row * (cell + gapPx);
                cellRect.set(left, top, left + cell, top + cell);
                canvas.drawRoundRect(cellRect, radius, radius, paint);
            }
        }
    }

    static int colorForLevel(int level, boolean future) {
        int base;
        switch (level) {
            case 1:
                base = withAlpha(Design.accent, 0x40);
                break;
            case 2:
                base = withAlpha(Design.accent, 0x73);
                break;
            case 3:
                base = withAlpha(Design.accent, 0xB3);
                break;
            case 4:
                base = Design.accent;
                break;
            default:
                base = Design.surfaceAlt;
                break;
        }
        if (future) {
            return withAlpha(base, Color.alpha(base) / 3);
        }
        return base;
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }
}
