package com.taotao.wanxiang.util;

import android.content.Context;
import android.util.TypedValue;

public final class Dimen {

    private Dimen() {
    }

    public static int dp(Context ctx, float dp) {
        float density = ctx.getResources().getDisplayMetrics().density;
        return Math.round(dp * density);
    }

    public static int sp(Context ctx, float sp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, sp, ctx.getResources().getDisplayMetrics()));
    }
}
