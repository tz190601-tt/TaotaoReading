package com.taotao.reading.util;

import android.content.Context;
import android.util.TypedValue;

/**
 * 尺寸换算工具：dp/sp 与 px 互转。
 */
public final class Dimen {

    private Dimen() {
    }

    /** dp 转 px（四舍五入）。 */
    public static int dp(Context ctx, float dp) {
        float density = ctx.getResources().getDisplayMetrics().density;
        return Math.round(dp * density);
    }

    /** sp 转 px（四舍五入，跟随系统字体缩放）。 */
    public static int sp(Context ctx, float sp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, sp, ctx.getResources().getDisplayMetrics()));
    }
}
