package com.taotao.wanxiang.data;

import com.taotao.wanxiang.source.SourceHealth;
import com.taotao.wanxiang.util.Http;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public final class SourceHealthChecker {

    public static final int CONCURRENCY = 4;

    public static final int PROBE_TIMEOUT_MS = 6000;

    public interface Progress {
        void onProgress(int done, int total);
    }

    public static final class Result {
        public String url;
        public SourceHealth.Status status;

        public long elapsedMs;
        public long checkedAt;
    }

    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);

    private SourceHealthChecker() {
    }

    static boolean tryAcquire() {
        return RUNNING.compareAndSet(false, true);
    }

    static void release() {
        RUNNING.set(false);
    }

    public static boolean isRunning() {
        return RUNNING.get();
    }

    public static List<Result> check(List<SourceDao.SourceRow> rows,
                                     Progress progress,
                                     AtomicBoolean cancelled) {
        List<Result> out = new ArrayList<Result>();
        if (rows == null || rows.isEmpty()) {
            return out;
        }
        if (!tryAcquire()) {
            return null;
        }
        try {
            return checkLocked(rows, progress, cancelled);
        } finally {
            release();
        }
    }

    private static List<Result> checkLocked(List<SourceDao.SourceRow> rows,
                                            Progress progress,
                                            AtomicBoolean cancelled) {
        List<Result> out = new ArrayList<Result>();
        final List<SourceDao.SourceRow> targets = new ArrayList<SourceDao.SourceRow>();
        for (SourceDao.SourceRow r : rows) {
            if (r != null && r.url != null && !r.url.isEmpty()) {
                targets.add(r);
            }
        }
        final int total = targets.size();
        if (total == 0) {
            return out;
        }
        final List<Result> sink = new ArrayList<Result>();
        final AtomicInteger done = new AtomicInteger(0);
        ExecutorService pool = Executors.newFixedThreadPool(CONCURRENCY, r -> {
            Thread t = new Thread(r, "source-health");
            t.setDaemon(true);
            return t;
        });
        try {
            List<Future<?>> futures = new ArrayList<Future<?>>();
            for (final SourceDao.SourceRow row : targets) {
                futures.add(pool.submit(() -> {
                    if (cancelled != null && cancelled.get()) {
                        return;
                    }
                    Result res = probe(row.url);
                    synchronized (sink) {
                        sink.add(res);
                    }
                    int d = done.incrementAndGet();
                    if (progress != null) {
                        progress.onProgress(d, total);
                    }
                }));
            }
            for (Future<?> f : futures) {
                try {
                    f.get();
                } catch (Exception ignored) {

                }
            }
        } finally {
            pool.shutdownNow();
        }
        out.addAll(sink);
        return out;
    }

    private static int probeAttempt(String url, boolean relaxSsl) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            if (relaxSsl) Http.relaxSsl(conn);
            conn.setConnectTimeout(PROBE_TIMEOUT_MS);
            conn.setReadTimeout(PROBE_TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", Http.DEFAULT_UA);

            return conn.getResponseCode() > 0 ? 1 : 0;
        } catch (javax.net.ssl.SSLException e) {
            return -1;
        } catch (IOException | RuntimeException e) {
            return 0;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    static Result probe(String url) {
        Result res = new Result();
        res.url = url;
        res.checkedAt = System.currentTimeMillis();
        long start = System.currentTimeMillis();
        int attempt = probeAttempt(url, false);
        if (attempt < 0) {
            attempt = probeAttempt(url, true);
        }
        boolean responded = attempt > 0;
        res.elapsedMs = Math.max(0L, System.currentTimeMillis() - start);
        res.status = SourceHealth.classify(responded, res.elapsedMs);
        return res;
    }
}
