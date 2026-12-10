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

    /** 在途请求合并 + 失败负缓存（审查 M4：同 URL 并发重复下载、失败封面滚动重下）。 */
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
            return; // 同 URL 已在下载，完成后入缓存，下次绑定即命中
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

    /** 封面目标宽度：列表/书架封面展示宽度上限，按此算采样率防大图整图入内存。 */
    private static final int TARGET_W = 240;

    /**
     * 按目标宽度算 inSampleSize（先 inJustDecodeBounds 量原始尺寸）。
     * 原实现固定采样 2：4000px 宽的封面仍会解出 2000px 大图，
     * 书架一屏几十张时内存直接爆。流不可复读时退回固定采样 2。
     */
    private static int sampleFor(int rawWidth) {
        return sampleFor(rawWidth, 0);
    }

    /** 采样同时约束宽/高/总像素（审查 M4：240×100000 长图只按宽采样
     *  会解出约 96MB 位图）。 */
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

    /** 直接以字节流下载并解码图片（Http 工具面向文本，故图片单独处理）。 */
    private static Bitmap downloadBitmap(String rawUrl) {
        // v2.1.0：封面 URL 同样可能带 Legado ,{选项JSON} 后缀（漫画源封面
        // 常靠 Referer 防盗链）——先解析选项，真 URL 请求、headers 透传，
        // 与正文图片加载器 ComicImageLoader 同口径
        com.taotao.reading.source.CharsetDecider.UrlOptions opt =
                com.taotao.reading.source.CharsetDecider.parseUrlOptions(
                        rawUrl == null ? "" : rawUrl);
        String url = opt.url;
        // 本地文件封面（如 EPUB 导入落盘的封面）：直接解码文件，不走网络
        if (url != null && url.startsWith("file://")) {
            try {
                return decodeFileBounded(url.substring("file://".length()));
            } catch (Exception e) {
                return null;
            }
        }
        java.io.InputStream in = null;
        java.net.HttpURLConnection conn = null;
        try {
            conn = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            // 封面同样来自书源杂站，证书不规范时不应连封面都拉不到：同 Http 的宽松 SSL
            com.taotao.reading.util.Http.relaxSsl(conn);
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
            // 两遍解码：第一遍只量尺寸，第二遍按采样率解码（网络流不可复读，
            // 故整流先读入内存再两次 decodeByteArray；封面字节数有 8MB 上限）
            // v1.5.1：响应流赋给 in 由 finally 显式关闭（原实现 in 从未赋值、
            // 流从不关闭，只靠 disconnect 兜底，死变量一并消除）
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
        } catch (Exception e) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) {}
            // 1.0 审查修复：原实现从不 disconnect，连接池被失败/早退路径逐个占满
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
