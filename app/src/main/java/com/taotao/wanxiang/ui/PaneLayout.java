package com.taotao.wanxiang.ui;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import com.taotao.wanxiang.util.AdaptiveLayout;
import com.taotao.wanxiang.util.Dimen;

public class PaneLayout extends LinearLayout {

    private final View divider;
    private final View pane;
    private boolean twoPane;
    private int appliedPaneWidthPx = -1;
    private Runnable twoPaneListener;

    public PaneLayout(Context ctx) {
        this(ctx, new View(ctx), new View(ctx));
    }

    public PaneLayout(Context ctx, View master, View paneContent) {
        super(ctx);
        setOrientation(HORIZONTAL);
        addView(master, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
        divider = new View(ctx);
        divider.setBackgroundColor(Design.divider);
        divider.setVisibility(GONE);
        addView(divider, new LayoutParams(Math.max(1, Dimen.dp(ctx, 1)),
                LayoutParams.MATCH_PARENT));
        pane = paneContent;
        pane.setVisibility(GONE);
        addView(pane, new LayoutParams(0, LayoutParams.MATCH_PARENT));
        addOnLayoutChangeListener((v, left, top, right, bottom,
                                   oldLeft, oldTop, oldRight, oldBottom) ->
                applyWindowWidthPx(right - left));
    }

    public boolean isTwoPane() {
        return twoPane;
    }

    public void setOnTwoPaneChanged(Runnable listener) {
        twoPaneListener = listener;
    }

    public void applyWindowWidthPx(int widthPx) {
        if (widthPx <= 0) return;
        float density = getResources().getDisplayMetrics().density;
        int widthDp = AdaptiveLayout.widthDpFromPx(widthPx, density);
        boolean want = AdaptiveLayout.isTwoPane(widthDp);
        int paneWidthPx = want
                ? Dimen.dp(getContext(),
                        AdaptiveLayout.detailPaneWidthDp(widthDp))
                : 0;
        if (want == twoPane && paneWidthPx == appliedPaneWidthPx) return;
        boolean changed = want != twoPane;
        twoPane = want;
        appliedPaneWidthPx = paneWidthPx;
        divider.setVisibility(want ? VISIBLE : GONE);
        pane.setVisibility(want ? VISIBLE : GONE);
        LayoutParams lp = (LayoutParams) pane.getLayoutParams();
        if (lp.width != paneWidthPx) {
            lp.width = paneWidthPx;
            pane.setLayoutParams(lp);
        }
        if (changed && twoPaneListener != null) twoPaneListener.run();
    }
}
