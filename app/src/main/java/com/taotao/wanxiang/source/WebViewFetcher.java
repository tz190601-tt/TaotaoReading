package com.taotao.wanxiang.source;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.net.http.SslError;
import android.webkit.CookieManager;
import android.webkit.SslErrorHandler;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.taotao.wanxiang.util.AppContext;
import com.taotao.wanxiang.util.RegexGuard;
import com.taotao.wanxiang.util.SourceCookies;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

public final class WebViewFetcher {

    public static final int DEFAULT_TIMEOUT_MS = 20_000;

    static final long POLL_INTERVAL_MS = 300L;

    static final long POLL_MIN_WAIT_MS = 2_000L;

    static final long POLL_MAX_WAIT_MS = 15_000L;

    static final int POLL_CONTINUE = 0;

    static final int POLL_STOP = 1;

    private WebViewFetcher() {
    }

    public static final class Result {
        public final String html;
        public final String finalUrl;

        Result(String html, String finalUrl) {
            this.html = html;
            this.finalUrl = finalUrl;
        }
    }

    public static final class Outcome {
        public final Result result;
        public final String failure;

        public final int httpCode;

        Outcome(Result result, String failure) {
            this(result, failure, 0);
        }

        Outcome(Result result, String failure, int httpCode) {
            this.result = result;
            this.failure = failure;
            this.httpCode = httpCode;
        }
    }

    static String httpFailureCode(int httpCode) {
        return httpCode >= 400 ? "http:" + httpCode : null;
    }

    public static boolean containsTocMarker(String html) {
        if (html == null) {
            return false;
        }
        return html.contains("chapterlistload") || html.contains("detail-list-select");
    }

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

    public static Result fetchHtml(String url, Map<String, String> headers, int timeoutMs) {
        Outcome o = fetchOutcome(url, headers, timeoutMs);
        return o == null ? null : o.result;
    }

    public static Outcome fetchOutcome(String url, Map<String, String> headers,
                                       int timeoutMs) {
        return fetchOutcome(url, headers, timeoutMs, null);
    }

    static boolean isHttpUrl(String url) {
        if (url == null) return false;
        String u = url.trim().toLowerCase(java.util.Locale.ROOT);
        return u.startsWith("http://") || u.startsWith("https://");
    }

    static boolean pageCertificateFailed(String failed, String current, String initial) {
        return failed == null || failed.isEmpty()
                || com.taotao.wanxiang.util.Http.sameOrigin(failed, current)
                || com.taotao.wanxiang.util.Http.sameOrigin(failed, initial);
    }

    private static final Object COOKIE_SESSION_LOCK = new Object();

    public static Outcome fetchOutcome(String url, Map<String, String> headers,
                                       int timeoutMs, String sourceKey) {
        if (url == null || url.trim().isEmpty()) return null;
        synchronized (COOKIE_SESSION_LOCK) {
            if (LoginGate.shouldRefuse(url)) return new Outcome(null, "loginbusy");
            boolean skipClear = LoginGate.shouldSkipGlobalClear();
            if (!skipClear && !clearWebViewCookies()) return new Outcome(null, "cookiefail");
            try {
                return fetchOutcomeLocked(url, headers, timeoutMs, sourceKey);
            } finally {
                if (!skipClear) clearWebViewCookies();
            }
        }
    }

    private static Outcome fetchOutcomeLocked(String url, Map<String, String> headers,
                                              int timeoutMs, String sourceKey) {
        if (url == null || url.trim().isEmpty()) {
            return null;
        }
        if (!isHttpUrl(url)) {
            return new Outcome(null, "scheme");
        }
        try {
            com.taotao.wanxiang.util.SsrfGuard.checkUrl(url.trim());
        } catch (Exception e) {
            return new Outcome(null, "ssrf");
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
        final java.util.concurrent.atomic.AtomicInteger httpCodeRef =
                new java.util.concurrent.atomic.AtomicInteger(0);
        final AtomicReference<WebView> viewRef = new AtomicReference<>();

        final java.util.concurrent.atomic.AtomicBoolean cancelled =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final String sKey = sourceKey;
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                try {
                    startLoad(ctx, url.trim(), hdrs, viewRef, resultRef, failureRef,
                            latch, sKey, cancelled, httpCodeRef);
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
            cancelled.set(true);
            SourceEngine.log("WebViewFetcher 超时(" + waitMs + "ms): " + url);
        }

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

            harvestCookies(sourceKey, url, r.finalUrl);

            return new Outcome(r, null, httpCodeRef.get());
        }
        String failure = failureRef.get();
        if (failure == null) {
            failure = httpFailureCode(httpCodeRef.get());
        }
        if (failure == null) {
            failure = done ? "null" : "timeout";
        }
        return new Outcome(null, failure, httpCodeRef.get());
    }

    private static void startLoad(final Context ctx, final String url,
                                  Map<String, String> headers,
                                  final AtomicReference<WebView> viewRef,
                                  final AtomicReference<Result> resultRef,
                                  final AtomicReference<String> failureRef,
                                  final CountDownLatch latch,
                                  final String sourceKey,
                                  final java.util.concurrent.atomic.AtomicBoolean cancelled,
                                  final java.util.concurrent.atomic.AtomicInteger httpCodeRef) {
        if (cancelled.get()) {
            latch.countDown();
            return;
        }
        final WebView wv = new WebView(ctx);
        viewRef.set(wv);
        if (cancelled.get()) {
            if (viewRef.compareAndSet(wv, null)) destroyQuietly(wv);
            latch.countDown();
            return;
        }

        ViewGroup holder = new ViewGroup(ctx) {
            @Override
            protected void onLayout(boolean changed, int l, int t, int r, int b) {
            }
        };
        holder.addView(wv, new ViewGroup.LayoutParams(1, 1));

        WebSettings s = wv.getSettings();
        com.taotao.wanxiang.util.SourceWebSettings.configure(s);
        s.setLoadsImagesAutomatically(false);
        String ua = headerIgnoreCase(headers, "User-Agent");
        if (ua != null && !ua.trim().isEmpty()) {
            s.setUserAgentString(ua.trim());
        }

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

        seedCookies(sourceKey, url);
        wv.setWebViewClient(new WebViewClient() {

            private final java.util.concurrent.atomic.AtomicBoolean polling =
                    new java.util.concurrent.atomic.AtomicBoolean(false);
            private final long[] pollStartMs = {0L};
            private final int[] lastLen = {-1};
            private final int[] stableRounds = {0};
            private final String[] lastHtml = {null};
            private final String[] lastUrl = {null};

            @Override
            public boolean shouldOverrideUrlLoading(WebView view,
                                                    WebResourceRequest request) {

                return request == null || request.getUrl() == null
                        || !isHttpUrl(request.getUrl().toString());
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler,
                                           SslError error) {
                handler.cancel();
                if (pageCertificateFailed(error == null ? null : error.getUrl(), view.getUrl(), url)) {
                    cancelled.set(true);
                    failureRef.set("error:" + ERROR_FAILED_SSL_HANDSHAKE);
                    latch.countDown();
                }
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                            WebResourceResponse errorResponse) {
                if (request != null && request.isForMainFrame()
                        && errorResponse != null) {
                    httpCodeRef.set(errorResponse.getStatusCode());
                }
            }

            @Override
            public void onPageFinished(WebView view, String finishedUrl) {
                if (cancelled.get()) return;
                if (!polling.compareAndSet(false, true)) {
                    return;
                }
                pollStartMs[0] = System.currentTimeMillis();
                lastUrl[0] = finishedUrl;
                schedulePoll(view);
            }

            private void schedulePoll(final WebView view) {
                new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (cancelled.get()) return;
                        try {
                            view.evaluateJavascript(
                                    "document.documentElement.outerHTML",
                                    value -> {
                                        if (cancelled.get()) return;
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
                                                resultRef.compareAndSet(null,
                                                        new Result(lastHtml[0], lastUrl[0]));
                                            }
                                            cancelled.set(true);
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
                    if (!polling.get() || (error != null && error.getErrorCode() == ERROR_FAILED_SSL_HANDSHAKE)) {
                        cancelled.set(true);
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

        }
    }

    private static boolean clearWebViewCookies() {
        final CountDownLatch cleared = new CountDownLatch(1);
        final java.util.concurrent.atomic.AtomicBoolean ok =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        try {
            new Handler(Looper.getMainLooper()).post(() -> {
                try {
                    CookieManager cm = CookieManager.getInstance();
                    cm.removeAllCookies(removed -> {
                        try {
                            cm.flush();
                            ok.set(!cm.hasCookies());
                        } catch (RuntimeException ignored) {
                            ok.set(false);
                        } finally {
                            cleared.countDown();
                        }
                    });
                } catch (Throwable t) {
                    cleared.countDown();
                }
            });
            return cleared.await(3, TimeUnit.SECONDS) && ok.get();
        } catch (Throwable t) {
            return false;
        } finally {
            if (Thread.interrupted()) Thread.currentThread().interrupt();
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

    static void seedCookies(String sourceKey, String url) {
        if (sourceKey == null || sourceKey.isEmpty() || url == null || url.isEmpty()) {
            return;
        }
        try {
            String header = SourceCookies.headerFor(sourceKey, url);
            if (header == null || header.isEmpty()) {
                return;
            }
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            for (String part : header.split(";")) {
                String p = part == null ? "" : part.trim();
                if (!p.isEmpty()) {
                    cm.setCookie(url, p);
                }
            }
        } catch (Throwable ignored) {

        }
    }

    static void harvestCookies(String sourceKey, String... urls) {
        if (sourceKey == null || sourceKey.isEmpty() || urls == null) {
            return;
        }
        try {
            CookieManager cm = CookieManager.getInstance();
            for (String u : urls) {
                if (u == null || u.isEmpty()) {
                    continue;
                }
                String c = cm.getCookie(u);
                if (c != null && !c.isEmpty()) {
                    if (SourceCookies.isRelatedHost(sourceKey, u)) {
                        SourceCookies.absorbCookieHeader(sourceKey, c, u);
                    }
                }
            }
        } catch (Throwable ignored) {

        }
    }

    public static final int WV_MODE_JS = 0;

    public static final int WV_MODE_SOURCE = 1;

    public static final int WV_MODE_CAPTURE = 2;

    public static final class JsOutcome {
        public final String value;
        public final String finalUrl;
        public final String failure;

        public final int httpCode;

        JsOutcome(String value, String finalUrl, String failure) {
            this(value, finalUrl, failure, 0);
        }

        JsOutcome(String value, String finalUrl, String failure, int httpCode) {
            this.value = value;
            this.finalUrl = finalUrl;
            this.failure = failure;
            this.httpCode = httpCode;
        }
    }

    static Pattern compileCapture(String regex) {
        if (regex == null || regex.isEmpty()) {
            return null;
        }

        return RegexGuard.compileBounded(regex, 0);
    }

    static boolean captureMatches(Pattern pattern, String url) {
        if (pattern == null || url == null) {
            return false;
        }
        String u = url.length() > 8192 ? url.substring(0, 8192) : url;
        try {
            return RegexGuard.matcher(pattern, u, 50L).find();
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static JsOutcome runInWebView(final String html, final String url,
                                         Map<String, String> headers, final String js,
                                         String captureRegex, final int mode,
                                         int timeoutMs, final String sourceKey) {
        synchronized (COOKIE_SESSION_LOCK) {
            if (url != null && LoginGate.shouldRefuse(url)) {
                return new JsOutcome(null, null, "loginbusy");
            }
            boolean skipClear = LoginGate.shouldSkipGlobalClear();
            if (!skipClear && !clearWebViewCookies()) return new JsOutcome(null, null, "cookiefail");
            try {
                return runInWebViewLocked(html, url, headers, js, captureRegex, mode,
                        timeoutMs, sourceKey);
            } finally {
                if (!skipClear) clearWebViewCookies();
            }
        }
    }

    private static JsOutcome runInWebViewLocked(final String html, final String url,
                                         Map<String, String> headers, final String js,
                                         String captureRegex, final int mode,
                                         int timeoutMs, final String sourceKey) {
        boolean hasHtml = html != null && !html.isEmpty();
        boolean hasUrl = url != null && !url.trim().isEmpty();
        if (!hasHtml && !hasUrl) {
            return new JsOutcome(null, null, "empty");
        }
        if (hasUrl && !isHttpUrl(url)) {
            return new JsOutcome(null, null, "scheme");
        }
        if (hasUrl) {
            try {
                com.taotao.wanxiang.util.SsrfGuard.checkUrl(url.trim());
            } catch (Exception e) {
                return new JsOutcome(null, null, "ssrf");
            }
        }
        final Pattern pattern = compileCapture(captureRegex);
        if (captureRegex != null && !captureRegex.isEmpty() && pattern == null) {
            return new JsOutcome(null, null, "badregex");
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new IllegalStateException(
                    "WebViewFetcher.runInWebView 禁止在主线程调用");
        }
        Context ctx = AppContext.get();
        if (ctx == null) {
            return new JsOutcome(null, null, "nocontext");
        }
        final int waitMs = timeoutMs > 0 ? timeoutMs : DEFAULT_TIMEOUT_MS;
        final Map<String, String> hdrs = headers == null
                ? new LinkedHashMap<String, String>() : new LinkedHashMap<>(headers);
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<JsOutcome> resultRef = new AtomicReference<>();
        final java.util.concurrent.atomic.AtomicInteger httpCodeRef =
                new java.util.concurrent.atomic.AtomicInteger(0);
        final AtomicReference<WebView> viewRef = new AtomicReference<>();
        final java.util.concurrent.atomic.AtomicBoolean cancelled =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final String loadUrl = hasUrl ? url.trim() : "about:blank";
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                try {
                    startBridgeLoad(ctx, html, loadUrl, hdrs, js, pattern, mode,
                            sourceKey, viewRef, resultRef, latch, cancelled, httpCodeRef);
                } catch (Throwable t) {
                    SourceEngine.log("WebViewFetcher 桥创建失败: " + t);
                    resultRef.compareAndSet(null, new JsOutcome(null, null,
                            "error:" + t.getClass().getSimpleName()));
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
        if (!done) cancelled.set(true);
        final WebView wv = viewRef.getAndSet(null);
        if (wv != null) {
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    destroyQuietly(wv);
                }
            });
        }
        JsOutcome o = resultRef.get();
        if (!done || o == null) {
            return new JsOutcome(null, null, done ? "null" : "timeout");
        }
        if (o.failure == null) {

            harvestCookies(sourceKey, loadUrl, o.finalUrl);
        }
        return o;
    }

    private static void startBridgeLoad(final Context ctx, final String html,
                                        final String url, Map<String, String> headers,
                                        final String js, final Pattern pattern,
                                        final int mode, final String sourceKey,
                                        final AtomicReference<WebView> viewRef,
                                        final AtomicReference<JsOutcome> resultRef,
                                        final CountDownLatch latch,
                                        final java.util.concurrent.atomic.AtomicBoolean cancelled,
                                        final java.util.concurrent.atomic.AtomicInteger httpCodeRef) {
        if (cancelled.get()) {
            latch.countDown();
            return;
        }
        final WebView wv = new WebView(ctx);
        viewRef.set(wv);
        if (cancelled.get()) {
            if (viewRef.compareAndSet(wv, null)) destroyQuietly(wv);
            latch.countDown();
            return;
        }
        ViewGroup holder = new ViewGroup(ctx) {
            @Override
            protected void onLayout(boolean changed, int l, int t, int r, int b) {
            }
        };
        holder.addView(wv, new ViewGroup.LayoutParams(1, 1));
        WebSettings s = wv.getSettings();
        com.taotao.wanxiang.util.SourceWebSettings.configure(s);
        s.setLoadsImagesAutomatically(false);
        String ua = headerIgnoreCase(headers, "User-Agent");
        if (ua != null && !ua.trim().isEmpty()) {
            s.setUserAgentString(ua.trim());
        }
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
        seedCookies(sourceKey, url);
        final AtomicReference<String> captured = new AtomicReference<>();
        wv.setWebViewClient(new WebViewClient() {
            private final java.util.concurrent.atomic.AtomicBoolean polling =
                    new java.util.concurrent.atomic.AtomicBoolean(false);
            private final long[] pollStartMs = {0L};
            private final int[] lastLen = {-1};
            private final int[] stableRounds = {0};
            private final String[] lastHtml = {null};
            private final String[] lastUrl = {null};

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view,
                                                              WebResourceRequest request) {
                if (pattern != null && request != null && request.getUrl() != null) {
                    String u = request.getUrl().toString();
                    if (captured.get() == null && captureMatches(pattern, u)) {
                        captured.set(u);
                    }
                }
                return null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view,
                                                    WebResourceRequest request) {

                return request == null || request.getUrl() == null
                        || !isHttpUrl(request.getUrl().toString());
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler,
                                           SslError error) {
                handler.cancel();
                if (pageCertificateFailed(error == null ? null : error.getUrl(), view.getUrl(), url)) {
                    cancelled.set(true);
                    resultRef.compareAndSet(null, new JsOutcome(null, null,
                            "error:" + ERROR_FAILED_SSL_HANDSHAKE));
                    latch.countDown();
                }
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                            WebResourceResponse errorResponse) {
                if (request != null && request.isForMainFrame()
                        && errorResponse != null) {
                    httpCodeRef.set(errorResponse.getStatusCode());
                }
            }

            @Override
            public void onPageFinished(WebView view, String finishedUrl) {
                if (cancelled.get()) return;
                if (!polling.compareAndSet(false, true)) {
                    return;
                }
                pollStartMs[0] = System.currentTimeMillis();
                lastUrl[0] = finishedUrl;
                schedulePoll(view);
            }

            private void schedulePoll(final WebView view) {
                new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (cancelled.get()) return;
                        try {
                            view.evaluateJavascript(
                                    "document.documentElement.outerHTML",
                                    value -> {
                                        if (cancelled.get()) return;
                                        String h = decodeJsString(value);
                                        if (h != null && !h.isEmpty()) {
                                            lastHtml[0] = h;
                                            String fu = view.getUrl();
                                            if (fu != null && !fu.isEmpty()) {
                                                lastUrl[0] = fu;
                                            }
                                            if (h.length() == lastLen[0]) {
                                                stableRounds[0]++;
                                            } else {
                                                lastLen[0] = h.length();
                                                stableRounds[0] = 0;
                                            }
                                        }
                                        long elapsed = System.currentTimeMillis()
                                                - pollStartMs[0];
                                        boolean capturedDone = mode == WV_MODE_CAPTURE
                                                && captured.get() != null;
                                        int decision = capturedDone ? POLL_STOP
                                                : pollDecision(false, stableRounds[0], elapsed);
                                        if (decision == POLL_STOP) {
                                            finish(view);
                                        } else {
                                            schedulePoll(view);
                                        }
                                    });
                        } catch (Throwable t) {
                            resultRef.compareAndSet(null, new JsOutcome(null, null,
                                    "error:" + t.getClass().getSimpleName()));
                            latch.countDown();
                        }
                    }
                }, POLL_INTERVAL_MS);
            }

            private void finish(final WebView view) {
                if (mode == WV_MODE_CAPTURE) {
                    String cap = captured.get();
                    resultRef.compareAndSet(null, new JsOutcome(cap, lastUrl[0],
                            cap == null ? httpFailureCode(httpCodeRef.get()) : null,
                            httpCodeRef.get()));
                    latch.countDown();
                    return;
                }
                if (mode == WV_MODE_SOURCE) {
                    String v = captured.get() != null ? captured.get() : lastHtml[0];
                    resultRef.compareAndSet(null, new JsOutcome(v, lastUrl[0],
                            v == null || v.isEmpty()
                                    ? httpFailureCode(httpCodeRef.get()) : null,
                            httpCodeRef.get()));
                    latch.countDown();
                    return;
                }

                if (js == null || js.isEmpty()) {
                    resultRef.compareAndSet(null, new JsOutcome(
                            lastHtml[0], lastUrl[0], null));
                    latch.countDown();
                    return;
                }
                try {
                    view.evaluateJavascript(js, value -> {
                        resultRef.compareAndSet(null, new JsOutcome(
                                decodeJsString(value), lastUrl[0], null));
                        latch.countDown();
                    });
                } catch (Throwable t) {
                    resultRef.compareAndSet(null, new JsOutcome(null, null,
                            "error:" + t.getClass().getSimpleName()));
                    latch.countDown();
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request != null && request.isForMainFrame()
                        && (!polling.get() || (error != null && error.getErrorCode() == ERROR_FAILED_SSL_HANDSHAKE))) {
                    cancelled.set(true);
                    resultRef.compareAndSet(null, new JsOutcome(null, null,
                            "error:" + (error == null ? "?" : error.getErrorCode())));
                    latch.countDown();
                }
            }
        });
        if (html != null && !html.isEmpty()) {
            wv.loadDataWithBaseURL(url, html, "text/html", "UTF-8", null);
        } else {
            wv.loadUrl(url, extra);
        }
    }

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

    public static final class SniffResult {
        public final String mediaUrl;
        public final String pageUrl;

        public SniffResult(String mediaUrl, String pageUrl) {
            this.mediaUrl = mediaUrl;
            this.pageUrl = pageUrl;
        }
    }

    public static SniffResult sniffVideoUrl(String pageUrl, Map<String, String> headers,
                                            int timeoutMs) {
        if (pageUrl == null || pageUrl.trim().isEmpty()) {
            return null;
        }
        synchronized (COOKIE_SESSION_LOCK) {
            if (LoginGate.active()) {
                return null;
            }
            if (!clearWebViewCookies()) {
                return null;
            }
            try {
                return sniffVideoUrlLocked(pageUrl.trim(), headers, timeoutMs);
            } finally {
                if (!clearWebViewCookies()) {
                    clearWebViewCookies();
                }
            }
        }
    }

    private static SniffResult sniffVideoUrlLocked(String pageUrl,
                                                   Map<String, String> headers,
                                                   int timeoutMs) {
        String target = pageUrl;
        if (!target.toLowerCase(Locale.ROOT).startsWith("https://")) {
            if (target.toLowerCase(Locale.ROOT).startsWith("http://")) {
                target = "https://" + target.substring("http://".length());
                target = target.replaceFirst("(?i)^(https://[^/:]+):80(/|$)", "$1$2");
            } else {
                return null;
            }
        }
        try {
            com.taotao.wanxiang.util.SsrfGuard.checkUrl(target);
        } catch (Exception e) {
            return null;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new IllegalStateException("sniffVideoUrl 禁止在主线程调用");
        }
        Context ctx = AppContext.get();
        if (ctx == null) {
            return null;
        }
        final int waitMs = timeoutMs > 0 ? timeoutMs : 15_000;
        final Map<String, String> hdrs = headers == null
                ? new LinkedHashMap<String, String>() : new LinkedHashMap<>(headers);
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<String> mediaRef = new AtomicReference<>();
        final AtomicReference<String> mp4Ref = new AtomicReference<>();
        final AtomicReference<String> finalPageRef = new AtomicReference<>(target);
        final AtomicReference<WebView> viewRef = new AtomicReference<>();
        final java.util.concurrent.atomic.AtomicBoolean cancelled =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final String loadUrl = target;
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                try {
                    startSniffLoad(ctx, loadUrl, hdrs, viewRef, mediaRef, mp4Ref,
                            finalPageRef, latch, cancelled);
                } catch (Throwable t) {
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
            cancelled.set(true);
        }
        final WebView wv = viewRef.getAndSet(null);
        if (wv != null) {
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    destroyQuietly(wv);
                }
            });
        }
        if (done && cancelled.get()) return null;
        String media = mediaRef.get();
        if (media == null) {
            media = mp4Ref.get();
        }
        if (media == null || media.isEmpty()) {
            return null;
        }
        return new SniffResult(media, finalPageRef.get());
    }

    private static void startSniffLoad(final Context ctx, final String url,
                                       Map<String, String> headers,
                                       final AtomicReference<WebView> viewRef,
                                       final AtomicReference<String> mediaRef,
                                       final AtomicReference<String> mp4Ref,
                                       final AtomicReference<String> finalPageRef,
                                       final CountDownLatch latch,
                                       final java.util.concurrent.atomic.AtomicBoolean cancelled) {
        if (cancelled.get()) {
            latch.countDown();
            return;
        }
        final WebView wv = new WebView(ctx);
        viewRef.set(wv);
        ViewGroup holder = new ViewGroup(ctx) {
            @Override
            protected void onLayout(boolean changed, int l, int t, int r, int b) {
            }
        };
        holder.addView(wv, new ViewGroup.LayoutParams(1, 1));
        WebSettings s = wv.getSettings();
        com.taotao.wanxiang.util.SourceWebSettings.configure(s);
        s.setLoadsImagesAutomatically(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        String ua = headerIgnoreCase(headers, "User-Agent");
        if (ua != null && !ua.trim().isEmpty()) {
            s.setUserAgentString(ua.trim());
        }
        final Map<String, String> extra = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : headers.entrySet()) {
            String k = e.getKey();
            if (k == null || e.getValue() == null) {
                continue;
            }
            String lk = k.toLowerCase(Locale.ROOT);
            if (lk.equals("user-agent") || lk.equals("cookie")
                    || com.taotao.wanxiang.util.Http.isCredentialHeader(k)) {
                continue;
            }
            extra.put(k, e.getValue());
        }
        final Handler handler = new Handler(Looper.getMainLooper());
        wv.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view,
                                                    WebResourceRequest request) {
                if (request == null || request.getUrl() == null) {
                    return true;
                }
                String u = request.getUrl().toString();
                if (!u.toLowerCase(Locale.ROOT).startsWith("https://")) {
                    return true;
                }
                try {
                    com.taotao.wanxiang.util.SsrfGuard.checkUrl(u);
                } catch (Exception e) {
                    return true;
                }
                return false;
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view,
                                                              WebResourceRequest request) {
                if (request == null || request.getUrl() == null) {
                    return emptyResponse();
                }
                String u = request.getUrl().toString();
                if (!u.toLowerCase(Locale.ROOT).startsWith("https://")) {
                    return emptyResponse();
                }
                try {
                    com.taotao.wanxiang.util.SsrfGuard.checkUrl(u);
                } catch (Exception e) {
                    return emptyResponse();
                }
                String lower = u.toLowerCase(Locale.ROOT);
                if (lower.contains(".m3u8")) {
                    if (mediaRef.compareAndSet(null, u)) {
                        latch.countDown();
                    }
                } else if (lower.contains(".mp4")) {
                    mp4Ref.compareAndSet(null, u);
                }
                return null;
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler,
                                           SslError error) {
                handler.cancel();
                if (pageCertificateFailed(error == null ? null : error.getUrl(), view.getUrl(), url)) {
                    cancelled.set(true);
                    latch.countDown();
                }
            }

            @Override
            public void onPageStarted(WebView view, String startedUrl,
                                      android.graphics.Bitmap favicon) {
                blockRealtimeChannels(view);
            }

            @Override
            public void onPageFinished(WebView view, String finishedUrl) {
                if (cancelled.get()) return;
                blockRealtimeChannels(view);
                if (finishedUrl != null && !finishedUrl.isEmpty()) {
                    finalPageRef.set(finishedUrl);
                }
                if (mediaRef.get() != null) {
                    latch.countDown();
                    return;
                }
                probeVideoJs(view, mediaRef, mp4Ref, latch);
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (cancelled.get() || latch.getCount() == 0) {
                            return;
                        }
                        if (mediaRef.get() != null || mp4Ref.get() != null) {
                            latch.countDown();
                            return;
                        }
                        probeVideoJs(view, mediaRef, mp4Ref, latch);
                    }
                }, 2500);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
                    if (error != null && error.getErrorCode() == ERROR_FAILED_SSL_HANDSHAKE) {
                        cancelled.set(true);
                    }
                    latch.countDown();
                }
            }
        });
        wv.loadUrl(url, extra);
    }

    private static void blockRealtimeChannels(WebView view) {
        String js = "(function(){try{window.WebSocket=function(){"
                + "throw new Error('blocked');};}catch(e){}"
                + "try{window.RTCPeerConnection=function(){"
                + "throw new Error('blocked');};}catch(e){}"
                + "try{window.webkitRTCPeerConnection=window.RTCPeerConnection;}catch(e){}"
                + "})()";
        try {
            view.evaluateJavascript(js, null);
        } catch (Exception ignored) {
        }
    }

    private static void probeVideoJs(WebView view,
                                     final AtomicReference<String> mediaRef,
                                     final AtomicReference<String> mp4Ref,
                                     final CountDownLatch latch) {
        String js = "(function(){var out=[];"
                + "try{var vs=document.querySelectorAll('video');"
                + "for(var i=0;i<vs.length;i++){var s=vs[i].currentSrc||vs[i].src||'';"
                + "if(s)out.push(s);}}catch(e){}"
                + "try{var rs=performance.getEntriesByType('resource');"
                + "for(var j=0;j<rs.length;j++){var n=rs[j].name||'';"
                + "if(n.indexOf('.m3u8')>=0||n.indexOf('.mp4')>=0)out.push(n);}}catch(e){}"
                + "return out.join('\\n');})()";
        view.evaluateJavascript(js, value -> {
            String text = decodeJsString(value);
            if (text == null) {
                return;
            }
            for (String line : text.split("\n")) {
                String u = line.trim();
                if (!u.toLowerCase(Locale.ROOT).startsWith("https://")) {
                    continue;
                }
                try {
                    com.taotao.wanxiang.util.SsrfGuard.checkUrl(u);
                } catch (Exception e) {
                    continue;
                }
                String lower = u.toLowerCase(Locale.ROOT);
                if (lower.contains(".m3u8")) {
                    if (mediaRef.compareAndSet(null, u)) {
                        latch.countDown();
                        return;
                    }
                } else if (lower.contains(".mp4")) {
                    mp4Ref.compareAndSet(null, u);
                }
            }
            if (mp4Ref.get() != null) {
                latch.countDown();
            }
        });
    }

    private static WebResourceResponse emptyResponse() {
        return new WebResourceResponse("text/plain", "utf-8",
                new java.io.ByteArrayInputStream(new byte[0]));
    }
}
