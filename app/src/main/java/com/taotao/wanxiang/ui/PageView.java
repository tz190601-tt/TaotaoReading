package com.taotao.wanxiang.ui;

import android.content.Context;
import android.widget.FrameLayout;

public abstract class PageView extends FrameLayout {
    protected int topInset;
    protected int bottomSpace;

    protected PageView(Context context) {
        super(context);
    }

    public void onShown() {}

    public boolean handleBack() {
        return false;
    }

    public void onInsetsChanged(int topInsetPx, int bottomSpacePx) {
        this.topInset = topInsetPx;
        this.bottomSpace = bottomSpacePx;
    }
}
