package com.taotao.reading.reader;

import android.content.Context;
import android.view.View;
import android.widget.ScrollView;

/**
 * 高度封顶的 ScrollView（v1.3.0 审查时从 ReaderActivity 内部类抽出）：
 * 测量高度取内容高度与 maxHeightPx 的较小值，供阅读设置面板等
 * 「内容可滚但不许撑满屏」的弹窗场景使用。行为与原内部类逐字一致。
 */
final class BoundedScrollView extends ScrollView {
    private final int maxHeightPx;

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
