package com.taotao.wanxiang.music;

import android.content.Context;

import androidx.media3.database.StandaloneDatabaseProvider;
import androidx.media3.datasource.cache.Cache;
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor;
import androidx.media3.datasource.cache.SimpleCache;

import com.taotao.wanxiang.util.Prefs;

import java.io.File;

public final class MusicCache {

    public static final String PREF_CACHE_MB = "music_cache_mb";
    public static final int DEFAULT_MB = 512;

    private static SimpleCache cache;
    private static int cacheMb;

    private MusicCache() {}

    public static synchronized Cache get(Context ctx) {
        Context app = ctx.getApplicationContext();
        int mb = MusicLogic.clampCacheMb(
                Prefs.getInt(app, PREF_CACHE_MB, DEFAULT_MB));
        if (cache != null && mb != cacheMb) {
            cache.release();
            cache = null;
        }
        if (cache == null) {
            File dir = new File(app.getCacheDir(), "music-cache");
            cache = new SimpleCache(dir,
                    new LeastRecentlyUsedCacheEvictor(mb * 1024L * 1024L),
                    new StandaloneDatabaseProvider(app));
            cacheMb = mb;
        }
        return cache;
    }

    public static int capMb(Context ctx) {
        return MusicLogic.clampCacheMb(
                Prefs.getInt(ctx, PREF_CACHE_MB, DEFAULT_MB));
    }

    public static void setCapMb(Context ctx, int mb) {
        Prefs.putInt(ctx, PREF_CACHE_MB, MusicLogic.clampCacheMb(mb));
    }

    public static synchronized long sizeBytes(Context ctx) {
        try {
            return get(ctx).getCacheSpace();
        } catch (Exception e) {
            return dirSize(new File(ctx.getCacheDir(), "music-cache"));
        }
    }

    public static synchronized void clear(Context ctx) {
        if (cache != null) {
            try {
                cache.release();
            } catch (Exception ignored) {
            }
            cache = null;
        }
        deleteTree(new File(ctx.getCacheDir(), "music-cache"));
    }

    private static long dirSize(File file) {
        if (file == null || !file.exists()) return 0;
        if (file.isFile()) return file.length();
        long total = 0;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) total += dirSize(child);
        }
        return total;
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) deleteTree(child);
            }
        }
        file.delete();
    }
}
