package com.taotao.wanxiang.reader;

import android.content.Context;
import android.view.View;
import android.widget.ScrollView;

final class BoundedScrollView extends ScrollView {
    private final int maxHeightPx;

    public BoundedScrollView(Context ctx) {
        this(ctx, Integer.MAX_VALUE);
    }

    BoundedScrollView(Context context, int maxHeightPx) {
        super(context);
        this.maxHeightPx = maxHeightPx;
        setFillViewport(false);
        setVerticalScrollBarEnabled(true);
        setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        int bounded = Math.min(getMeasuredHeight(), maxHeightPx);
        setMeasuredDimension(getMeasuredWidth(), bounded);
    }
}
