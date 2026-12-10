package com.taotao.reading.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;

import com.taotao.reading.source.CharsetDecider;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Http;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 漫画图片加载器（v2.1.0）：内存 LruCache + 磁盘 LRU 缓存 + 网络抓取。
 *
 * <p>口径：</p>
 * <ul>
 *   <li>内存缓存按字节计，上限取可用堆的 1/8（懒加载持有者初始化，
 *       避免类加载期触碰 Android 类，纯方法可独立做 JVM 自测）。</li>
 *   <li>磁盘缓存独立目录 {@code cacheDir/comic_images}，按 URL 哈希命名
 *       存<b>原始字节</b>（同一图可按不同目标宽度重复解码）；总量上限
 *       {@link #DISK_LIMIT_BYTES}（512MB），超限按最后修改时间从最旧淘汰。</li>
 *   <li>抓取并发上限 3（固定线程池）；网络失败带退避重试 2 次
 *       （v2.3.16，见 {@link #retryDelayMs}）。</li>
 *   <li>请求头透传：URL 带 Legado {@code ,{选项JSON}} 后缀时用
 *       {@link CharsetDecider#parseUrlOptions} 解析，headers（含 Referer /
 *       UA / Cookie）原样带上——漫画站防盗链主要靠这一层。</li>
 *   <li>长图防 OOM：解码先量原始尺寸再算采样率——按目标宽度采样之外，
 *       再以「单图解码像素 ≤ {@link #MAX_DECODE_PIXELS}、高 ≤
 *       {@link #MAX_DECODE_HEIGHT}」封顶（条漫长图整图解码必爆内存，
 *       宁可略降清晰度）。本地 file:// 与 data: URL 同样支持（前者供
 *       本地测试图，后者供个别内嵌图源）。</li>
 * </ul>
 */
public final class ComicImageLoader {

    public interface Callback {
        void onLoaded(String url, Bitmap bitmap);

        void onFailed(String url);
    }

    public interface SizeCallback {
        /** width/height 为原始像素尺寸；取不到时为 0。 */
        void onSize(String url, int width, int height);
    }

    static final long DISK_LIMIT_BYTES = 512L * 1024 * 1024;
    static final int MAX_DECODE_PIXELS = 12_000_000;
    static final int MAX_DECODE_HEIGHT = 8192;
    private static final int MAX_IMAGE_BYTES = 32 * 1024 * 1024;
    private static final String DIR_NAME = "comic_images";

    /** 抓取/解码线程池：固定 3 线程即并发上限。 */
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "comic-image");
        t.setDaemon(true);
        return t;
    });

    /** 已探明的原始尺寸缓存（磁盘文件名 → [w,h]），有界 LRU（审查 L6：
     *  原 ConcurrentHashMap 以完整 URL 为键只进不出、键含请求头选项）。 */
    private static final Map<String, int[]> SIZE_CACHE =
            java.util.Collections.synchronizedMap(
                    new java.util.LinkedHashMap<String, int[]>(128, 0.75f, true) {
                        @Override
                        protected boolean removeEldestEntry(
                                Map.Entry<String, int[]> eldest) {
                            return size() > 512;
                        }
                    });

    private static volatile long lastTrimMs;

    private ComicImageLoader() {
    }

    /** 内存缓存持有者：首次使用时才初始化（类加载期不触碰 Android 类）。 */
    private static class MemHolder {
        static final LruCache<String, Bitmap> MEM =
                new LruCache<String, Bitmap>(
                        (int) (Runtime.getRuntime().maxMemory() / 8 / 1024)) {
                    @Override
                    protected int sizeOf(String key, Bitmap value) {
                        return value == null ? 0 : Math.max(1, value.getByteCount() / 1024);
                    }
                };
    }

    // ------------------------------------------------------------------
    // 纯逻辑（JVM 可测）
    // ------------------------------------------------------------------

    /** 磁盘缓存文件名：干净 URL（剥选项后缀）的 MD5，跨图不碰撞、与参数无关。 */
    public static String diskFileName(String url) {
        String clean = CharsetDecider.parseUrlOptions(url == null ? "" : url).url;
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(clean.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b & 0xFF));
            }
            return sb.append(".img").toString();
        } catch (Exception e) {
            return Integer.toHexString(clean.hashCode()) + ".img";
        }
    }

    /**
     * 解码采样率（2 的幂）：先按目标宽度采样，再按像素/高度上限封顶。
     * rawW/rawH ≤ 0（尺寸未知）时返回 1。
     */
    public static int sampleSizeFor(int rawW, int rawH, int targetW) {
        if (rawW <= 0 || rawH <= 0) {
            return 1;
        }
        int s = 1;
        if (targetW > 0) {
            while (rawW / (s * 2) >= targetW) {
                s *= 2;
            }
        }
        while ((long) (rawW / s) * (rawH / s) > MAX_DECODE_PIXELS
                || rawH / s > MAX_DECODE_HEIGHT) {
            s *= 2;
        }
        return s;
    }

    // ------------------------------------------------------------------
    // 对外 API
    // ------------------------------------------------------------------

    /** 已探明的原始尺寸（内存记录），无则 null。 */
    public static int[] peekSize(String url) {
        return url == null ? null : SIZE_CACHE.get(diskFileName(url));
    }

    /** 异步探尺寸：命中磁盘/网络后回主线程。尺寸会顺带把原图落盘，后续 load 走磁盘。 */
    public static void loadSize(final Context ctx, final String url,
                                final SizeCallback cb) {
        if (url == null || url.isEmpty()) {
            cb.onSize(url, 0, 0);
            return;
        }
        int[] hit = SIZE_CACHE.get(diskFileName(url));
        if (hit != null) {
            cb.onSize(url, hit[0], hit[1]);
            return;
        }
        POOL.execute(() -> {
            int[] size = probeSize(ctx, url);
            App.onMain(() -> cb.onSize(url, size[0], size[1]));
        });
    }

    /** 异步加载位图（按目标宽度采样解码）：内存 → 磁盘 → 网络，回调回主线程。 */
    public static void load(final Context ctx, final String url, final int targetW,
                            final Callback cb) {
        if (url == null || url.isEmpty()) {
            cb.onFailed(url);
            return;
        }
        String key = url + "|" + targetW;
        Bitmap mem = MemHolder.MEM.get(key);
        if (mem != null) {
            cb.onLoaded(url, mem);
            return;
        }
        POOL.execute(() -> {
            Bitmap bmp = loadBlocking(ctx, url, targetW);
            if (bmp != null) {
                MemHolder.MEM.put(key, bmp);
                App.onMain(() -> cb.onLoaded(url, bmp));
            } else {
                App.onMain(() -> cb.onFailed(url));
            }
        });
    }

    /** 预加载：只保证原图落盘 + 尺寸探明，不解码进内存（不挤占阅读位图）。 */
    public static void prefetch(final Context ctx, final String url) {
        if (url == null || url.isEmpty()) {
            return;
        }
        POOL.execute(() -> probeSize(ctx, url));
    }

    /** 阻塞式落盘（供整本下载线程调用）：原图已在磁盘缓存则直接 true。 */
    public static boolean downloadToCache(Context ctx, String url) {
        if (url == null || url.isEmpty()) {
            return false;
        }
        File f = diskFile(ctx, url);
        if (f != null && f.isFile() && f.length() > 0 && isDecodableFile(f)) {
            return true;
        }
        byte[] data = fetchBytes(url);
        if (data == null || data.length == 0 || !isDecodableBytes(data)) {
            return false;
        }
        return writeDisk(ctx, url, data);
    }

    /** 原图是否已在磁盘缓存。 */
    public static boolean isDiskCached(Context ctx, String url) {
        File f = diskFile(ctx, url);
        return f != null && f.isFile() && f.length() > 0;
    }

    // ------------------------------------------------------------------
    // 内部实现
    // ------------------------------------------------------------------

    private static File diskDir(Context ctx) {
        File dir = new File(ctx.getApplicationContext().getCacheDir(), DIR_NAME);
        if (!dir.isDirectory()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    private static File diskFile(Context ctx, String url) {
        if (ctx == null || url == null) {
            return null;
        }
        if (url.startsWith("file://") || url.startsWith("data:")) {
            return null; // 本地图/内嵌图不落盘
        }
        return new File(diskDir(ctx), diskFileName(url));
    }

    /** 探尺寸：本地图直接量；网络图先确保落盘再量 bounds，并记录尺寸。 */
    private static int[] probeSize(Context ctx, String url) {
        int[] cached = SIZE_CACHE.get(diskFileName(url));
        if (cached != null) {
            return cached;
        }
        int[] size = new int[]{0, 0};
        try {
            byte[] data = readLocalBytes(url);
            if (data == null) {
                File f = diskFile(ctx, url);
                if (f == null || !f.isFile() || f.length() == 0) {
                    byte[] net = fetchBytes(url);
                    if (net != null && net.length > 0) {
                        writeDisk(ctx, url, net);
                    }
                }
                if (f != null && f.isFile()) {
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(f.getAbsolutePath(), bounds);
                    size = new int[]{Math.max(0, bounds.outWidth), Math.max(0, bounds.outHeight)};
                }
            } else {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
                size = new int[]{Math.max(0, bounds.outWidth), Math.max(0, bounds.outHeight)};
            }
        } catch (Exception ignored) {
            // 探不到尺寸不致命：阅读器用默认占位比例，位图到位后再校正高度
        }
        if (size[0] > 0 && size[1] > 0) {
            SIZE_CACHE.put(diskFileName(url), size);
        }
        return size;
    }

    private static boolean isDecodableFile(File f) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), bounds);
            return bounds.outWidth > 0 && bounds.outHeight > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean isDecodableBytes(byte[] data) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            return bounds.outWidth > 0 && bounds.outHeight > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private static Bitmap loadBlocking(Context ctx, String url, int targetW) {
        try {
            byte[] local = readLocalBytes(url);
            if (local != null) {
                return decodeBytes(local, targetW);
            }
            File f = diskFile(ctx, url);
            if (f != null && f.isFile() && f.length() > 0) {
                Bitmap bmp = decodeFile(f.getAbsolutePath(), targetW);
                if (bmp != null) {
                    return bmp;
                }
                // 磁盘文件损坏：删掉重抓
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
            byte[] net = fetchBytes(url);
            if (net == null || net.length == 0) {
                return null;
            }
            if (isDecodableBytes(net)) {
                writeDisk(ctx, url, net);
            }
            return decodeBytes(net, targetW);
        } catch (OutOfMemoryError oom) {
            // 审查 M5：OOM 也收敛为加载失败回调，不抛死线程池任务
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    /** file:// 与 data: URL 的字节读取（不走网络）；普通 URL 返回 null。 */
    private static byte[] readLocalBytes(String url) {
        try {
            if (url.startsWith("file://")) {
                java.nio.file.Path p = java.nio.file.Paths.get(url.substring("file://".length()));
                if (java.nio.file.Files.size(p) > MAX_IMAGE_BYTES) return null;
                return java.nio.file.Files.readAllBytes(p);
            }
            if (url.startsWith("data:")) {
                int comma = url.indexOf(',');
                if (comma > 0 && url.substring(0, comma).contains("base64")) {
                    if (url.length() - comma > MAX_IMAGE_BYTES * 4L / 3 + 1024) return null;
                    return android.util.Base64.decode(url.substring(comma + 1),
                            android.util.Base64.DEFAULT);
                }
            }
        } catch (Exception ignored) {
            // 本地读取失败按未命中处理
        }
        return null;
    }

    private static Bitmap decodeBytes(byte[] data, int targetW) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        if (bounds.outWidth <= 0) {
            return null;
        }
        BitmapFactory.Options opt = new BitmapFactory.Options();
        opt.inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, targetW);
        return BitmapFactory.decodeByteArray(data, 0, data.length, opt);
    }

    private static Bitmap decodeFile(String path, int targetW) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        if (bounds.outWidth <= 0) {
            return null;
        }
        BitmapFactory.Options opt = new BitmapFactory.Options();
        opt.inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, targetW);
        return BitmapFactory.decodeFile(path, opt);
    }

    /** 单图抓取的最大重试次数（v2.3.16，D 包第 2 件）：首发之外再重试 2 次。 */
    static final int MAX_FETCH_RETRIES = 2;

    /**
     * 第 retryIndex 次重试前的退避（毫秒，纯函数可测）：指数退避
     * 500 → 1500，封顶 3000。漫画 CDN 多为瞬时抖动/限流，立即重打
     * 只会连吃 403，隔一下成功率明显更高。
     */
    public static long retryDelayMs(int retryIndex) {
        if (retryIndex <= 0) {
            return 500L;
        }
        if (retryIndex == 1) {
            return 1500L;
        }
        return 3000L;
    }

    /** 网络抓取原图字节：带选项 headers，失败带退避重试（最多 {@link #MAX_FETCH_RETRIES} 次）。 */
    private static byte[] fetchBytes(String rawUrl) {
        byte[] data = fetchBytesOnce(rawUrl);
        for (int i = 0; data == null && i < MAX_FETCH_RETRIES; i++) {
            try {
                Thread.sleep(retryDelayMs(i));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
            data = fetchBytesOnce(rawUrl);
        }
        return data;
    }

    private static byte[] fetchBytesOnce(String rawUrl) {
        CharsetDecider.UrlOptions opt = CharsetDecider.parseUrlOptions(rawUrl);
        String url = opt.url;
        if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) {
            return null;
        }
        HttpURLConnection conn = null;
        InputStream in = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            Http.relaxSsl(conn);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", Http.DEFAULT_UA);
            for (Map.Entry<String, String> e : opt.headers.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    conn.setRequestProperty(e.getKey(), e.getValue());
                }
            }
            if (conn.getResponseCode() / 100 != 2) {
                return null;
            }
            in = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            int total = 0;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > MAX_IMAGE_BYTES) {
                    return null;
                }
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } catch (Exception e) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static boolean writeDisk(Context ctx, String url, byte[] data) {
        File f = diskFile(ctx, url);
        if (f == null) {
            return false;
        }
        // v2.3.19 审查 M4：临时文件 + rename 原子落盘，并发同图/进程被杀
        // 不再留下截断残文件毒化缓存（只判 length>0 的旧口径会误认）
        File tmp = new File(f.getParentFile(),
                f.getName() + ".tmp-" + Thread.currentThread().getId());
        try {
            FileOutputStream fos = new FileOutputStream(tmp);
            try {
                fos.write(data);
                fos.flush();
            } finally {
                fos.close();
            }
            if (!tmp.renameTo(f)) {
                tmp.delete();
                return f.isFile() && f.length() > 0;
            }
            maybeTrim(ctx);
            return true;
        } catch (Exception e) {
            tmp.delete();
            return false;
        }
    }

    /** 磁盘 LRU 修剪（节流 30 秒）：总量超上限时按最后修改时间从最旧删。 */
    private static void maybeTrim(Context ctx) {
        long now = System.currentTimeMillis();
        if (now - lastTrimMs < 30_000L) {
            return;
        }
        lastTrimMs = now;
        try {
            File dir = diskDir(ctx);
            File[] files = dir.listFiles();
            if (files == null || files.length == 0) {
                return;
            }
            long total = 0;
            for (File f : files) {
                total += f.length();
            }
            if (total <= DISK_LIMIT_BYTES) {
                return;
            }
            java.util.Arrays.sort(files, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
            for (File f : files) {
                if (total <= DISK_LIMIT_BYTES) {
                    break;
                }
                long len = f.length();
                if (f.delete()) {
                    total -= len;
                }
            }
        } catch (Exception ignored) {
            // 修剪失败不影响加载
        }
    }
}
