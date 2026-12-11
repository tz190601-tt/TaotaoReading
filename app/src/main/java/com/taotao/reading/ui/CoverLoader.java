package com.taotao.reading.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;

import com.taotao.reading.util.App;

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

    private static final java.util.Set<String> IN_FLIGHT =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private static final java.util.Map<String, Long> FAILED_AT =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final long NEGATIVE_CACHE_MS = 60_000L;

    private CoverLoader() {}

    public static Bitmap peek(String url) {
        return url == null ? null : CACHE.get(url);
    }

    public static void load(String url, Callback cb) {
        if (url == null || url.isEmpty()) return;
        Bitmap hit = CACHE.get(url);
        if (hit != null) {
            cb.onLoaded(url, hit);
            return;
        }
        Long failedAt = FAILED_AT.get(url);
        if (failedAt != null && System.currentTimeMillis() - failedAt < NEGATIVE_CACHE_MS) {
            return;
        }
        if (!IN_FLIGHT.add(url)) {
            return;
        }
        App.io().execute(() -> {
            try {
                Bitmap bmp = downloadBitmap(url);
                if (bmp != null) {
                    CACHE.put(url, bmp);
                    FAILED_AT.remove(url);
                    App.onMain(() -> cb.onLoaded(url, bmp));
                } else {
                    FAILED_AT.put(url, System.currentTimeMillis());
                }
            } catch (OutOfMemoryError oom) {
                FAILED_AT.put(url, System.currentTimeMillis());
            } finally {
                IN_FLIGHT.remove(url);
            }
        });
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

        com.taotao.reading.source.CharsetDecider.UrlOptions opt =
                com.taotao.reading.source.CharsetDecider.parseUrlOptions(
                        rawUrl == null ? "" : rawUrl);
        String url = opt.url;

        if (url != null && url.startsWith("file://")) {
            try {
                return decodeFileBounded(url.substring("file://".length()));
            } catch (Exception e) {
                return null;
            }
        }
        try {
            return downloadBitmapAttempt(url, opt, false);
        } catch (javax.net.ssl.SSLException e) {
            try {
                return downloadBitmapAttempt(url, opt, true);
            } catch (Exception e2) {
                return null;
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static Bitmap downloadBitmapAttempt(String url,
            com.taotao.reading.source.CharsetDecider.UrlOptions opt,
            boolean relaxSsl) throws Exception {
        java.io.InputStream in = null;
        java.net.HttpURLConnection conn = null;
        try {
            conn = (java.net.HttpURLConnection) new java.net.URL(
                    com.taotao.reading.util.Http.encodeUrlForRequest(url)).openConnection();

            if (relaxSsl) com.taotao.reading.util.Http.relaxSsl(conn);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(12000);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
            for (java.util.Map.Entry<String, String> e : opt.headers.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    conn.setRequestProperty(e.getKey(), e.getValue());
                }
            }
            conn.setInstanceFollowRedirects(true);
            if (conn.getResponseCode() / 100 != 2) return null;

            in = conn.getInputStream();
            byte[] data = readAll(in, 8 * 1024 * 1024);
            if (data == null) return null;
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            if (bounds.outWidth <= 0) return null;
            BitmapFactory.Options decOpt = new BitmapFactory.Options();
            decOpt.inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight);
            return BitmapFactory.decodeByteArray(data, 0, data.length, decOpt);
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) {}

            if (conn != null) conn.disconnect();
        }
    }

    private static byte[] readAll(java.io.InputStream in, int maxBytes) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int r, total = 0;
        while ((r = in.read(buf)) > 0) {
            total += r;
            if (total > maxBytes) return null;
            bos.write(buf, 0, r);
        }
        return bos.toByteArray();
    }
}
