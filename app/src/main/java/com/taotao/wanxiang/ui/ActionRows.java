package com.taotao.wanxiang.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

final class ActionRows extends ViewGroup {
    private final int gap;
    private final int minimum;
    private boolean splitPairs;

    ActionRows(Context context) {
        super(context);
        float density = getResources().getDisplayMetrics().density;
        gap = Math.round(8 * density);
        minimum = Math.round(48 * density);
    }

    void balancePairs() {
        splitPairs = true;
    }

    private int rowEnd(int first, int available) {
        int used = 0;
        for (int i = first; i < getChildCount(); i++) {
            used += (i == first ? 0 : gap) + getChildAt(i).getMeasuredWidth();
            if (i > first && used > available) {
                if (splitPairs && first == 0 && i == 3 && getChildCount() == 4) return 2;
                return i;
            }
        }
        return getChildCount();
    }

    private int arrange(int width, boolean place) {
        int available = Math.max(0, width - getPaddingLeft() - getPaddingRight());
        int y = getPaddingTop();
        for (int start = 0; start < getChildCount();) {
            int end = rowEnd(start, available);
            int height = 0;
            int used = (end - start - 1) * gap;
            for (int i = start; i < end; i++) {
                View child = getChildAt(i);
                used += child.getMeasuredWidth();
                height = Math.max(height, child.getMeasuredHeight());
            }
            if (start > 0) y += gap;
            if (place) {
                int x = getPaddingLeft() + (available - used) / 2;
                for (int i = start; i < end; i++) {
                    View child = getChildAt(i);
                    int w = child.getMeasuredWidth();
                    int h = child.getMeasuredHeight();
                    int left = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? width - x - w : x;
                    int top = y + (height - h) / 2;
                    child.layout(left, top, left + w, top + h);
                    x += w + gap;
                }
            }
            y += height;
            start = end;
        }
        return y + getPaddingBottom();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int available = Math.max(0, width - getPaddingLeft() - getPaddingRight());
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getMinimumHeight() < minimum) child.setMinimumHeight(minimum);
            child.measure(MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        }
        setMeasuredDimension(width, resolveSize(arrange(width, false), heightSpec));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        arrange(r - l, true);
    }
}
