package com.taotao.wanxiang.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;

import com.taotao.wanxiang.util.App;

public final class CoverLoader {
    public interface Callback {
        void onLoaded(String url, Bitmap bitmap);
    }

    private static final LruCache<String, Bitmap> CACHE =
            new LruCache<String, Bitmap>(24 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value == null ? 0 : Math.max(1, value.getByteCount() / 1024);
                }
            };

    private static final java.util.Map<String, java.util.List<Callback>> IN_FLIGHT =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<String, Long> FAILED_AT =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final long NEGATIVE_CACHE_MS = 60_000L;
    static final int MAX_WAITING_CALLBACKS = 64;
    static final int MAX_FAILED_ENTRIES = 512;

    private CoverLoader() {}

    public static Bitmap peek(String url) {
        return url == null ? null : CACHE.get(url);
    }

    public static void load(String url, Callback cb) {
        loadInternal(url, false, cb);
    }

    public static void loadHttpsGuarded(String url, Callback cb) {
        loadInternal(url, true, cb);
    }

    private static void loadInternal(String url, boolean guarded, Callback cb) {
        if (url == null || url.isEmpty() || cb == null) return;
        Bitmap hit = CACHE.get(url);
        if (hit != null) {
            cb.onLoaded(url, hit);
            return;
        }
        String flightKey = (guarded ? "g:" : "p:") + url;
        Long failedAt = FAILED_AT.get(flightKey);
        if (failedAt != null && System.currentTimeMillis() - failedAt < NEGATIVE_CACHE_MS) {
            return;
        }
        java.util.List<Callback> waiting = new java.util.ArrayList<>();
        waiting.add(cb);
        java.util.List<Callback> existing = IN_FLIGHT.putIfAbsent(flightKey, waiting);
        if (existing != null) {
            synchronized (existing) {
                if (IN_FLIGHT.get(flightKey) == existing) {
                    if (existing.size() < MAX_WAITING_CALLBACKS
                            && !existing.contains(cb)) {
                        existing.add(cb);
                    }
                    return;
                }
            }
            loadInternal(url, guarded, cb);
            return;
        }
        App.io().execute(() -> {
            Bitmap bmp = null;
            try {
                bmp = guarded ? downloadBitmapGuarded(url) : downloadBitmap(url);
            } catch (OutOfMemoryError oom) {
                bmp = null;
            }
            java.util.List<Callback> callbacks;
            synchronized (waiting) {
                callbacks = IN_FLIGHT.remove(flightKey);
            }
            if (bmp != null) {
                CACHE.put(url, bmp);
                FAILED_AT.remove(flightKey);
                final Bitmap result = bmp;
                if (callbacks != null) {
                    java.util.List<Callback> copy;
                    synchronized (callbacks) {
                        copy = new java.util.ArrayList<>(callbacks);
                    }
                    App.onMain(() -> {
                        for (Callback callback : copy) {
                            callback.onLoaded(url, result);
                        }
                    });
                }
            } else {
                long now = System.currentTimeMillis();
                pruneFailed(now);
                FAILED_AT.put(flightKey, now);
            }
        });
    }

    private static void pruneFailed(long now) {
        if (FAILED_AT.size() < MAX_FAILED_ENTRIES) return;
        FAILED_AT.entrySet().removeIf(
                e -> e.getValue() == null
                        || now - e.getValue() >= NEGATIVE_CACHE_MS);
        while (FAILED_AT.size() >= MAX_FAILED_ENTRIES) {
            String oldestKey = null;
            long oldestAt = Long.MAX_VALUE;
            for (java.util.Map.Entry<String, Long> e : FAILED_AT.entrySet()) {
                long at = e.getValue() == null ? 0 : e.getValue();
                if (at < oldestAt) {
                    oldestAt = at;
                    oldestKey = e.getKey();
                }
            }
            if (oldestKey == null) break;
            FAILED_AT.remove(oldestKey);
        }
    }

    private static Bitmap downloadBitmapGuarded(String rawUrl) {
        String url = rawUrl == null ? "" : rawUrl.trim();
        String upgraded = com.taotao.wanxiang.util.Http.upgradeToHttps(url);
        if (upgraded == null) {
            return null;
        }
        try {
            byte[] data = fetchBytesGuarded(upgraded, null, true, false);
            return data == null ? null : decodeBytesBounded(data);
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] fetchBytesGuarded(String url,
            java.util.Map<String, String> optionHeaders,
            boolean httpsOnly, boolean relaxSsl) throws Exception {
        return com.taotao.wanxiang.util.GuardedFetch.fetch(
                url, optionHeaders, httpsOnly, relaxSsl, 8 * 1024 * 1024);
    }

    private static Bitmap decodeBytesBounded(byte[] data) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        if (bounds.outWidth <= 0) {
            return null;
        }
        BitmapFactory.Options decOpt = new BitmapFactory.Options();
        decOpt.inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight);
        return BitmapFactory.decodeByteArray(data, 0, data.length, decOpt);
    }

    private static final int TARGET_W = 240;

    private static int sampleFor(int rawWidth) {
        return sampleFor(rawWidth, 0);
    }

    static int sampleFor(int rawWidth, int rawHeight) {
        if (rawWidth <= 0) return 1;
        int s = 1;
        while (rawWidth / (s * 2) >= TARGET_W) s *= 2;
        while (rawHeight > 0 && rawHeight / s > 720) s *= 2;
        while (rawHeight > 0
                && (long) (rawWidth / s) * (rawHeight / s) > 500_000L) s *= 2;
        return s;
    }

    private static Bitmap decodeFileBounded(String path) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        if (bounds.outWidth <= 0) return null;
        BitmapFactory.Options opt = new BitmapFactory.Options();
        opt.inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight);
        return BitmapFactory.decodeFile(path, opt);
    }

    private static Bitmap downloadBitmap(String rawUrl) {
        com.taotao.wanxiang.source.CharsetDecider.UrlOptions opt =
                com.taotao.wanxiang.source.CharsetDecider.parseUrlOptions(
                        rawUrl == null ? "" : rawUrl);
        String url = opt.url;
        if (url == null || url.isEmpty()) {
            return null;
        }
        if (url.startsWith("file://")) {
            try {
                String path = allowedLocalPath(url.substring("file://".length()));
                return path == null ? null : decodeFileBounded(path);
            } catch (Exception e) {
                return null;
            }
        }
        String lower = url.toLowerCase(java.util.Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return null;
        }
        try {
            byte[] data = fetchBytesGuarded(url, opt.headers, false, false);
            return data == null ? null : decodeBytesBounded(data);
        } catch (javax.net.ssl.SSLException e) {
            try {
                byte[] data = fetchBytesGuarded(url, opt.headers, false, true);
                return data == null ? null : decodeBytesBounded(data);
            } catch (Exception e2) {
                return null;
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static String allowedLocalPath(String path) throws Exception {
        android.content.Context ctx = com.taotao.wanxiang.util.AppContext.get();
        if (ctx == null || path == null) {
            return null;
        }
        String decoded = java.net.URLDecoder.decode(path, "UTF-8");
        java.io.File target = new java.io.File(decoded).getCanonicalFile();
        java.io.File[] roots = new java.io.File[]{
                ctx.getFilesDir(), ctx.getCacheDir(), ctx.getExternalFilesDir(null)};
        for (java.io.File root : roots) {
            if (root == null) {
                continue;
            }
            String rootPath = root.getCanonicalPath();
            if (target.getPath().equals(rootPath)
                    || target.getPath().startsWith(rootPath + java.io.File.separator)) {
                return target.getPath();
            }
        }
        return null;
    }
}
