package com.taotao.wanxiang.ui;

import android.app.Activity;
import android.view.View;
import android.widget.FrameLayout;

import com.taotao.wanxiang.util.AdaptiveLayout;
import com.taotao.wanxiang.util.Dimen;

public final class WideContent {

    private WideContent() {
    }

    public static void setContentView(Activity activity, View root,
                                      int maxWidthDp) {
        FrameLayout host = new FrameLayout(activity);
        host.setBackground(root.getBackground());
        root.setBackground(null);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT);
        host.addView(root, lp);
        host.addOnLayoutChangeListener((v, left, top, right, bottom,
                                        oldLeft, oldTop, oldRight,
                                        oldBottom) -> {
            int widthPx = right - left;
            if (widthPx <= 0) return;
            int side = AdaptiveLayout.chromeSideMarginPx(widthPx,
                    Dimen.dp(activity, maxWidthDp), 0);
            FrameLayout.LayoutParams rootLp =
                    (FrameLayout.LayoutParams) root.getLayoutParams();
            if (rootLp.leftMargin != side || rootLp.rightMargin != side) {
                rootLp.leftMargin = side;
                rootLp.rightMargin = side;
                root.setLayoutParams(rootLp);
            }
        });
        activity.setContentView(host);
    }
}
