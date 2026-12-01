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

    // 各 getter 均兜底 ClassCastException：存量值类型与读取类型不一致
    // （如旧版本以其它类型存过同 key）时返回默认值而不是崩溃。

    public static int getInt(Context ctx, String key, int def) {
        try {
            return sp(ctx).getInt(key, def);
        } catch (ClassCastException e) {
            return def;
        }
    }

    public static void putInt(Context ctx, String key, int value) {
        sp(ctx).edit().putInt(key, value).apply();
    }

    public static String getString(Context ctx, String key, String def) {
        try {
            return sp(ctx).getString(key, def);
        } catch (ClassCastException e) {
            return def;
        }
    }

    public static void putString(Context ctx, String key, String value) {
        sp(ctx).edit().putString(key, value).apply();
    }

    public static boolean getBool(Context ctx, String key, boolean def) {
        try {
            return sp(ctx).getBoolean(key, def);
        } catch (ClassCastException e) {
            return def;
        }
    }

    public static void putBool(Context ctx, String key, boolean value) {
        sp(ctx).edit().putBoolean(key, value).apply();
    }

    public static long getLong(Context ctx, String key, long def) {
        try {
            return sp(ctx).getLong(key, def);
        } catch (ClassCastException e) {
            return def;
        }
    }

    public static void putLong(Context ctx, String key, long value) {
        sp(ctx).edit().putLong(key, value).apply();
    }
}
