package com.taotao.wanxiang.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import java.util.Calendar;
import java.util.TimeZone;

public final class PlaybackTime {
    private long started = -1;
    private final String type;

    public PlaybackTime(String type) {
        this.type = type;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("daily_playback", Context.MODE_PRIVATE);
    }

    public static long today(Context ctx, String type) {
        SharedPreferences store = prefs(ctx);
        long day = ReadingStats.epochDayOfMillis(System.currentTimeMillis(), TimeZone.getDefault());
        return store.getLong(type + "_day", -1) == day ? store.getLong(type, 0) / 1000 : 0;
    }

    public void update(Context ctx, boolean playing) {
        long now = SystemClock.elapsedRealtime();
        if (started >= 0 && (!playing || now - started >= 15000)) {
            Calendar local = Calendar.getInstance();
            long wall = local.getTimeInMillis();
            long day = ReadingStats.epochDayOfMillis(wall, local.getTimeZone());
            local.set(Calendar.HOUR_OF_DAY, 0);
            local.set(Calendar.MINUTE, 0);
            local.set(Calendar.SECOND, 0);
            local.set(Calendar.MILLISECOND, 0);
            long delta = Math.max(0, Math.min(now - started, wall - local.getTimeInMillis()));
            SharedPreferences store = prefs(ctx);
            long prior = store.getLong(type + "_day", -1) == day ? store.getLong(type, 0) : 0;
            store.edit().putLong(type + "_day", day).putLong(type, prior + delta).apply();
            started = -1;
        }
        if (playing && started < 0) started = now;
    }
}
