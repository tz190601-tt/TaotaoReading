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
    /** onPageFinished 后等页面 JS 收尾再取 HTML 的延迟（毫秒）。 */
    private static final long SETTLE_DELAY_MS = 500L;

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
     * 同步抓取（后台线程调用）。headers 中的 User-Agent 用作 WebView UA，
     * 其余头（UA 与 Cookie 除外，见内注）经 loadUrl 的附加头传入。
     *
     * @return 成功返回 Result；无 Context、主线程误用之外的任何失败
     *         （超时/主帧错误/空结果/异常）均返回 null，调用方回退原路径
     * @throws IllegalStateException 在主线程调用时（编程错误，不静默）
     */
    public static Result fetchHtml(String url, Map<String, String> headers, int timeoutMs) {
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
            return null;
        }
        final int waitMs = timeoutMs > 0 ? timeoutMs : DEFAULT_TIMEOUT_MS;
        final Map<String, String> hdrs = headers == null
                ? new LinkedHashMap<String, String>() : new LinkedHashMap<>(headers);
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<Result> resultRef = new AtomicReference<>();
        final AtomicReference<WebView> viewRef = new AtomicReference<>();
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                try {
                    startLoad(ctx, url.trim(), hdrs, viewRef, resultRef, latch);
                } catch (Throwable t) {
                    SourceEngine.log("WebViewFetcher 创建失败: " + t);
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
        return done && r != null && r.html != null && !r.html.isEmpty() ? r : null;
    }

    /** 主线程执行：建不可见 WebView 并开始加载。 */
    private static void startLoad(final Context ctx, final String url,
                                  Map<String, String> headers,
                                  final AtomicReference<WebView> viewRef,
                                  final AtomicReference<Result> resultRef,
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
            @Override
            public void onPageFinished(WebView view, String finishedUrl) {
                // 延迟取 HTML：等页面 JS 把目录 DOM 补齐（SPA/延迟注入）
                new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            view.evaluateJavascript(
                                    "document.documentElement.outerHTML",
                                    value -> {
                                        String html = decodeJsString(value);
                                        if (html != null && !html.isEmpty()) {
                                            String fu = view.getUrl();
                                            resultRef.set(new Result(html,
                                                    fu == null || fu.isEmpty()
                                                            ? finishedUrl : fu));
                                        }
                                        latch.countDown();
                                    });
                        } catch (Throwable t) {
                            SourceEngine.log("WebViewFetcher 取 HTML 失败: " + t);
                            latch.countDown();
                        }
                    }
                }, SETTLE_DELAY_MS);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
                    SourceEngine.log("WebViewFetcher 主帧错误: "
                            + (error == null ? "?" : error.getDescription())
                            + " url=" + request.getUrl());
                    latch.countDown();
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
