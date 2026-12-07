package com.taotao.reading.data;

import com.taotao.reading.source.SourceHealth;
import com.taotao.reading.util.Http;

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

/**
 * 书源体检执行器（v1.9.0）：对每个已启用书源做一次轻量探测并定状态，
 * 状态判定口径在纯类 {@link SourceHealth}，本类只做网络与并发的薄适配。
 *
 * <p>探测方式（代价最小）：对 bookSourceUrl 发一个 GET，只读响应状态行
 * （{@code getResponseCode}）拿到状态码即断开，不读响应体、不跑搜索链，
 * 单源最多一个请求。任意状态码都算「有响应」（站点活着）；只有网络层
 * 异常（连不上/超时/DNS 失败/协议非法）算无响应。HTTPS 沿用
 * {@link Http#relaxSsl} 的宽松口径，与正文抓取一致，避免杂站证书问题
 * 把活源误判成失效。</p>
 *
 * <p>节制：并发上限 {@link #CONCURRENCY}、单源连接/读取超时
 * {@link #PROBE_TIMEOUT_MS}（6 秒，短于引擎正文请求的 15 秒——体检是
 * 广撒网的可达性检查，慢到 6 秒还不给状态行的源对搜索等同不可用）；
 * 支持取消（取消后未探测的源不产生结果、已探测结果照常返回供落库；
 * v2.0.1 注释纠偏：在途探测不被打断——HttpURLConnection 阻塞读对
 * interrupt 不敏感，check() 会等在途的至多 CONCURRENCY 个探测各自
 * 超时/完成才返回，取消只是不再启动新探测）；
 * 全程在调用方给的后台线程跑，进度经回调逐个上报。</p>
 */
public final class SourceHealthChecker {

    /** 并发上限：4 路并行探测，够快又不至于把源站群打毛。 */
    public static final int CONCURRENCY = 4;
    /** 单源探测超时（连接与读取同一值，毫秒）。 */
    public static final int PROBE_TIMEOUT_MS = 6000;

    /** 进度回调（在探测线程上回调，UI 层自行切主线程）。 */
    public interface Progress {
        void onProgress(int done, int total);
    }

    /** 一条探测结果（url + 状态 + 耗时 + 检查时间）。 */
    public static final class Result {
        public String url;
        public SourceHealth.Status status;
        /** 探测耗时（毫秒）；无响应时为实际耗费时长。 */
        public long elapsedMs;
        public long checkedAt;
    }

    private SourceHealthChecker() {
    }

    /**
     * 探测一批书源（调用方传已启用源的行）。阻塞调用，请在后台线程执行。
     * 取消后返回已完成部分的结果；单个源的任何异常都收敛为该源的失效
     * 结果，绝不抛出、绝不中断整批。
     */
    public static List<Result> check(List<SourceDao.SourceRow> rows,
                                     Progress progress,
                                     AtomicBoolean cancelled) {
        List<Result> out = new ArrayList<Result>();
        if (rows == null || rows.isEmpty()) {
            return out;
        }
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
                    // 单个任务的异常已在 probe 内收敛，这里只兜底等待本身
                }
            }
        } finally {
            pool.shutdownNow();
        }
        out.addAll(sink);
        return out;
    }

    /** 探测单个源：发 GET 只取状态行；异常一律按无响应处理。 */
    static Result probe(String url) {
        Result res = new Result();
        res.url = url;
        res.checkedAt = System.currentTimeMillis();
        long start = System.currentTimeMillis();
        boolean responded = false;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            Http.relaxSsl(conn);
            conn.setConnectTimeout(PROBE_TIMEOUT_MS);
            conn.setReadTimeout(PROBE_TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", Http.DEFAULT_UA);
            // 只取状态行：getResponseCode 读到响应行即返回，不下载响应体
            responded = conn.getResponseCode() > 0;
        } catch (IOException | RuntimeException e) {
            responded = false;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
        res.elapsedMs = Math.max(0L, System.currentTimeMillis() - start);
        res.status = SourceHealth.classify(responded, res.elapsedMs);
        return res;
    }
}
