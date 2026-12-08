package com.taotao.reading.source;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.taotao.reading.util.AppContext;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * WebView 兜底抓取（v2.2.8，仿 Legado 的 BackstageWebView 思路）。
 *
 * <p>背景：dm5 系漫画源（酸奶漫画/漫画小屋）在真机上用普通 HTTP 抓取只能
 * 拿到约 30KB 的变体/空壳页（桌面 UA 方案真机仍失败），目录解析为空。
 * 设备上的 WebView 是真 Chromium 内核，TLS 指纹与真实浏览器一致、且能
 * 执行页面 JS，用它重抓同一 URL 往往能拿到完整页。</p>
 *
 * <p>用法：后台线程同步调用 {@link #fetchHtml}，内部切主线程创建不可见
 * WebView 加载页面，{@code onPageFinished} 后延迟约 500ms 用
 * {@code evaluateJavascript} 取 {@code document.documentElement.outerHTML}，
 * 同步等待结果。<b>禁止在主线程调用</b>（会死等自己的 Looper，直接抛
 * IllegalStateException）。失败/超时返回 null（受控失败，不抛业务异常），
 * 由调用方决定回退——调用方原有的异常路径不被本类吞改。</p>
 */
public final class WebViewFetcher {

    /** 默认整体超时（毫秒）：含页面加载与取 HTML。 */
    public static final int DEFAULT_TIMEOUT_MS = 20_000;
    /** v2.2.9 轮询取 HTML 的间隔（毫秒）。 */
    static final long POLL_INTERVAL_MS = 300L;
    /** v2.2.9 轮询最短等待（毫秒）：长度稳定也要至少等这么久才收尾。 */
    static final long POLL_MIN_WAIT_MS = 2_000L;
    /** v2.2.9 轮询最长等待（毫秒）：到点用最后一次取到的 HTML 收尾。 */
    static final long POLL_MAX_WAIT_MS = 15_000L;
    /** 轮询决策：继续等。 */
    static final int POLL_CONTINUE = 0;
    /** 轮询决策：已拿到可用 HTML，收尾。 */
    static final int POLL_STOP = 1;

    private WebViewFetcher() {
    }

    /** 抓取结果：渲染后 HTML + WebView 实际最终 URL（跟随重定向/JS 跳转后）。 */
    public static final class Result {
        public final String html;
        public final String finalUrl;

        Result(String html, String finalUrl) {
            this.html = html;
            this.finalUrl = finalUrl;
        }
    }

    /**
     * 带失败类别的抓取结果（v2.2.9）：{@link #fetchHtml} 失败只回 null，
     * 调用方无从区分「没触发/超时/报错/拿到空页」，取证是盲的。本类把
     * 失败原因类别一并带回：{@code failure} 为 null 表示成功（result
     * 非空）；否则为短码：{@code timeout} / {@code null}（渲染结果为空）
     * / {@code nocontext} / {@code error:<主帧错误码或异常类名>}。
     */
    public static final class Outcome {
        public final Result result;
        public final String failure;

        Outcome(Result result, String failure) {
            this.result = result;
            this.failure = failure;
        }
    }

    /**
     * 渲染后 HTML 是否含目录容器标记（v2.2.9，纯函数 JVM 可测）。
     * 标记取 TOC 页面常见的章节列表容器特征（dm5 系的
     * {@code chapterlistload} / {@code detail-list-select}）；这是
     * 「列表已到达 DOM」的通用启发式，只用于决定轮询是否可提前收尾，
     * 不参与解析本身。
     */
    public static boolean containsTocMarker(String html) {
        if (html == null) {
            return false;
        }
        return html.contains("chapterlistload") || html.contains("detail-list-select");
    }

    /**
     * 轮询收尾决策（v2.2.9，纯函数 JVM 可测）：
     * 出现章节容器标记立即收尾；否则页面长度连续稳定（stableRounds
     * 为相邻两次取样长度相同的累计轮数）且已等满最短等待才收尾；
     * 到最长等待强制收尾。其余继续等。
     */
    static int pollDecision(boolean markerFound, int stableRounds, long elapsedMs) {
        if (markerFound) {
            return POLL_STOP;
        }
        if (elapsedMs >= POLL_MAX_WAIT_MS) {
            return POLL_STOP;
        }
        if (elapsedMs >= POLL_MIN_WAIT_MS && stableRounds >= 2) {
            return POLL_STOP;
        }
        return POLL_CONTINUE;
    }

    /**
     * 同步抓取（后台线程调用）。headers 中的 User-Agent 用作 WebView UA，
     * 其余头（UA 与 Cookie 除外，见内注）经 loadUrl 的附加头传入。
     *
     * @return 成功返回 Result；无 Context、主线程误用之外的任何失败
     *         （超时/主帧错误/空结果/异常）均返回 null，调用方回退原路径
     * @throws IllegalStateException 在主线程调用时（编程错误，不静默）
     */
    public static Result fetchHtml(String url, Map<String, String> headers, int timeoutMs) {
        Outcome o = fetchOutcome(url, headers, timeoutMs);
        return o == null ? null : o.result;
    }

    /**
     * 同步抓取并带回失败类别（v2.2.9）。契约同 {@link #fetchHtml}，
     * 只是失败时不再只给 null：返回的 {@link Outcome} 里 failure 是
     * 短码（见 Outcome 说明），供调用方拼取证摘要。url 为空返回 null。
     */
    public static Outcome fetchOutcome(String url, Map<String, String> headers,
                                       int timeoutMs) {
        if (url == null || url.trim().isEmpty()) {
            return null;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new IllegalStateException(
                    "WebViewFetcher.fetchHtml 禁止在主线程调用（会死等主线程 Looper）");
        }
        Context ctx = AppContext.get();
        if (ctx == null) {
            SourceEngine.log("WebViewFetcher: 无 ApplicationContext，跳过兜底");
            return new Outcome(null, "nocontext");
        }
        final int waitMs = timeoutMs > 0 ? timeoutMs : DEFAULT_TIMEOUT_MS;
        final Map<String, String> hdrs = headers == null
                ? new LinkedHashMap<String, String>() : new LinkedHashMap<>(headers);
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<Result> resultRef = new AtomicReference<>();
        final AtomicReference<String> failureRef = new AtomicReference<>();
        final AtomicReference<WebView> viewRef = new AtomicReference<>();
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                try {
                    startLoad(ctx, url.trim(), hdrs, viewRef, resultRef, failureRef, latch);
                } catch (Throwable t) {
                    SourceEngine.log("WebViewFetcher 创建失败: " + t);
                    failureRef.compareAndSet(null,
                            "error:" + t.getClass().getSimpleName());
                    latch.countDown();
                }
            }
        });
        boolean done = false;
        try {
            done = latch.await(waitMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (!done) {
            SourceEngine.log("WebViewFetcher 超时(" + waitMs + "ms): " + url);
        }
        // 无论成败都回主线程销毁 WebView（WebView 只能在创建线程销毁）
        final WebView wv = viewRef.getAndSet(null);
        if (wv != null) {
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    destroyQuietly(wv);
                }
            });
        }
        Result r = resultRef.get();
        if (done && r != null && r.html != null && !r.html.isEmpty()) {
            return new Outcome(r, null);
        }
        String failure = failureRef.get();
        if (failure == null) {
            failure = done ? "null" : "timeout";
        }
        return new Outcome(null, failure);
    }

    /** 主线程执行：建不可见 WebView 并开始加载。 */
    private static void startLoad(final Context ctx, final String url,
                                  Map<String, String> headers,
                                  final AtomicReference<WebView> viewRef,
                                  final AtomicReference<Result> resultRef,
                                  final AtomicReference<String> failureRef,
                                  final CountDownLatch latch) {
        final WebView wv = new WebView(ctx);
        viewRef.set(wv);
        // 1×1 附着到无窗口容器：部分内核对未 attach 的 WebView 会推迟渲染/JS
        ViewGroup holder = new ViewGroup(ctx) {
            @Override
            protected void onLayout(boolean changed, int l, int t, int r, int b) {
            }
        };
        holder.addView(wv, new ViewGroup.LayoutParams(1, 1));

        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadsImagesAutomatically(false);
        String ua = headerIgnoreCase(headers, "User-Agent");
        if (ua != null && !ua.trim().isEmpty()) {
            s.setUserAgentString(ua.trim());
        }
        // loadUrl 附加头：UA 已走 settings、Cookie 由 WebView 自家 CookieManager
        // 管理（loadUrl 附加 Cookie 头不生效），两者剔除，其余（Referer 等）照传
        Map<String, String> extra = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : headers.entrySet()) {
            String k = e.getKey();
            if (k == null || e.getValue() == null) {
                continue;
            }
            String lk = k.toLowerCase(Locale.ROOT);
            if (lk.equals("user-agent") || lk.equals("cookie")) {
                continue;
            }
            extra.put(k, e.getValue());
        }
        wv.setWebViewClient(new WebViewClient() {
            // v2.2.9：onPageFinished 后改为轮询取 HTML——固定延迟 500ms
            // 对 JS/AJAX 后加载章节列表的页面太短（v2.2.8 真机仍空的
            // 首要嫌疑）。轮询到出现章节容器标记、或长度稳定且等满最短
            // 等待、或到最长等待为止（决策见 pollDecision）。
            private final java.util.concurrent.atomic.AtomicBoolean polling =
                    new java.util.concurrent.atomic.AtomicBoolean(false);
            private final long[] pollStartMs = {0L};
            private final int[] lastLen = {-1};
            private final int[] stableRounds = {0};
            private final String[] lastHtml = {null};
            private final String[] lastUrl = {null};

            @Override
            public void onPageFinished(WebView view, String finishedUrl) {
                if (!polling.compareAndSet(false, true)) {
                    return; // 重定向多次回调只启一轮轮询
                }
                pollStartMs[0] = System.currentTimeMillis();
                lastUrl[0] = finishedUrl;
                schedulePoll(view);
            }

            private void schedulePoll(final WebView view) {
                new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            view.evaluateJavascript(
                                    "document.documentElement.outerHTML",
                                    value -> {
                                        String html = decodeJsString(value);
                                        if (html != null && !html.isEmpty()) {
                                            lastHtml[0] = html;
                                            String fu = view.getUrl();
                                            if (fu != null && !fu.isEmpty()) {
                                                lastUrl[0] = fu;
                                            }
                                            if (html.length() == lastLen[0]) {
                                                stableRounds[0]++;
                                            } else {
                                                lastLen[0] = html.length();
                                                stableRounds[0] = 0;
                                            }
                                        }
                                        long elapsed = System.currentTimeMillis()
                                                - pollStartMs[0];
                                        int decision = pollDecision(
                                                containsTocMarker(lastHtml[0]),
                                                stableRounds[0], elapsed);
                                        if (decision == POLL_STOP) {
                                            if (lastHtml[0] != null) {
                                                resultRef.set(new Result(
                                                        lastHtml[0], lastUrl[0]));
                                            }
                                            latch.countDown();
                                        } else {
                                            schedulePoll(view);
                                        }
                                    });
                        } catch (Throwable t) {
                            SourceEngine.log("WebViewFetcher 取 HTML 失败: " + t);
                            failureRef.compareAndSet(null,
                                    "error:" + t.getClass().getSimpleName());
                            latch.countDown();
                        }
                    }
                }, POLL_INTERVAL_MS);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
                    SourceEngine.log("WebViewFetcher 主帧错误: "
                            + (error == null ? "?" : error.getDescription())
                            + " url=" + request.getUrl());
                    if (!polling.get()) {
                        // 页面还没加载完就主帧失败：直接收尾，别等满超时
                        failureRef.compareAndSet(null, "error:"
                                + (error == null ? "?" : error.getErrorCode()));
                        latch.countDown();
                    }
                }
            }
        });
        wv.loadUrl(url, extra);
    }

    private static void destroyQuietly(WebView wv) {
        try {
            wv.stopLoading();
            wv.setWebViewClient(null);
            if (wv.getParent() instanceof ViewGroup) {
                ((ViewGroup) wv.getParent()).removeView(wv);
            }
            wv.destroy();
        } catch (Throwable ignored) {
            // 销毁失败无后续影响
        }
    }

    private static String headerIgnoreCase(Map<String, String> headers, String name) {
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(name)) {
                return e.getValue();
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // evaluateJavascript 返回值解码（纯函数，JVM 可测）
    // ------------------------------------------------------------------

    /**
     * 解码 {@code evaluateJavascript} 的回调值：它是 JS 结果的 JSON 编码——
     * 字符串结果带外层双引号并经 JSON 转义（{@code \" \\ \/ \n \t \r \b \f
     * \ uXXXX}），JS null/undefined 回调为字符串 {@code "null"}，失败可为
     * null。本函数还原原文；输入为 null、{@code "null"} 或非引号包裹时
     * 分别返回 null / null / 原样返回（容错）。
     */
    public static String decodeJsString(String raw) {
        if (raw == null) {
            return null;
        }
        String t = raw.trim();
        if (t.isEmpty() || t.equals("null")) {
            return null;
        }
        if (t.length() < 2 || t.charAt(0) != '"' || t.charAt(t.length() - 1) != '"') {
            return raw;
        }
        StringBuilder out = new StringBuilder(t.length());
        for (int i = 1; i < t.length() - 1; i++) {
            char c = t.charAt(i);
            if (c != '\\' || i + 1 >= t.length() - 1) {
                out.append(c);
                continue;
            }
            char e = t.charAt(++i);
            switch (e) {
                case '"': out.append('"'); break;
                case '\\': out.append('\\'); break;
                case '/': out.append('/'); break;
                case 'n': out.append('\n'); break;
                case 't': out.append('\t'); break;
                case 'r': out.append('\r'); break;
                case 'b': out.append('\b'); break;
                case 'f': out.append('\f'); break;
                case 'u': {
                    if (i + 4 < t.length()) {
                        try {
                            out.append((char) Integer.parseInt(
                                    t.substring(i + 1, i + 5), 16));
                            i += 4;
                        } catch (NumberFormatException nfe) {
                            out.append('u');
                        }
                    } else {
                        out.append('u');
                    }
                    break;
                }
                default: out.append(e); break;
            }
        }
        return out.toString();
    }
}
