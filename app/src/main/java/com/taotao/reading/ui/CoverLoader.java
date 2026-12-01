package com.taotao.reading.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;

import com.taotao.reading.util.App;

/** 在线封面图加载：内存 LRU 缓存 + 后台下载，失败静默（调用方保留占位封面）。 */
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
        App.io().execute(() -> {
            Bitmap bmp = downloadBitmap(url);
            if (bmp != null) {
                CACHE.put(url, bmp);
                App.onMain(() -> cb.onLoaded(url, bmp));
            }
        });
    }

    /** 直接以字节流下载并解码图片（Http 工具面向文本，故图片单独处理）。 */
    private static Bitmap downloadBitmap(String url) {
        // 本地文件封面（如 EPUB 导入落盘的封面）：直接解码文件，不走网络
        if (url != null && url.startsWith("file://")) {
            try {
                BitmapFactory.Options opt = new BitmapFactory.Options();
                opt.inSampleSize = 2; // 封面展示尺寸小，降采样省内存
                return BitmapFactory.decodeFile(url.substring("file://".length()), opt);
            } catch (Exception e) {
                return null;
            }
        }
        java.io.InputStream in = null;
        try {
            java.net.HttpURLConnection conn =
                    (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(12000);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
            conn.setInstanceFollowRedirects(true);
            if (conn.getResponseCode() / 100 != 2) return null;
            in = conn.getInputStream();
            BitmapFactory.Options opt = new BitmapFactory.Options();
            opt.inSampleSize = 2; // 封面展示尺寸小，降采样省内存
            return BitmapFactory.decodeStream(in, null, opt);
        } catch (Exception e) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) {}
        }
    }
}
