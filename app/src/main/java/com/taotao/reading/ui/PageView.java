package com.taotao.reading.ui;

import android.content.Context;
import android.widget.FrameLayout;

/** 主框架四个 Tab 页的基类：统一接收窗口 insets 与显示回调。 */
public abstract class PageView extends FrameLayout {
    protected int topInset;      // 状态栏高度（px）
    protected int bottomSpace;   // 底部需避让高度（玻璃底栏 + 导航栏，px）

    protected PageView(Context context) {
        super(context);
    }

    /** 页面每次被切到前台时调用（刷新数据）。 */
    public void onShown() {}

    /** 窗口 insets 变化（状态栏/导航栏高度）时调用，页面据此调整内边距。 */
    public void onInsetsChanged(int topInsetPx, int bottomSpacePx) {
        this.topInset = topInsetPx;
        this.bottomSpace = bottomSpacePx;
    }
}
