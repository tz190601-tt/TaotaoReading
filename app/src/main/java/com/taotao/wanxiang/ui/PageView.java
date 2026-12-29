package com.taotao.wanxiang.ui;

import android.content.Context;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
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

    protected static void showSearchKeyboard(EditText input) {
        if (!input.requestFocus()) return;
        input.post(() -> {
            if (!input.isShown() || !input.hasFocus() || !input.hasWindowFocus()) return;
            InputMethodManager imm = input.getContext().getSystemService(InputMethodManager.class);
            if (imm != null) imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        });
    }

    protected static void dismissSearchKeyboard(EditText input) {
        if (input.isShown() && input.hasWindowFocus()) {
            InputMethodManager imm = input.getContext().getSystemService(InputMethodManager.class);
            if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        }
        input.clearFocus();
    }

    public void onInsetsChanged(int topInsetPx, int bottomSpacePx) {
        this.topInset = topInsetPx;
        this.bottomSpace = bottomSpacePx;
    }
}
