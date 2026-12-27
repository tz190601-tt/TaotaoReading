package com.taotao.wanxiang.music;

import android.content.Context;

import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.database.StandaloneDatabaseProvider;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.TransferListener;
import androidx.media3.datasource.cache.CacheDataSource;
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor;
import androidx.media3.datasource.cache.SimpleCache;

import com.taotao.wanxiang.util.Prefs;

import java.io.File;

@OptIn(markerClass = UnstableApi.class)
public final class MusicCache {

    public static final String PREF_CACHE_MB = "music_cache_mb";
    public static final int DEFAULT_MB = 512;

    private static SimpleCache cache;
    private static int cacheMb;

    private MusicCache() {}

    private static int readers;

    public enum ClearResult {
        CLEARED, BUSY, FAILED
    }

    static DataSource.Factory factory(Context context, DataSource.Factory upstream) {
        Context app = context.getApplicationContext();
        return () -> new Reader(app, upstream);
    }

    private static final class Reader implements DataSource {
        private final Context context;
        private final DataSource.Factory upstream;
        private final java.util.List<TransferListener> listeners = new java.util.ArrayList<>();
        private DataSource delegate;
        private boolean cached;

        Reader(Context context, DataSource.Factory upstream) {
            this.context = context;
            this.upstream = upstream;
        }

        @Override public void addTransferListener(TransferListener listener) {
            listeners.add(listener);
            if (delegate != null) delegate.addTransferListener(listener);
        }

        @Override public long open(DataSpec spec) throws java.io.IOException {
            if (delegate != null) throw new IllegalStateException("数据源已打开");
            synchronized (MusicCache.class) {
                try {
                    delegate = new CacheDataSource.Factory().setCache(get(context))
                            .setUpstreamDataSourceFactory(upstream)
                            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR).createDataSource();
                    readers++;
                    cached = true;
                } catch (RuntimeException unavailable) {
                    delegate = upstream.createDataSource();
                }
            }
            try {
                for (TransferListener listener : listeners) delegate.addTransferListener(listener);
                return delegate.open(spec);
            } catch (java.io.IOException | RuntimeException error) {
                try {
                    close();
                } catch (java.io.IOException secondary) {
                    error.addSuppressed(secondary);
                }
                throw error;
            }
        }

        @Override public int read(byte[] buffer, int offset, int length) throws java.io.IOException {
            return delegate.read(buffer, offset, length);
        }

        @Override public android.net.Uri getUri() {
            return delegate == null ? null : delegate.getUri();
        }

        @Override public java.util.Map<String, java.util.List<String>> getResponseHeaders() {
            return delegate == null ? java.util.Collections.emptyMap() : delegate.getResponseHeaders();
        }

        @Override public void close() throws java.io.IOException {
            if (delegate == null) return;
            try {
                delegate.close();
            } finally {
                delegate = null;
                if (cached) {
                    synchronized (MusicCache.class) {
                        readers--;
                        cached = false;
                    }
                }
            }
        }
    }

    static synchronized void removeResource(Context context, String key) {
        get(context).removeResource(key);
    }

    private static synchronized SimpleCache get(Context ctx) {
        Context app = ctx.getApplicationContext();
        int mb = MusicLogic.clampCacheMb(
                Prefs.getInt(app, PREF_CACHE_MB, DEFAULT_MB));
        if (cache != null && readers == 0 && mb != cacheMb) {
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

    public static synchronized ClearResult clear(Context ctx) {
        if (readers > 0) return ClearResult.BUSY;
        try {
            if (cache != null) {
                cache.release();
                cache = null;
            }
            File dir = new File(ctx.getCacheDir(), "music-cache");
            deleteTree(dir);
            return dir.exists() ? ClearResult.FAILED : ClearResult.CLEARED;
        } catch (RuntimeException failure) {
            return ClearResult.FAILED;
        }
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
