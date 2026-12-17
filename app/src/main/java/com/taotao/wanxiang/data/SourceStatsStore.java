package com.taotao.wanxiang.data;

import android.content.Context;

import com.taotao.wanxiang.source.SourceEngine;
import com.taotao.wanxiang.source.SourceStats;
import com.taotao.wanxiang.util.AppContext;
import com.taotao.wanxiang.util.Prefs;

import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public final class SourceStatsStore {

    private static final String KEY_PREFIX = "srcstats_v1_";
    private static final Object LOCK = new Object();
    private static volatile boolean observerInstalled;

    static final int MAX_KEYS = 1024;
    private static final long FLUSH_DELAY_MS = 2000L;
    private static final Map<String, SourceStats.Record> cache =
            new HashMap<String, SourceStats.Record>();
    private static final Set<String> dirtyKeys = new HashSet<String>();
    private static final Set<String> removedKeys = new HashSet<String>();
    private static boolean cacheLoaded;
    private static boolean flushScheduled;
    private static Context appContext;
    private static ScheduledExecutorService flusher;

    private SourceStatsStore() {
    }

    private static String keyOf(String sourceUrl) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest((sourceUrl == null ? "" : sourceUrl).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder(KEY_PREFIX);
            for (byte b : digest) {
                sb.append(String.format("%02x", b & 0xFF));
            }
            return sb.toString();
        } catch (Exception e) {
            return KEY_PREFIX + Integer.toHexString(
                    (sourceUrl == null ? "" : sourceUrl).hashCode());
        }
    }

    private static void ensureLoadedLocked(Context app) {
        appContext = app;
        if (cacheLoaded) {
            return;
        }
        cacheLoaded = true;
        try {
            Map<String, ?> all = Prefs.sp(app).getAll();
            for (Map.Entry<String, ?> e : all.entrySet()) {
                if (e.getKey() != null && e.getKey().startsWith(KEY_PREFIX)
                        && e.getValue() instanceof String) {
                    cache.put(e.getKey(), SourceStats.parse((String) e.getValue()));
                }
            }
        } catch (Exception ignored) {

        }
        pruneLocked();
    }

    private static void pruneLocked() {
        List<String> doomed = selectPruneKeys(cache, MAX_KEYS);
        for (String k : doomed) {
            cache.remove(k);
            dirtyKeys.remove(k);
            removedKeys.add(k);
        }
        if (!doomed.isEmpty()) {
            scheduleFlushLocked();
        }
    }

    static List<String> selectPruneKeys(Map<String, SourceStats.Record> records, int max) {
        List<String> out = new ArrayList<String>();
        if (records == null || max < 0 || records.size() <= max) {
            return out;
        }
        List<String> keys = new ArrayList<String>(records.keySet());
        Collections.sort(keys, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                long ta = lastActivity(records.get(a));
                long tb = lastActivity(records.get(b));
                if (ta != tb) return ta < tb ? -1 : 1;
                return a.compareTo(b);
            }
        });
        out.addAll(keys.subList(0, records.size() - max));
        return out;
    }

    private static long lastActivity(SourceStats.Record r) {
        if (r == null) return 0L;
        long m = 0L;
        for (long t : r.lastAt) {
            if (t > m) m = t;
        }
        return m;
    }

    static SourceStats.Record copyOf(SourceStats.Record r) {
        SourceStats.Record c = new SourceStats.Record();
        if (r == null) return c;
        System.arraycopy(r.ok, 0, c.ok, 0, r.ok.length);
        System.arraycopy(r.fail, 0, c.fail, 0, r.fail.length);
        System.arraycopy(r.consecFail, 0, c.consecFail, 0, r.consecFail.length);
        System.arraycopy(r.lastKind, 0, c.lastKind, 0, r.lastKind.length);
        System.arraycopy(r.lastAt, 0, c.lastAt, 0, r.lastAt.length);
        return c;
    }

    private static void scheduleFlushLocked() {
        if (flushScheduled) {
            return;
        }
        flushScheduled = true;
        try {
            if (flusher == null) {
                flusher = Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread t = new Thread(r, "srcstats-flush");
                    t.setDaemon(true);
                    return t;
                });
            }
            flusher.schedule(new Runnable() {
                @Override
                public void run() {
                    flushPending(null);
                }
            }, FLUSH_DELAY_MS, TimeUnit.MILLISECONDS);
        } catch (Exception ignored) {
            flushScheduled = false;
        }
    }

    public static void flushPending(Context ctx) {
        synchronized (LOCK) {
            flushScheduled = false;
            Context app = ctx != null ? ctx.getApplicationContext() : appContext;
            if (app == null || (dirtyKeys.isEmpty() && removedKeys.isEmpty())) {
                return;
            }
            try {
                android.content.SharedPreferences.Editor ed = Prefs.sp(app).edit();
                for (String k : dirtyKeys) {
                    SourceStats.Record r = cache.get(k);
                    if (r != null) {
                        ed.putString(k, SourceStats.serialize(r));
                    }
                }
                for (String k : removedKeys) {
                    ed.remove(k);
                }
                ed.apply();
                dirtyKeys.clear();
                removedKeys.clear();
            } catch (Exception ignored) {

            }
        }
    }

    public static void record(Context ctx, String sourceUrl, SourceStats.Ring ring,
                              boolean success, SourceStats.FailKind kind) {
        if (ctx == null || sourceUrl == null || sourceUrl.isEmpty() || ring == null) {
            return;
        }
        synchronized (LOCK) {
            try {
                ensureLoadedLocked(ctx.getApplicationContext());
                String key = keyOf(sourceUrl);
                SourceStats.Record r = cache.get(key);
                if (r == null) {
                    r = new SourceStats.Record();
                    cache.put(key, r);
                    removedKeys.remove(key);
                }
                r.record(ring, success, kind, System.currentTimeMillis());
                dirtyKeys.add(key);
                if (cache.size() > MAX_KEYS) {
                    pruneLocked();
                }
                scheduleFlushLocked();
            } catch (Exception ignored) {

            }
        }
    }

    public static SourceStats.Record load(Context ctx, String sourceUrl) {
        if (ctx == null || sourceUrl == null) {
            return new SourceStats.Record();
        }
        synchronized (LOCK) {
            try {
                ensureLoadedLocked(ctx.getApplicationContext());
                return copyOf(cache.get(keyOf(sourceUrl)));
            } catch (Exception e) {
                return new SourceStats.Record();
            }
        }
    }

    public static Map<String, SourceStats.Record> loadAll(Context ctx, List<String> urls) {
        Map<String, SourceStats.Record> out = new HashMap<String, SourceStats.Record>();
        if (ctx == null || urls == null) {
            return out;
        }
        synchronized (LOCK) {
            try {
                ensureLoadedLocked(ctx.getApplicationContext());
                for (String u : urls) {
                    if (u == null || u.isEmpty()) {
                        continue;
                    }
                    SourceStats.Record r = cache.get(keyOf(u));
                    if (r != null && r.hasData()) {
                        out.put(u, copyOf(r));
                    }
                }
            } catch (Exception ignored) {

            }
        }
        return out;
    }

    public static void installObserver() {
        if (observerInstalled) {
            return;
        }
        observerInstalled = true;
        SourceEngine.setFetchObserver(new SourceEngine.FetchObserver() {
            @Override
            public void onFetch(String sourceUrl, SourceStats.Ring ring, boolean success,
                                SourceStats.FailKind kind) {
                record(AppContext.get(), sourceUrl, ring, success, kind);
            }
        });
    }

    private static String kindLabel(SourceStats.FailKind kind) {
        if (kind == null) {
            return "";
        }
        switch (kind) {
            case EMPTY:
                return "源站没数据";
            case INVALID:
                return "数据异常";
            case NETWORK:
                return "网络失败";
            case OTHER:
                return "其他失败";
            default:
                return "";
        }
    }

    public static String summaryLine(SourceStats.Record r) {
        if (r == null || !r.hasData()) {
            return "";
        }
        StringBuilder sb = new StringBuilder("真机记录：");
        sb.append("目录 ").append(r.okCount(SourceStats.Ring.TOC))
                .append("/").append(r.okCount(SourceStats.Ring.TOC)
                        + r.failCount(SourceStats.Ring.TOC));
        sb.append(" · 正文 ").append(r.okCount(SourceStats.Ring.CONTENT))
                .append("/").append(r.okCount(SourceStats.Ring.CONTENT)
                        + r.failCount(SourceStats.Ring.CONTENT));
        SourceStats.Ring worst = null;
        if (r.consecFail(SourceStats.Ring.CONTENT)
                >= r.consecFail(SourceStats.Ring.TOC)) {
            worst = SourceStats.Ring.CONTENT;
        } else {
            worst = SourceStats.Ring.TOC;
        }
        if (SourceStats.isUnhealthy(r)) {
            sb.append(" · ").append(worst == SourceStats.Ring.CONTENT ? "正文" : "目录")
                    .append("连续失败 ").append(r.consecFail(worst)).append(" 次");
            String kl = kindLabel(r.lastKind(worst));
            if (!kl.isEmpty()) {
                sb.append("（最近：").append(kl).append("）");
            }
        } else if (r.lastAt(SourceStats.Ring.CONTENT) > 0
                || r.lastAt(SourceStats.Ring.TOC) > 0) {
            long at = Math.max(r.lastAt(SourceStats.Ring.CONTENT),
                    r.lastAt(SourceStats.Ring.TOC));
            sb.append(" · 最近 ").append(new SimpleDateFormat("MM-dd HH:mm", Locale.ROOT)
                    .format(new Date(at)));
        }
        return sb.toString();
    }
}
