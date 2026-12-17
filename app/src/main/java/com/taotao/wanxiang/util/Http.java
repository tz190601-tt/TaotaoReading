package com.taotao.wanxiang.util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

public final class Http {

    public static final String DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

    private static final int MAX_REDIRECTS = 5;

    static final int MAX_BODY_BYTES = 16 * 1024 * 1024;

    private Http() {
    }

    public static String encodeUrlForRequest(String url) {
        if (url == null) return null;
        String u = url.trim();
        StringBuilder out = new StringBuilder(u.length() + 16);
        for (int i = 0; i < u.length(); i++) {
            char c = u.charAt(i);
            if (c > 127 || c <= ' ' || c == '"' || c == '<' || c == '>'
                    || c == '^' || c == '`' || c == '{' || c == '|' || c == '}'
                    || c == '\\') {
                byte[] bytes = String.valueOf(c).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                for (byte b : bytes) {
                    out.append('%');
                    String hex = Integer.toHexString(b & 0xFF).toUpperCase(Locale.ROOT);
                    if (hex.length() < 2) out.append('0');
                    out.append(hex);
                }
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    public static class Response {
        public int code;
        public String body;

        public String finalUrl;

        public java.util.Map<String, String> headers = new java.util.LinkedHashMap<>();

        public boolean sslRelaxed;
    }

    public static Response get(String url, Map<String, String> headers, int timeoutMs)
            throws IOException {
        return request(url, "GET", headers, null, null, timeoutMs);
    }

    public static Response get(String url, Map<String, String> headers, int timeoutMs,
                               String charset, String cookieKey)
            throws IOException {
        return request(url, "GET", headers, null, charset, timeoutMs, cookieKey);
    }

    static final X509TrustManager PERMISSIVE_TRUST_MANAGER = new X509TrustManager() {
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) {

        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) {

        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    };

    static final HostnameVerifier RELAXED_HOSTNAME_VERIFIER = (hostname, session) -> true;

    static final HostnameVerifier PERMISSIVE_HOSTNAME_VERIFIER = RELAXED_HOSTNAME_VERIFIER;

    static java.util.List<String> certNames(X509Certificate cert) {
        java.util.List<String> names = new java.util.ArrayList<>();
        try {
            java.util.Collection<java.util.List<?>> sans = cert.getSubjectAlternativeNames();
            if (sans != null) {
                for (java.util.List<?> san : sans) {

                    if (san != null && san.size() >= 2
                            && (Integer.valueOf(2).equals(san.get(0))
                            || Integer.valueOf(7).equals(san.get(0)))
                            && san.get(1) instanceof String) {
                        names.add((String) san.get(1));
                    }
                }
            }
        } catch (Exception ignored) {

        }
        try {
            String dn = cert.getSubjectX500Principal().getName();
            for (String part : dn.split(",")) {
                String t = part.trim();
                if (t.toUpperCase(Locale.ROOT).startsWith("CN=")) {
                    names.add(t.substring(3).trim());
                }
            }
        } catch (Exception ignored) {

        }
        return names;
    }

    public static boolean hostnameRelated(String hostname, java.util.List<String> certNames) {
        if (hostname == null || certNames == null) {
            return false;
        }
        String host = hostname.trim().toLowerCase(Locale.ROOT);
        if (host.isEmpty()) {
            return false;
        }
        for (String raw : certNames) {
            if (raw == null) {
                continue;
            }
            String name = raw.trim().toLowerCase(Locale.ROOT);
            if (name.isEmpty()) {
                continue;
            }
            if (name.startsWith("*.")) {
                String suffix = name.substring(1);
                if (host.endsWith(suffix)
                        && host.length() > suffix.length()
                        && host.indexOf('.') == host.length() - suffix.length()) {
                    return true;
                }
                continue;
            }
            if (host.equals(name) || host.endsWith("." + name) || name.endsWith("." + host)) {
                return true;
            }
        }
        return false;
    }

    private static volatile SSLSocketFactory permissiveFactory;

    static SSLSocketFactory permissiveSslSocketFactory() {
        SSLSocketFactory f = permissiveFactory;
        if (f == null) {
            synchronized (Http.class) {
                f = permissiveFactory;
                if (f == null) {
                    try {
                        SSLContext ctx = SSLContext.getInstance("TLS");
                        ctx.init(null, new TrustManager[]{PERMISSIVE_TRUST_MANAGER},
                                new SecureRandom());
                        f = ctx.getSocketFactory();
                    } catch (Exception e) {
                        return null;
                    }
                    permissiveFactory = f;
                }
            }
        }
        return f;
    }

    private static final java.util.concurrent.atomic.AtomicInteger SSL_RELAX_COUNT =
            new java.util.concurrent.atomic.AtomicInteger();
    private static volatile String lastSslRelaxedHost = "";

    public static int sslRelaxationCount() {
        return SSL_RELAX_COUNT.get();
    }

    public static String lastSslRelaxedHost() {
        return lastSslRelaxedHost;
    }

    static void recordSslRelaxation(String host) {
        SSL_RELAX_COUNT.incrementAndGet();
        lastSslRelaxedHost = host == null ? "" : host;
        System.out.println("[TaotaoHttp] SSL 受控放宽: host=" + lastSslRelaxedHost);
    }

    public static void relaxSsl(HttpURLConnection conn) {
        if (conn instanceof HttpsURLConnection) {
            HttpsURLConnection https = (HttpsURLConnection) conn;
            SSLSocketFactory f = permissiveSslSocketFactory();
            if (f != null) {
                https.setSSLSocketFactory(f);
            }
            https.setHostnameVerifier(RELAXED_HOSTNAME_VERIFIER);
            recordSslRelaxation(hostOf(conn.getURL().toExternalForm()));
        }
    }

    public static Response request(String url, String method, Map<String, String> headers,
                                   String postBody, String charset, int timeoutMs)
            throws IOException {
        return request(url, method, headers, postBody, charset, timeoutMs, null);
    }

    public static Response request(String url, String method, Map<String, String> headers,
                                   String postBody, String charset, int timeoutMs,
                                   String cookieKey)
            throws IOException {
        return requestInternal(url, method, headers, postBody, charset, timeoutMs,
                cookieKey, false, 0L);
    }

    public static Response requestStrict(String url, String method,
                                         Map<String, String> headers, String postBody,
                                         String charset, int timeoutMs)
            throws IOException {
        return requestInternal(url, method, headers, postBody, charset, timeoutMs,
                null, true, 0L);
    }

    public static Response requestWithDeadline(String url, String method,
                                               Map<String, String> headers, String postBody,
                                               String charset, int timeoutMs,
                                               String cookieKey, long deadlineMs)
            throws IOException {
        return requestInternal(url, method, headers, postBody, charset, timeoutMs,
                cookieKey, false, deadlineMs);
    }

    private static Response requestInternal(String url, String method,
                                            Map<String, String> headers, String postBody,
                                            String charset, int timeoutMs, String cookieKey,
                                            boolean strict, long deadlineMs)
            throws IOException {
        try {
            return doRequest(url, method, headers, postBody, charset, timeoutMs,
                    cookieKey, strict, deadlineMs);
        } catch (IOException e) {

            boolean idempotent = method == null || method.isEmpty()
                    || "GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method);
            if (!idempotent || !isRetryable(e)
                    || (deadlineMs > 0 && System.currentTimeMillis() >= deadlineMs)) {
                throw e;
            }
            return doRequest(url, method, headers, postBody, charset, timeoutMs,
                    cookieKey, strict, deadlineMs);
        }
    }

    private static String hostOf(String url) {
        try {
            return new URL(url).getHost();
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean isCredentialHeader(String name) {
        if (name == null) return false;
        String n = name.trim().toLowerCase(Locale.ROOT);
        return n.equals("cookie") || n.equals("authorization")
                || n.equals("proxy-authorization") || n.equals("x-api-key")
                || n.contains("token") || n.contains("secret")
                || n.contains("password") || n.contains("api-key")
                || n.contains("apikey");
    }

    public static boolean sameOrigin(String a, String b) {
        try {
            URL ua = new URL(a);
            URL ub = new URL(b);
            int pa = ua.getPort() < 0 ? ua.getDefaultPort() : ua.getPort();
            int pb = ub.getPort() < 0 ? ub.getDefaultPort() : ub.getPort();
            return ua.getProtocol().equalsIgnoreCase(ub.getProtocol())
                    && ua.getHost().equalsIgnoreCase(ub.getHost()) && pa == pb;
        } catch (Exception e) {
            return false;
        }
    }

    public static String upgradeToHttps(String url) {
        if (url == null) {
            return null;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        if (lower.startsWith("https://")) {
            return url;
        }
        if (!lower.startsWith("http://")) {
            return null;
        }
        try {
            URL parsed = new URL(url);
            int port = parsed.getPort() == 80 ? -1 : parsed.getPort();
            return new URL("https", parsed.getHost(), port,
                    parsed.getFile()).toExternalForm();
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean sameRegistrableDomain(String a, String b) {
        String ha = hostOfUrl(a);
        String hb = hostOfUrl(b);
        if (ha == null || hb == null) {
            return false;
        }
        if (ha.equals(hb) || ha.endsWith("." + hb) || hb.endsWith("." + ha)) {
            return true;
        }
        String ra = registrableDomain(ha);
        String rb = registrableDomain(hb);
        return ra != null && ra.equals(rb);
    }

    private static String hostOfUrl(String url) {
        if (url == null) {
            return null;
        }
        try {
            String host = new URL(url.trim()).getHost();
            return host == null || host.isEmpty() ? null : host.toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            return null;
        }
    }

    private static String registrableDomain(String host) {
        String[] parts = host.split("\\.");
        if (parts.length < 2) {
            return null;
        }
        String tld = parts[parts.length - 1];
        String sld = parts[parts.length - 2];
        if (tld.length() == 2 && parts.length >= 3 && isSecondLevelLabel(sld)) {
            return parts[parts.length - 3] + "." + sld + "." + tld;
        }
        return sld + "." + tld;
    }

    private static boolean isSecondLevelLabel(String label) {
        return label.equals("com") || label.equals("net") || label.equals("org")
                || label.equals("gov") || label.equals("edu") || label.equals("ac")
                || label.equals("co") || label.equals("ne") || label.equals("or")
                || label.equals("go") || label.equals("mil") || label.equals("info");
    }

    public static String sanitizeHeaderName(String name) {
        if (name == null) return null;
        String n = name.trim();
        if (n.isEmpty()) return null;
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || "!#$%&'*+-.^_`|~".indexOf(c) >= 0;
            if (!ok) return null;
        }
        return n;
    }

    public static String sanitizeHeaderValue(String value) {
        if (value == null) return null;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\r' || c == '\n' || c == 0) return null;
        }
        return value;
    }

    private static boolean isRetryable(IOException e) {
        String m = e.getMessage();
        if (m == null) {
            return true;
        }
        return !m.contains("响应体超过上限") && !m.contains("响应读取总时长超时")
                && !m.contains("请求总时长超时")
                && !m.contains("不支持的 URL 协议") && !m.contains("URL 为空")
                && !m.contains("拒绝访问内网地址") && !m.contains("域名解析失败")
                && !m.contains("严格通道只允许 https");
    }

    private static Response doRequest(String url, String method, Map<String, String> headers,
                                      String postBody, String charset, int timeoutMs,
                                      String cookieKey, boolean strict, long deadlineMs)
            throws IOException {
        try {
            return doRequestOnce(url, method, headers, postBody, charset, timeoutMs,
                    cookieKey, strict, deadlineMs, false);
        } catch (javax.net.ssl.SSLException e) {
            String m = method == null ? "GET" : method.trim().toUpperCase(Locale.ROOT);
            boolean idempotent = ("GET".equals(m) || "HEAD".equals(m)) && postBody == null;
            if (strict || !idempotent || url == null
                    || !url.trim().toLowerCase(Locale.ROOT).startsWith("https://")) {
                throw e;
            }
            recordSslRelaxation(hostOf(url));
            Response r = doRequestOnce(url, method, headers, postBody, charset, timeoutMs,
                    cookieKey, strict, deadlineMs, true);
            r.sslRelaxed = true;
            return r;
        }
    }

    private static Response doRequestOnce(String url, String method, Map<String, String> headers,
                                          String postBody, String charset, int timeoutMs,
                                          String cookieKey, boolean strict, long deadlineMs,
                                          boolean sslRelaxed)
            throws IOException {
        if (timeoutMs <= 0) {
            timeoutMs = 15000;
        }
        checkScheme(url, strict);
        String curUrl = encodeUrlForRequest(url);
        String curMethod = (method == null || method.length() == 0) ? "GET" : method;
        String curBody = postBody;

        Map<String, String> curHeaders = headers == null
                ? new java.util.LinkedHashMap<>() : new java.util.LinkedHashMap<>(headers);
        boolean explicitCookie = hasHeader(curHeaders, "Cookie");

        for (int hop = 0; ; hop++) {
            int hopTimeout = timeoutMs;
            if (deadlineMs > 0) {
                long remain = deadlineMs - System.currentTimeMillis();
                if (remain <= 0) {
                    throw new IOException("请求总时长超时（JS 预算已耗尽）");
                }
                hopTimeout = (int) Math.max(1L, Math.min((long) timeoutMs, remain));
            }
            SsrfGuard.checkUrl(curUrl);
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(curUrl).openConnection();
                if (sslRelaxed && conn instanceof HttpsURLConnection) {
                    HttpsURLConnection https = (HttpsURLConnection) conn;
                    SSLSocketFactory f = permissiveSslSocketFactory();
                    if (f != null) {
                        https.setSSLSocketFactory(f);
                    }
                    https.setHostnameVerifier(RELAXED_HOSTNAME_VERIFIER);
                }
                conn.setConnectTimeout(hopTimeout);
                conn.setReadTimeout(hopTimeout);

                conn.setInstanceFollowRedirects(false);
                conn.setRequestMethod(curMethod);
                conn.setRequestProperty("User-Agent", DEFAULT_UA);
                conn.setRequestProperty("Accept-Encoding", "gzip");
                for (Map.Entry<String, String> e : curHeaders.entrySet()) {
                    if (e.getKey() == null || e.getValue() == null) continue;
                    String name = sanitizeHeaderName(e.getKey());
                    String value = sanitizeHeaderValue(e.getValue());
                    if (name == null || value == null) continue;
                    conn.setRequestProperty(name, value);
                }

                if (cookieKey != null && !explicitCookie) {
                    String cookie = SourceCookies.headerFor(cookieKey, curUrl);
                    if (!cookie.isEmpty()) {
                        conn.setRequestProperty("Cookie", cookie);
                    }
                }
                if (curBody != null) {

                    byte[] bytes;
                    try {
                        bytes = curBody.getBytes(charset != null && !charset.trim().isEmpty()
                                ? charset.trim() : "UTF-8");
                    } catch (Exception e) {
                        bytes = curBody.getBytes("UTF-8");
                    }
                    conn.setDoOutput(true);
                    conn.setRequestProperty("Content-Length", String.valueOf(bytes.length));
                    OutputStream os = conn.getOutputStream();
                    try {
                        os.write(bytes);
                        os.flush();
                    } finally {
                        os.close();
                    }
                }

                int code = conn.getResponseCode();
                java.util.Map<String, String> respHeaders = new java.util.LinkedHashMap<>();
                try {
                    for (Map.Entry<String, java.util.List<String>> e
                            : conn.getHeaderFields().entrySet()) {
                        if (e.getKey() != null && e.getValue() != null && !e.getValue().isEmpty()) {
                            respHeaders.put(e.getKey(), e.getValue().get(0));
                        }
                    }
                } catch (Exception ignored) {

                }

                if (cookieKey != null) {
                    try {
                        java.util.List<String> setCookies = null;
                        for (Map.Entry<String, java.util.List<String>> e
                                : conn.getHeaderFields().entrySet()) {
                            if (e.getKey() != null && e.getKey().equalsIgnoreCase("Set-Cookie")) {
                                setCookies = e.getValue();
                                break;
                            }
                        }
                        if (setCookies != null && !setCookies.isEmpty()) {
                            SourceCookies.absorbSetCookies(cookieKey, setCookies, curUrl);
                        }
                    } catch (Exception ignored) {

                    }
                }

                if (code == 301 || code == 302 || code == 303
                        || code == 307 || code == 308) {
                    String location = conn.getHeaderField("Location");
                    if (location != null && !location.trim().isEmpty()
                            && hop < MAX_REDIRECTS) {
                        String nextUrl = new URL(new URL(curUrl), location.trim())
                                .toExternalForm();
                        checkScheme(nextUrl, strict);
                        boolean downgrade = curUrl.toLowerCase(Locale.ROOT)
                                .startsWith("https://")
                                && nextUrl.toLowerCase(Locale.ROOT).startsWith("http://");
                        if (strict && downgrade) {
                            throw new IOException("严格通道只允许 https：拒绝降级重定向");
                        }
                        boolean sameOrigin = sameOrigin(curUrl, nextUrl);
                        boolean keepBody = code == 307 || code == 308;
                        if (!(keepBody && curBody != null && (!sameOrigin || downgrade))) {
                            if (!sameOrigin || downgrade) {
                                curHeaders.keySet().removeIf(Http::isCredentialHeader);
                                explicitCookie = false;
                            }
                            if (!keepBody
                                    && !"GET".equalsIgnoreCase(curMethod)
                                    && !"HEAD".equalsIgnoreCase(curMethod)) {
                                curMethod = "GET";
                                curBody = null;
                            }
                            curUrl = nextUrl;
                            try {
                                InputStream es = conn.getErrorStream();
                                if (es != null) {
                                    es.close();
                                }
                            } catch (Exception ignored) {

                            }
                            continue;
                        }
                        throw new IOException("跨站或降级重定向拒绝转发请求体");
                    }
                }

                long bodyDeadlineMs = System.currentTimeMillis()
                        + Math.max(30_000L, timeoutMs * 3L);
                if (deadlineMs > 0) {
                    bodyDeadlineMs = Math.min(bodyDeadlineMs, deadlineMs);
                }
                byte[] raw = "HEAD".equalsIgnoreCase(curMethod)
                        ? new byte[0] : readBody(conn, code, bodyDeadlineMs);
                Response resp = new Response();
                resp.code = code;
                resp.finalUrl = curUrl;
                resp.body = decode(raw, charset, conn.getContentType());
                resp.headers = respHeaders;
                resp.sslRelaxed = sslRelaxed;
                return resp;
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }
    }

    private static byte[] readBody(HttpURLConnection conn, int code, long deadlineMs) throws IOException {
        InputStream in = null;
        try {
            if (code >= 200 && code < 400) {
                in = conn.getInputStream();
            } else {
                in = conn.getErrorStream();
                if (in == null) {

                    try {
                        in = conn.getInputStream();
                    } catch (IOException ignored) {
                        return new byte[0];
                    }
                }
            }
            if (in == null) {
                return new byte[0];
            }
            String encoding = conn.getContentEncoding();
            boolean gzip = encoding != null
                    && encoding.toLowerCase(Locale.ROOT).contains("gzip");
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > MAX_BODY_BYTES) {
                    throw new IOException("响应体超过上限 " + MAX_BODY_BYTES + " 字节");
                }
                if (System.currentTimeMillis() > deadlineMs) {
                    throw new IOException("响应读取总时长超时");
                }
                baos.write(buf, 0, n);
            }
            if (!gzip) {
                return baos.toByteArray();
            }

            return gunzipAll(baos.toByteArray(), deadlineMs);
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {

                }
            }
        }
    }

    static byte[] gunzipAll(byte[] data, long deadlineMs) throws IOException {
        if (data == null || data.length == 0) {
            return new byte[0];
        }
        if (data.length < 2
                || (data[0] & 0xFF) != 0x1F || (data[1] & 0xFF) != 0x8B) {
            throw new IOException("响应声称 gzip 但无 gzip 魔数");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int pos = 0;
        while (pos + 1 < data.length
                && (data[pos] & 0xFF) == 0x1F && (data[pos + 1] & 0xFF) == 0x8B) {
            int headerLen = gzipHeaderLength(data, pos);
            if (headerLen < 0) {
                break;
            }
            Inflater inf = new Inflater(true);
            inf.setInput(data, pos + headerLen, data.length - pos - headerLen);
            try {
                while (!inf.finished()) {
                    int n;
                    try {
                        n = inf.inflate(buf);
                    } catch (DataFormatException e) {
                        throw new IOException("gzip 成员数据损坏", e);
                    }
                    if (n == 0) {

                        break;
                    }
                    out.write(buf, 0, n);
                    if (out.size() > MAX_BODY_BYTES) {
                        throw new IOException("响应体超过上限 " + MAX_BODY_BYTES + " 字节");
                    }
                    if (System.currentTimeMillis() > deadlineMs) {
                        throw new IOException("响应读取总时长超时");
                    }
                }
                int consumed = (data.length - pos - headerLen) - inf.getRemaining();
                pos = pos + headerLen + consumed + 8;
            } finally {
                inf.end();
            }
        }
        return out.toByteArray();
    }

    private static int gzipHeaderLength(byte[] data, int off) {
        if (off + 10 > data.length) {
            return -1;
        }
        if (data[off + 2] != 8) {
            return -1;
        }
        int flg = data[off + 3] & 0xFF;
        int p = off + 10;
        if ((flg & 0x04) != 0) {
            if (p + 2 > data.length) {
                return -1;
            }
            int xlen = (data[p] & 0xFF) | ((data[p + 1] & 0xFF) << 8);
            p += 2 + xlen;
            if (p > data.length) {
                return -1;
            }
        }
        if ((flg & 0x08) != 0) {
            while (p < data.length && data[p] != 0) {
                p++;
            }
            p++;
            if (p > data.length) {
                return -1;
            }
        }
        if ((flg & 0x10) != 0) {
            while (p < data.length && data[p] != 0) {
                p++;
            }
            p++;
            if (p > data.length) {
                return -1;
            }
        }
        if ((flg & 0x02) != 0) {
            p += 2;
            if (p > data.length) {
                return -1;
            }
        }
        return p - off;
    }

    static String decode(byte[] raw, String charsetParam, String contentType) {
        return com.taotao.wanxiang.source.CharsetDecider.decode(raw, charsetParam, contentType);
    }

    private static boolean hasHeader(Map<String, String> headers, String name) {
        if (headers == null) {
            return false;
        }
        for (String k : headers.keySet()) {
            if (k != null && k.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    private static void checkScheme(String url) throws IOException {
        checkScheme(url, false);
    }

    private static void checkScheme(String url, boolean strict) throws IOException {
        if (url == null) {
            throw new IOException("URL 为空");
        }
        String u = url.trim();
        int colon = u.indexOf(':');
        String scheme = colon > 0 ? u.substring(0, colon) : "";
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            throw new IOException("不支持的 URL 协议: " + scheme);
        }
        if (strict && !"https".equalsIgnoreCase(scheme)) {
            throw new IOException("严格通道只允许 https: " + scheme);
        }
    }
}
