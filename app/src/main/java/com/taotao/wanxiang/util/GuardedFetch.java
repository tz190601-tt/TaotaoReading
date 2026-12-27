package com.taotao.wanxiang.util;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class GuardedFetch {

    private static final ThreadLocal<RequestScope> current = new ThreadLocal<>();

    public static final class RequestScope {
        private volatile boolean cancelled;
        private volatile HttpURLConnection active;

        public void run(Runnable task) {
            RequestScope previous = current.get();
            current.set(this);
            try {
                if (!cancelled) task.run();
            } finally {
                active = null;
                if (previous == null) current.remove();
                else current.set(previous);
            }
        }

        public void cancel(java.util.concurrent.Executor cleanup) {
            cancelled = true;
            HttpURLConnection connection = active;
            if (connection != null) cleanup.execute(connection::disconnect);
        }
    }

    public static boolean cancelled() {
        RequestScope scope = current.get();
        return scope != null && scope.cancelled;
    }

    static void register(HttpURLConnection connection) throws java.io.InterruptedIOException {
        RequestScope scope = current.get();
        if (scope != null) {
            scope.active = connection;
            if (scope.cancelled) throw new java.io.InterruptedIOException("请求已取消");
        }
    }

    private GuardedFetch() {
    }

    public static byte[] fetch(String url, Map<String, String> optionHeaders,
                               boolean httpsOnly,
                               int maxBytes) throws Exception {
        return fetch(url, optionHeaders, httpsOnly, maxBytes, 10000, 12000);
    }

    public static byte[] fetch(String url, Map<String, String> optionHeaders,
                               boolean httpsOnly,
                               int maxBytes, int connectMs, int readMs) throws Exception {
        return fetchInternal(url, optionHeaders, httpsOnly, maxBytes,
                connectMs, readMs, false, null);
    }

    public static byte[] fetch(String url, Map<String, String> optionHeaders,
                               boolean httpsOnly,
                               int maxBytes, int connectMs, int readMs,
                               java.util.function.Predicate<String> hostAllowed)
            throws Exception {
        return fetchInternal(url, optionHeaders, httpsOnly, maxBytes,
                connectMs, readMs, false, hostAllowed);
    }

    public static byte[] fetchHead(String url, Map<String, String> optionHeaders,
                                   boolean httpsOnly,
                                   int maxBytes, int connectMs, int readMs) throws Exception {
        return fetchInternal(url, optionHeaders, httpsOnly, maxBytes,
                connectMs, readMs, true, null);
    }

    public static Result fetchResult(String url, Map<String, String> optionHeaders,
                                     boolean httpsOnly,
                                     int maxBytes) throws Exception {
        return fetchResult(url, optionHeaders, httpsOnly, maxBytes,
                10000, 12000, null);
    }

    public static Result fetchResult(String url, Map<String, String> optionHeaders,
                                     boolean httpsOnly,
                                     int maxBytes, int connectMs, int readMs)
            throws Exception {
        return fetchResult(url, optionHeaders, httpsOnly, maxBytes,
                connectMs, readMs, null);
    }

    public static Result fetchResult(String url, Map<String, String> optionHeaders,
                                     boolean httpsOnly,
                                     int maxBytes, int connectMs, int readMs,
                                     java.util.function.Predicate<String> hostAllowed)
            throws Exception {
        return fetchInternalResult(url, optionHeaders, httpsOnly,
                maxBytes, connectMs, readMs, false, hostAllowed);
    }

    private static byte[] fetchInternal(String url, Map<String, String> optionHeaders,
                                        boolean httpsOnly,
                                        int maxBytes, int connectMs, int readMs,
                                        boolean headOnly,
                                        java.util.function.Predicate<String> hostAllowed)
            throws Exception {
        Result result = fetchInternalResult(url, optionHeaders, httpsOnly,
                maxBytes, connectMs, readMs, headOnly, hostAllowed);
        if (result.status / 100 != 2) {
            return null;
        }
        if (result.truncated && !headOnly) {
            return null;
        }
        return result.body;
    }

    private static Result fetchInternalResult(String url,
                                              Map<String, String> optionHeaders,
                                              boolean httpsOnly,
                                              int maxBytes, int connectMs,
                                              int readMs, boolean headOnly,
                                              java.util.function.Predicate<String> hostAllowed)
            throws Exception {
        String curUrl = url;
        Map<String, String> curHeaders = new LinkedHashMap<>();
        if (optionHeaders != null) {
            for (Map.Entry<String, String> e : optionHeaders.entrySet()) {
                String name = Http.sanitizeHeaderName(e.getKey());
                String value = Http.sanitizeHeaderValue(e.getValue());
                if (name != null && value != null) {
                    curHeaders.put(name, value);
                }
            }
        }
        for (int hop = 0; ; hop++) {
            SsrfGuard.checkUrl(curUrl);
            if (hostAllowed != null && !hostAllowed.test(curUrl)) {
                return new Result();
            }
            HttpURLConnection conn = null;
            InputStream in = null;
            try {
                conn = (HttpURLConnection) new URL(Http.encodeUrlForRequest(curUrl))
                        .openConnection();
                register(conn);
                conn.setConnectTimeout(connectMs);
                conn.setReadTimeout(readMs);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestProperty("User-Agent", Http.DEFAULT_UA);
                for (Map.Entry<String, String> e : curHeaders.entrySet()) {
                    conn.setRequestProperty(e.getKey(), e.getValue());
                }
                int code = conn.getResponseCode();
                Result result = new Result();
                result.status = code;
                String ct = conn.getContentType();
                result.contentType = ct == null ? "" : ct;
                result.retryAfterSec = parseRetryAfter(
                        conn.getHeaderField("Retry-After"));
                if (code == 301 || code == 302 || code == 303
                        || code == 307 || code == 308) {
                    String location = conn.getHeaderField("Location");
                    if (location == null || location.trim().isEmpty() || hop >= 5) {
                        return result;
                    }
                    String nextUrl = new URL(new URL(curUrl), location.trim())
                            .toExternalForm();
                    String lower = nextUrl.toLowerCase(Locale.ROOT);
                    if (httpsOnly) {
                        if (!lower.startsWith("https://")) {
                            return result;
                        }
                    } else if (!lower.startsWith("http://")
                            && !lower.startsWith("https://")) {
                        return result;
                    }
                    if (!Http.sameOrigin(curUrl, nextUrl)) {
                        curHeaders.keySet().removeIf(Http::isCredentialHeader);
                    }
                    curUrl = nextUrl;
                    continue;
                }
                if (code / 100 != 2) {
                    return result;
                }
                in = conn.getInputStream();
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int r;
                int total = 0;
                while ((r = in.read(buf)) > 0) {
                    if (total + r > maxBytes) {
                        result.truncated = true;
                        if (!headOnly) {
                            return result;
                        }
                        int keep = maxBytes - total;
                        if (keep > 0) {
                            bos.write(buf, 0, keep);
                        }
                        result.body = bos.toByteArray();
                        return result;
                    }
                    total += r;
                    bos.write(buf, 0, r);
                }
                result.body = bos.toByteArray();
                return result;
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

    public static final class Result {
        public int status;
        public String contentType = "";
        public long retryAfterSec = -1;
        public byte[] body = new byte[0];
        public boolean truncated;
    }

    public static long parseRetryAfter(String value) {
        if (value == null) return -1;
        String v = value.trim();
        if (v.isEmpty()) return -1;
        try {
            long sec = Long.parseLong(v);
            return sec < 0 ? -1 : Math.min(sec, 86400L);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public static boolean postAllowed(String url,
                                      java.util.function.Predicate<String> hostAllowed) {
        if (url == null) return false;
        String u = url.trim();
        if (!u.toLowerCase(Locale.ROOT).startsWith("https://")) return false;
        int authorityEnd = u.length();
        for (int i = 8; i < u.length(); i++) {
            char c = u.charAt(i);
            if (c == '/' || c == '?' || c == '#') { authorityEnd = i; break; }
        }
        if (u.substring(8, authorityEnd).contains("@")) return false;
        for (int i = 0; i < u.length(); i++) {
            char c = u.charAt(i);
            if (c <= ' ' || c == 0x7F || c == '\\') return false;
        }
        return hostAllowed == null || hostAllowed.test(u);
    }

    public static Result postJson(String url, String jsonBody, int maxBytes,
                                  int connectMs, int readMs,
                                  java.util.function.Predicate<String> hostAllowed)
            throws Exception {
        byte[] payload = (jsonBody == null ? "{}" : jsonBody)
                .getBytes(StandardCharsets.UTF_8);
        if (payload.length > 64 * 1024) {
            throw new IllegalArgumentException("请求体超过上限");
        }
        String curUrl = url == null ? "" : url.trim();
        boolean post = true;
        for (int hop = 0; ; hop++) {
            if (!postAllowed(curUrl, hostAllowed)) {
                throw new IllegalArgumentException("POST 地址不在源域名内");
            }
            SsrfGuard.checkUrl(curUrl);
            HttpURLConnection conn = null;
            InputStream in = null;
            try {
                conn = (HttpURLConnection) new URL(
                        Http.encodeUrlForRequest(curUrl)).openConnection();
                register(conn);
                conn.setConnectTimeout(connectMs);
                conn.setReadTimeout(readMs);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestProperty("User-Agent", Http.DEFAULT_UA);
                conn.setRequestProperty("Accept", "application/json");
                if (post) {
                    conn.setRequestMethod("POST");
                    conn.setDoOutput(true);
                    conn.setRequestProperty("Content-Type",
                            "application/json; charset=utf-8");
                    conn.setFixedLengthStreamingMode(payload.length);
                    OutputStream out = conn.getOutputStream();
                    out.write(payload);
                    out.close();
                }
                Result result = new Result();
                result.status = conn.getResponseCode();
                String ct = conn.getContentType();
                result.contentType = ct == null ? "" : ct;
                result.retryAfterSec = parseRetryAfter(
                        conn.getHeaderField("Retry-After"));
                if (result.status == 301 || result.status == 302
                        || result.status == 303 || result.status == 307
                        || result.status == 308) {
                    String location = conn.getHeaderField("Location");
                    if (location == null || location.trim().isEmpty()
                            || hop >= 5) {
                        return result;
                    }
                    String nextUrl = new URL(new URL(curUrl), location.trim())
                            .toExternalForm();
                    boolean keepBody = result.status == 307
                            || result.status == 308;
                    if (!postAllowed(nextUrl, hostAllowed)) {
                        return result;
                    }
                    if (keepBody && post
                            && !Http.sameOrigin(curUrl, nextUrl)) {
                        return result;
                    }
                    if (!keepBody) post = false;
                    curUrl = nextUrl;
                    continue;
                }
                if (result.status / 100 == 2) {
                    in = conn.getInputStream();
                    result.body = readCapped(in, maxBytes, result);
                    if (result.truncated) result.body = new byte[0];
                }
                return result;
            } finally {
                if (in != null) {
                    try { in.close(); } catch (Exception ignored) {}
                }
                if (conn != null) conn.disconnect();
            }
        }
    }

    public static Result fetchRange(String url, int maxBytes, int connectMs,
                                    int readMs,
                                    java.util.function.Predicate<String> hostAllowed)
            throws Exception {
        String curUrl = url;
        for (int hop = 0; ; hop++) {
            SsrfGuard.checkUrl(curUrl);
            if (hostAllowed != null && !hostAllowed.test(curUrl)) {
                throw new IllegalArgumentException("媒体地址域名未声明");
            }
            HttpURLConnection conn = null;
            InputStream in = null;
            try {
                conn = (HttpURLConnection) new URL(Http.encodeUrlForRequest(curUrl))
                        .openConnection();
                register(conn);
                conn.setConnectTimeout(connectMs);
                conn.setReadTimeout(readMs);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestProperty("User-Agent", Http.DEFAULT_UA);
                conn.setRequestProperty("Range", "bytes=0-" + Math.max(0, maxBytes - 1));
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303
                        || code == 307 || code == 308) {
                    String location = conn.getHeaderField("Location");
                    if (location == null || location.trim().isEmpty() || hop >= 5) {
                        Result r = new Result();
                        r.status = code;
                        return r;
                    }
                    String nextUrl = new URL(new URL(curUrl), location.trim())
                            .toExternalForm();
                    if (!nextUrl.toLowerCase(Locale.ROOT).startsWith("https://")) {
                        Result r = new Result();
                        r.status = code;
                        return r;
                    }
                    curUrl = nextUrl;
                    continue;
                }
                Result result = new Result();
                result.status = code;
                String ct = conn.getContentType();
                result.contentType = ct == null ? "" : ct;
                result.retryAfterSec = parseRetryAfter(
                        conn.getHeaderField("Retry-After"));
                if (code / 100 == 2) {
                    in = conn.getInputStream();
                    result.body = readCapped(in, maxBytes, result);
                }
                return result;
            } finally {
                if (in != null) {
                    try { in.close(); } catch (Exception ignored) {}
                }
                if (conn != null) conn.disconnect();
            }
        }
    }

    private static byte[] readCapped(InputStream in, int maxBytes, Result result)
            throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        int r;
        while ((r = in.read(buf)) > 0) {
            if (total + r > maxBytes) {
                int keep = maxBytes - total;
                if (keep > 0) bos.write(buf, 0, keep);
                result.truncated = true;
                break;
            }
            total += r;
            bos.write(buf, 0, r);
            if (total >= maxBytes) {
                result.truncated = true;
                break;
            }
        }
        return bos.toByteArray();
    }
}
