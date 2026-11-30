package com.taotao.reading.util;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 应用设置存储（SharedPreferences，文件名 taotao_settings）与便捷读写方法。
 */
public final class Prefs {

    public static final String FILE_NAME = "taotao_settings";

    private Prefs() {
    }

    public static SharedPreferences sp(Context ctx) {
        return ctx.getApplicationContext()
                .getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE);
    }

    public static int getInt(Context ctx, String key, int def) {
        return sp(ctx).getInt(key, def);
    }

    public static void putInt(Context ctx, String key, int value) {
        sp(ctx).edit().putInt(key, value).apply();
    }

    public static String getString(Context ctx, String key, String def) {
        return sp(ctx).getString(key, def);
    }

    public static void putString(Context ctx, String key, String value) {
        sp(ctx).edit().putString(key, value).apply();
    }

    public static boolean getBool(Context ctx, String key, boolean def) {
        return sp(ctx).getBoolean(key, def);
    }

    public static void putBool(Context ctx, String key, boolean value) {
        sp(ctx).edit().putBoolean(key, value).apply();
    }

    public static long getLong(Context ctx, String key, long def) {
        return sp(ctx).getLong(key, def);
    }

    public static void putLong(Context ctx, String key, long value) {
        sp(ctx).edit().putLong(key, value).apply();
    }
}
