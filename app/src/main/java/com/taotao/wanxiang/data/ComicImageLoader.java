package com.taotao.wanxiang.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;

import com.taotao.wanxiang.source.CharsetDecider;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Http;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class ComicImageLoader {

    public interface Callback {
        void onLoaded(String url, Bitmap bitmap);

        void onFailed(String url);
    }

    public interface SizeCallback {

        void onSize(String url, int width, int height);
    }

    static final long DISK_LIMIT_BYTES = 512L * 1024 * 1024;
    static final int MAX_DECODE_PIXELS = 12_000_000;
    static final int MAX_DECODE_HEIGHT = 8192;
    private static final int MAX_IMAGE_BYTES = 32 * 1024 * 1024;
    private static final String DIR_NAME = "comic_images";
    private static final String DOWNLOAD_DIR_NAME = "comic_downloads";

    static final int QUEUE_CAPACITY = 96;
    static final int MAX_WAITERS = 128;

    private static final ThreadPoolExecutor POOL = new ThreadPoolExecutor(
            6, 6, 0L, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<Runnable>(QUEUE_CAPACITY),
            r -> {
                Thread t = new Thread(r, "comic-image");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.AbortPolicy());

    private interface Work<T> { T run(); }
    private interface Done<T> { void onDone(T result); }

    private static final class Waiter<T> {
        final Object owner;
        final Done<T> done;
        Waiter(Object owner, Done<T> done) { this.owner = owner; this.done = done; }
    }

    private static final class Flight<T> {
        final List<Waiter<T>> waiters = new ArrayList<Waiter<T>>();
        Runnable queuedTask;
        boolean started;
    }

    private static final Map<String, Flight<?>> FLIGHTS =
            new ConcurrentHashMap<String, Flight<?>>();
    private static final Set<Object> CANCELLED_OWNERS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<Object, Boolean>()));

    private static final Object[] FETCH_STRIPES = new Object[64];
    static {
        for (int i = 0; i < FETCH_STRIPES.length; i++) FETCH_STRIPES[i] = new Object();
    }

    private static Object fetchLock(String url) {
        return FETCH_STRIPES[(diskFileName(url).hashCode() & 0x7fffffff) % FETCH_STRIPES.length];
    }

    @SuppressWarnings("unchecked")
    private static <T> void submitCoalesced(final String key, final Object owner,
                                            final Work<T> work, Done<T> done,
                                            final T failureValue) {
        final Flight<T> flight;
        boolean leader;
        boolean overflow = false;
        synchronized (FLIGHTS) {
            Flight<?> existing = FLIGHTS.get(key);
            if (existing != null) {
                flight = (Flight<T>) existing;
                if (flight.waiters.size() < MAX_WAITERS) {
                    flight.waiters.add(new Waiter<T>(owner, done));
                } else {
                    overflow = true;
                }
                leader = false;
            } else {
                flight = new Flight<T>();
                flight.waiters.add(new Waiter<T>(owner, done));
                FLIGHTS.put(key, flight);
                leader = true;
            }
        }
        if (!leader) {
            if (overflow && done != null
                    && (owner == null
                            || !CANCELLED_OWNERS.contains(owner))) {
                done.onDone(failureValue);
            }
            return;
        }
        Runnable task = new Runnable() {
            @Override public void run() {
                synchronized (FLIGHTS) { flight.started = true; }
                T result;
                try {
                    result = work.run();
                } catch (Throwable e) {
                    result = failureValue;
                }
                List<Waiter<T>> waiters;
                synchronized (FLIGHTS) {
                    FLIGHTS.remove(key, flight);
                    waiters = new ArrayList<Waiter<T>>(flight.waiters);
                }
                for (Waiter<T> w : waiters) {
                    if (w.owner != null && CANCELLED_OWNERS.contains(w.owner)) continue;
                    if (w.done != null) w.done.onDone(result);
                }
            }
        };
        synchronized (FLIGHTS) { flight.queuedTask = task; }
        try {
            POOL.execute(task);
        } catch (RejectedExecutionException rejected) {
            List<Waiter<T>> waiters;
            synchronized (FLIGHTS) {
                FLIGHTS.remove(key, flight);
                waiters = new ArrayList<Waiter<T>>(flight.waiters);
            }
            for (Waiter<T> w : waiters) {
                if (w.owner != null && CANCELLED_OWNERS.contains(w.owner)) continue;
                if (w.done != null) w.done.onDone(failureValue);
            }
        }
    }

    public static void cancelOwner(Object owner) {
        if (owner == null) return;
        CANCELLED_OWNERS.add(owner);
        synchronized (FLIGHTS) {
            java.util.Iterator<Map.Entry<String, Flight<?>>> it =
                    FLIGHTS.entrySet().iterator();
            while (it.hasNext()) {
                Flight<?> f = it.next().getValue();
                boolean hasLiveWaiter = false;
                for (Waiter<?> w : f.waiters) {
                    if (w.owner != owner) { hasLiveWaiter = true; break; }
                }
                if (!hasLiveWaiter && !f.started && f.queuedTask != null) {
                    if (POOL.remove(f.queuedTask)) {
                        it.remove();
                    }
                }
            }
        }
    }

    static String storageDirName(boolean downloaded) {
        return downloaded ? DOWNLOAD_DIR_NAME : DIR_NAME;
    }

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

    public static int[] peekSize(String url) {
        return url == null ? null : SIZE_CACHE.get(diskFileName(url));
    }

    public static void loadSize(final Context ctx, final String url,
                                final SizeCallback cb) {
        loadSize(ctx, url, null, cb);
    }

    public static void loadSize(final Context ctx, final String url, Object owner,
                                final SizeCallback cb) {
        if (cb == null) return;
        if (url == null || url.isEmpty()) {
            cb.onSize(url, 0, 0);
            return;
        }
        int[] hit = SIZE_CACHE.get(diskFileName(url));
        if (hit != null) {
            cb.onSize(url, hit[0], hit[1]);
            return;
        }
        submitCoalesced("probe|" + diskFileName(url), owner,
                () -> probeSize(ctx, url),
                size -> App.onMain(() -> cb.onSize(url, size[0], size[1])),
                new int[]{0, 0});
    }

    public static void load(final Context ctx, final String url, final int targetW,
                            final Callback cb) {
        load(ctx, url, targetW, null, cb);
    }

    public static void load(final Context ctx, final String url, final int targetW,
                            Object owner, final Callback cb) {
        if (cb == null) return;
        if (url == null || url.isEmpty()) {
            cb.onFailed(url);
            return;
        }
        final String key = url + "|" + targetW;
        Bitmap mem = MemHolder.MEM.get(key);
        if (mem != null) {
            cb.onLoaded(url, mem);
            return;
        }
        submitCoalesced("load|" + diskFileName(url) + "|" + targetW, owner,
                () -> {
                    Bitmap bmp = loadBlocking(ctx, url, targetW);
                    if (bmp != null) MemHolder.MEM.put(key, bmp);
                    return bmp;
                },
                bmp -> App.onMain(() -> {
                    if (bmp != null) cb.onLoaded(url, bmp);
                    else cb.onFailed(url);
                }),
                null);
    }

    public static void prefetch(final Context ctx, final String url) {
        prefetch(ctx, url, null);
    }

    public static void prefetch(final Context ctx, final String url, Object owner) {
        if (url == null || url.isEmpty()) {
            return;
        }
        submitCoalesced("probe|" + diskFileName(url), owner,
                () -> probeSize(ctx, url), null, new int[]{0, 0});
    }

    public static boolean downloadToCache(Context ctx, String url) {
        if (url == null || url.isEmpty()) {
            return false;
        }
        synchronized (fetchLock(url)) {
            File downloaded = diskFileIn(ctx, url, true);
            if (downloaded != null && downloaded.isFile() && downloaded.length() > 0
                    && isDecodableFile(downloaded)) {
                return true;
            }
            File existing = resolveExisting(ctx, url);
            if (existing != null && existing.isFile() && existing.length() > 0
                    && isDecodableFile(existing)) {
                return moveInto(existing, downloaded);
            }
            byte[] data = fetchBytes(url);
            if (data == null || data.length == 0 || !isDecodableBytes(data)) {
                return false;
            }
            return writeDisk(ctx, url, data, true);
        }
    }

    public static boolean isDiskCached(Context ctx, String url) {
        File f = resolveExisting(ctx, url);
        return f != null && f.isFile() && f.length() > 0;
    }

    private static File diskDir(Context ctx, boolean downloaded) {
        File dir = new File(ctx.getApplicationContext().getFilesDir(),
                storageDirName(downloaded));
        if (!dir.isDirectory()) {

            dir.mkdirs();
        }
        return dir;
    }

    private static File legacyDir(Context ctx) {
        return new File(ctx.getApplicationContext().getCacheDir(), DIR_NAME);
    }

    private static File diskFileIn(Context ctx, String url, boolean downloaded) {
        if (ctx == null || url == null) {
            return null;
        }
        if (url.startsWith("file://") || url.startsWith("data:")) {
            return null;
        }
        return new File(diskDir(ctx, downloaded), diskFileName(url));
    }

    private static File resolveExisting(Context ctx, String url) {
        if (ctx == null || url == null
                || url.startsWith("file://") || url.startsWith("data:")) {
            return null;
        }
        File downloaded = diskFileIn(ctx, url, true);
        if (downloaded != null && downloaded.isFile() && downloaded.length() > 0) {
            return downloaded;
        }
        File cached = diskFileIn(ctx, url, false);
        if (cached != null && cached.isFile() && cached.length() > 0) {
            return cached;
        }
        File legacy = new File(legacyDir(ctx), diskFileName(url));
        if (legacy.isFile() && legacy.length() > 0) {
            if (cached != null && moveInto(legacy, cached)) {
                return cached;
            }
            return legacy;
        }
        return cached;
    }

    private static boolean moveInto(File src, File dst) {
        if (src == null || dst == null) return false;
        if (dst.isFile() && dst.length() > 0) return true;
        try {
            File parent = dst.getParentFile();
            if (parent != null && !parent.isDirectory()) {

                parent.mkdirs();
            }
            if (src.renameTo(dst)) return true;
            java.nio.file.Files.copy(src.toPath(), dst.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);

            src.delete();
            return dst.isFile() && dst.length() > 0;
        } catch (Exception e) {
            return dst.isFile() && dst.length() > 0;
        }
    }

    private static int[] probeSize(Context ctx, String url) {
        int[] cached = SIZE_CACHE.get(diskFileName(url));
        if (cached != null) {
            return cached;
        }
        int[] size = new int[]{0, 0};
        try {
            byte[] data = readLocalBytes(url);
            if (data == null) {
                File f = resolveExisting(ctx, url);
                if (f == null || !f.isFile() || f.length() == 0) {

                    synchronized (fetchLock(url)) {
                        f = resolveExisting(ctx, url);
                        if (f == null || !f.isFile() || f.length() == 0) {
                            byte[] net = fetchBytes(url);
                            if (net != null && net.length > 0) {
                                writeDisk(ctx, url, net, false);
                            }
                            f = resolveExisting(ctx, url);
                        }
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
            File f = resolveExisting(ctx, url);
            if (f != null && f.isFile() && f.length() > 0) {
                Bitmap bmp = decodeFile(f.getAbsolutePath(), targetW);
                if (bmp != null) {
                    return bmp;
                }

                f.delete();
            }

            synchronized (fetchLock(url)) {
                File again = resolveExisting(ctx, url);
                if (again != null && again.isFile() && again.length() > 0) {
                    Bitmap bmp = decodeFile(again.getAbsolutePath(), targetW);
                    if (bmp != null) return bmp;

                    again.delete();
                }
                byte[] net = fetchBytes(url);
                if (net == null || net.length == 0) {
                    return null;
                }
                if (isDecodableBytes(net)) {
                    writeDisk(ctx, url, net, false);
                }
                return decodeBytes(net, targetW);
            }
        } catch (OutOfMemoryError oom) {

            return null;
        } catch (Exception e) {
            return null;
        }
    }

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

    static final int MAX_FETCH_RETRIES = 2;

    public static long retryDelayMs(int retryIndex) {
        if (retryIndex <= 0) {
            return 500L;
        }
        if (retryIndex == 1) {
            return 1500L;
        }
        return 3000L;
    }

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
        try {
            return fetchBytesAttempt(url, opt, false);
        } catch (javax.net.ssl.SSLException e) {
            try {
                return fetchBytesAttempt(url, opt, true);
            } catch (Exception e2) {
                return null;
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] fetchBytesAttempt(String url, CharsetDecider.UrlOptions opt,
                                            boolean relaxSsl) throws Exception {
        String curUrl = url;
        java.util.Map<String, String> curHeaders =
                new java.util.LinkedHashMap<String, String>(opt.headers);
        for (int hop = 0; ; hop++) {
            com.taotao.wanxiang.util.SsrfGuard.checkUrl(curUrl);
            HttpURLConnection conn = null;
            InputStream in = null;
            try {
                conn = (HttpURLConnection) new URL(Http.encodeUrlForRequest(curUrl))
                        .openConnection();
                if (relaxSsl) Http.relaxSsl(conn);
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(15000);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestProperty("User-Agent", Http.DEFAULT_UA);
                for (Map.Entry<String, String> e : curHeaders.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        conn.setRequestProperty(e.getKey(), e.getValue());
                    }
                }
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303
                        || code == 307 || code == 308) {
                    String location = conn.getHeaderField("Location");
                    if (location == null || location.trim().isEmpty() || hop >= 5) {
                        return null;
                    }
                    String nextUrl = new URL(new URL(curUrl), location.trim())
                            .toExternalForm();
                    if (!nextUrl.startsWith("http://")
                            && !nextUrl.startsWith("https://")) {
                        return null;
                    }
                    if (!Http.sameOrigin(curUrl, nextUrl)) {
                        curHeaders.keySet().removeIf(Http::isCredentialHeader);
                    }
                    curUrl = nextUrl;
                    continue;
                }
                if (code / 100 != 2) {
                    return null;
                }
            in = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            int total = 0;
            long fetchDeadlineMs = System.currentTimeMillis() + 60_000L;
            while ((n = in.read(buf)) != -1) {
                if (System.currentTimeMillis() > fetchDeadlineMs) {
                    return null;
                }
                total += n;
                if (total > MAX_IMAGE_BYTES) {
                    return null;
                }
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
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
    }

    private static boolean writeDisk(Context ctx, String url, byte[] data, boolean downloaded) {
        File f = diskFileIn(ctx, url, downloaded);
        if (f == null) {
            return false;
        }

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
            if (!downloaded) maybeTrim(ctx);
            return true;
        } catch (Exception e) {
            tmp.delete();
            return false;
        }
    }

    private static void maybeTrim(Context ctx) {
        long now = System.currentTimeMillis();
        if (now - lastTrimMs < 30_000L) {
            return;
        }
        lastTrimMs = now;
        try {
            File dir = diskDir(ctx, false);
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

        }
    }
}
