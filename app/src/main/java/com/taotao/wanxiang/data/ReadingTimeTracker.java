package com.taotao.wanxiang.data;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Prefs;

import java.util.List;
import java.util.TimeZone;

public final class ReadingTimeTracker {

    private static final long HEARTBEAT_MS = 20 * 1000L;

    private final Context appContext;
    private final String bookKey;
    private final String bookName;
    private final int type;
    private final ReadingTimer timer;
    private final ReadingStats.Remainder remainder = new ReadingStats.Remainder();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private boolean foreground;
    private long wallBaseMs;
    private long elapsedBaseMs;
    private long lastInteractionNotifyMs;

    private final Runnable heartbeat = new Runnable() {
        @Override
        public void run() {
            if (!foreground) {
                return;
            }
            flush(timer.heartbeat(SystemClock.elapsedRealtime()));
            handler.postDelayed(this, HEARTBEAT_MS);
        }
    };

    public ReadingTimeTracker(Context ctx, long bookId, String bookName, int type) {
        this.appContext = ctx.getApplicationContext();
        this.bookKey = ReadingStats.bookKeyOf(bookId);
        this.bookName = bookName == null ? "" : bookName;
        this.type = type;
        if (type == ReadingStats.TYPE_TTS) {
            this.timer = new ReadingTimer(Long.MAX_VALUE / 4, Long.MAX_VALUE / 4);
        } else if (type == ReadingStats.TYPE_COMIC) {
            this.timer = new ReadingTimer(ReadingTimer.COMIC_IDLE_LIMIT_MS,
                    ReadingTimer.IDLE_GRACE_MS);
        } else {
            this.timer = new ReadingTimer(ReadingTimer.TEXT_IDLE_LIMIT_MS,
                    ReadingTimer.IDLE_GRACE_MS);
        }
    }

    public boolean isEnabled() {
        return Prefs.getBool(appContext, ReadingStats.PREF_RECORD_ENABLED, true);
    }

    public void onForeground() {
        if (foreground) {
            return;
        }
        foreground = true;
        if (!isEnabled()) {
            return;
        }
        long elapsed = SystemClock.elapsedRealtime();
        wallBaseMs = System.currentTimeMillis();
        elapsedBaseMs = elapsed;
        timer.start(elapsed);
        handler.removeCallbacks(heartbeat);
        handler.postDelayed(heartbeat, HEARTBEAT_MS);
    }

    public void onBackground() {
        if (!foreground) {
            return;
        }
        foreground = false;
        handler.removeCallbacks(heartbeat);
        flush(timer.pause(SystemClock.elapsedRealtime()));
    }

    public void onInteraction() {
        if (!foreground || !timer.isRunning()) {
            return;
        }
        long elapsed = SystemClock.elapsedRealtime();
        if (elapsed - lastInteractionNotifyMs < 1000) {
            return;
        }
        lastInteractionNotifyMs = elapsed;
        timer.interaction(elapsed);
    }

    private void flush(List<long[]> intervals) {
        if (intervals == null || intervals.isEmpty()) {
            return;
        }
        final long wallBase = wallBaseMs;
        final long elapsedBase = elapsedBaseMs;
        App.io().execute(() -> {
            synchronized (remainder) {
                ReadingStatsDao dao = new ReadingStatsDao(appContext);
                TimeZone tz = TimeZone.getDefault();
                for (long[] interval : intervals) {
                    long startWall = wallBase + (interval[0] - elapsedBase);
                    long endWall = wallBase + (interval[1] - elapsedBase);
                    for (long[] chunk : ReadingStats.splitByDayMillis(startWall, endWall, tz)) {
                        long seconds = remainder.credit(chunk[1]);
                        if (seconds > 0) {
                            dao.addSeconds(bookKey, bookName, type, chunk[0], seconds);
                        }
                    }
                }
            }
        });
    }
}
