package com.taotao.reading.util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * 基于 HttpURLConnection 的轻量 HTTP 工具。
 *
 * 行为约定：
 * <ul>
 *   <li>非 2xx 不抛异常，照常返回 Response（body 读 error stream）。</li>
 *   <li>仅网络层错误（连接失败、超时等）抛 IOException。</li>
 *   <li>GET 依赖 HttpURLConnection 自动跟随重定向；POST 等带 body 的请求手动处理
 *       301/302/303（转 GET、丢弃 body）与 307/308（保持方法与 body），最多跟随 5 次。</li>
 *   <li>仅接受 http/https URL，其余协议抛 IOException；响应体（含 gzip 解压后）
 *       上限 {@link #MAX_BODY_BYTES} 字节，超限抛 IOException，防止恶意站点大响应/gzip 炸弹 OOM。</li>
 *   <li>解码：charset 参数（书源作者指定）无条件信任；其余在「声明的字符集
 *       （Content-Type &gt; body 前 32KB 内 meta charset 嗅探）→ UTF-8 → GB18030」
 *       候选里按替换符（U+FFFD）最少择优，防杂站谎报/漏报 charset 把 GBK 页
 *       按 UTF-8 硬解成乱码。GB2312 统一映射为 GBK 解码。</li>
 *   <li>HTTPS 一律装宽松 SSL（信任链 + 主机名放宽，{@link #relaxSsl}）：本类
 *       只服务书源内容请求，杂站证书不规范是常态；网络层 IOException 自动
 *       重试一次（本地校验/上限类错误除外）。</li>
 * </ul>
 * 本类会阻塞线程，请在后台线程调用。
 */
public final class Http {

    /** 常见安卓 Chrome UA。 */
    public static final String DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

    private static final int MAX_REDIRECTS = 5;
    private static final int SNIFF_BYTES = 32768;
    /** 响应体上限（解压后计数）：书源页面/接口正常远小于此值。 */
    static final int MAX_BODY_BYTES = 16 * 1024 * 1024;

    private static final Pattern META_CHARSET = Pattern.compile(
            "<meta[^>]+charset\\s*=\\s*[\"']?\\s*([A-Za-z0-9_\\-]+)", Pattern.CASE_INSENSITIVE);

    private Http() {
    }

    /** HTTP 响应结果。 */
    public static class Response {
        public int code;
        public String body;
        /** 跟随重定向后的最终 URL。 */
        public String finalUrl;
        /** 响应头（键为原始大小写，每键保留第一个值）；可能为空 map，永不为 null。 */
        public java.util.Map<String, String> headers = new java.util.LinkedHashMap<>();
    }

    /** GET 请求便捷方法。 */
    public static Response get(String url, Map<String, String> headers, int timeoutMs)
            throws IOException {
        return request(url, "GET", headers, null, null, timeoutMs);
    }

    // ------------------------------------------------------------------
    // 宽松 SSL（仅书源内容请求）
    // ------------------------------------------------------------------

    /**
     * 信任任意证书链的 TrustManager：杂站书源证书链不完整 / 自签是常态
     * （真机实测 CertPathValidatorException: Trust anchor not found），
     * Legado 生态通行做法即对书源请求放宽校验。本类只被书源引擎与封面
     * 加载使用，不影响 App 其他网络行为。
     */
    static final X509TrustManager PERMISSIVE_TRUST_MANAGER = new X509TrustManager() {
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) {
            // 放宽：不校验
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) {
            // 放宽：不校验
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    };

    /** 任意主机名均通过的校验器（与宽松信任链配套）。 */
    static final HostnameVerifier PERMISSIVE_HOSTNAME_VERIFIER = (hostname, session) -> true;

    private static volatile SSLSocketFactory permissiveFactory;

    /** 宽松 SSL 的 SocketFactory（懒加载单例）；构造失败返回 null（调用方退回默认）。 */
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

    /** 若连接是 HTTPS，给它装上宽松 SSL 配置；HTTP 连接与 null 直接跳过。 */
    public static void relaxSsl(HttpURLConnection conn) {
        if (conn instanceof HttpsURLConnection) {
            HttpsURLConnection https = (HttpsURLConnection) conn;
            SSLSocketFactory f = permissiveSslSocketFactory();
            if (f != null) {
                https.setSSLSocketFactory(f);
            }
            https.setHostnameVerifier(PERMISSIVE_HOSTNAME_VERIFIER);
        }
    }

    /**
     * 通用请求。
     *
     * @param url       请求地址
     * @param method    HTTP 方法（GET/POST/...），null 按 GET
     * @param headers   附加请求头，可为 null；含 User-Agent 时覆盖默认 UA
     * @param postBody  请求体，可为 null；非空时以 UTF-8 字节写出
     * @param charset   强制解码字符集，可为 null（走自动探测）
     * @param timeoutMs 连接与读取超时（毫秒），&lt;=0 按 15 秒
     */
    public static Response request(String url, String method, Map<String, String> headers,
                                   String postBody, String charset, int timeoutMs)
            throws IOException {
        try {
            return doRequest(url, method, headers, postBody, charset, timeoutMs);
        } catch (IOException e) {
            if (!isRetryable(e)) {
                throw e;
            }
            // 瞬时错误自动重试一次：杂站 TLS 握手/记录层错误（真机实测
            // BoringSSL BAD_DECRYPT、连接被重置）多为偶发，重开一条连接常可恢复。
            // 书源请求都是只读查询，重发无副作用。
            return doRequest(url, method, headers, postBody, charset, timeoutMs);
        }
    }

    /** 不值得重试的错误：本地校验/上限类，重发结果必然相同。 */
    private static boolean isRetryable(IOException e) {
        String m = e.getMessage();
        if (m == null) {
            return true;
        }
        return !m.contains("响应体超过上限") && !m.contains("响应读取总时长超时")
                && !m.contains("不支持的 URL 协议") && !m.contains("URL 为空");
    }

    private static Response doRequest(String url, String method, Map<String, String> headers,
                                      String postBody, String charset, int timeoutMs)
            throws IOException {
        if (timeoutMs <= 0) {
            timeoutMs = 15000;
        }
        checkScheme(url);
        String curUrl = url;
        String curMethod = (method == null || method.length() == 0) ? "GET" : method;
        String curBody = postBody;
        boolean autoFollow = "GET".equalsIgnoreCase(curMethod) || "HEAD".equalsIgnoreCase(curMethod);

        for (int hop = 0; ; hop++) {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(curUrl).openConnection();
                relaxSsl(conn);
                conn.setConnectTimeout(timeoutMs);
                conn.setReadTimeout(timeoutMs);
                conn.setInstanceFollowRedirects(autoFollow);
                conn.setRequestMethod(curMethod);
                conn.setRequestProperty("User-Agent", DEFAULT_UA);
                conn.setRequestProperty("Accept-Encoding", "gzip");
                if (headers != null) {
                    for (Map.Entry<String, String> e : headers.entrySet()) {
                        if (e.getKey() != null && e.getValue() != null) {
                            conn.setRequestProperty(e.getKey(), e.getValue());
                        }
                    }
                }
                if (curBody != null) {
                    byte[] bytes = curBody.getBytes("UTF-8");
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
                    // 响应头读取失败不影响正文
                }

                // 手动处理带 body 请求的重定向：301/302/303 转 GET；307/308 保持方法与 body
                if (!autoFollow && (code == 301 || code == 302 || code == 303
                        || code == 307 || code == 308)) {
                    String location = conn.getHeaderField("Location");
                    if (location != null && hop < MAX_REDIRECTS) {
                        curUrl = new URL(new URL(curUrl), location).toExternalForm();
                        checkScheme(curUrl);
                        if (code != 307 && code != 308) {
                            curMethod = "GET";
                            curBody = null;
                            autoFollow = true;
                        }
                        // 跳转前关闭响应流，避免连接悬挂（finally 还会 disconnect 兜底）
                        try {
                            InputStream es = conn.getErrorStream();
                            if (es != null) {
                                es.close();
                            }
                        } catch (Exception ignored) {
                            // 忽略
                        }
                        continue;
                    }
                }

                // 读体总时长上限：socket 读超时只是「单次 read 不活动超时」，慢速滴漏型
                // 服务器不断吐字节就能把一条连接拖到无限长（1.0.1 修复）。按本次超时
                // 的 3 倍（至少 30 秒）给整段读体设绝对截止期，超期直接断开报错。
                long bodyDeadlineMs = System.currentTimeMillis()
                        + Math.max(30_000L, timeoutMs * 3L);
                byte[] raw = readBody(conn, code, bodyDeadlineMs);
                Response resp = new Response();
                resp.code = code;
                resp.finalUrl = conn.getURL().toExternalForm();
                resp.body = decode(raw, charset, conn.getContentType());
                resp.headers = respHeaders;
                return resp;
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }
    }

    /** 读取响应字节：2xx/3xx 读 input stream，其余读 error stream；处理 gzip。
     *  deadlineMs 为整段读体的绝对截止期（慢速滴漏防护），超期抛 IOException。 */
    private static byte[] readBody(HttpURLConnection conn, int code, long deadlineMs) throws IOException {
        InputStream in = null;
        try {
            if (code >= 200 && code < 400) {
                in = conn.getInputStream();
            } else {
                in = conn.getErrorStream();
                if (in == null) {
                    // 某些错误响应没有 error stream，退回 input stream 尝试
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
            if (encoding != null && encoding.toLowerCase(Locale.ROOT).contains("gzip")) {
                in = new GZIPInputStream(in);
            }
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
            return baos.toByteArray();
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                    // 忽略关闭异常
                }
            }
        }
    }

    /**
     * 决定字符集并解码，永不抛异常（包内可见以便 JVM 自测直接覆盖）。
     *
     * <p>策略：显式 charset 参数（书源作者在 URL 选项中指定）无条件信任；
     * 其余情况在「声明的字符集（Content-Type &gt; meta 嗅探）→ UTF-8 → GB18030」
     * 候选里按声明优先顺序取宽容解码后替换符（U+FFFD）最少者（先命中零替换符
     * 即胜出）。杂站谎报 / 漏报 charset 是常态（标 UTF-8 实为 GBK、无任何声明
     * 的 GBK 页），只信声明会把 GBK 字节按 UTF-8 硬解成满屏乱码；UTF-8 与
     * GB18030 互解对方字节几乎必然产生大量替换符，故按替换符计数择优可靠。
     * 已知局限：Big5 等小众编码在无声明时可能被 GB18030「无替换符地」解错，
     * 与 Legado 同类实现一致，靠声明 / 显式参数兜底。</p>
     */
    static String decode(byte[] raw, String charsetParam, String contentType) {
        if (raw == null || raw.length == 0) {
            return "";
        }
        if (charsetParam != null && charsetParam.trim().length() > 0) {
            return decodeLenient(raw, normalize(charsetParam));
        }
        String declared = charsetFromContentType(contentType);
        if (declared == null) {
            declared = sniffMetaCharset(raw);
        }
        List<String> candidates = new ArrayList<>();
        if (declared != null) {
            candidates.add(normalize(declared));
        }
        candidates.add("UTF-8");
        candidates.add("GB18030");
        String best = null;
        int bestBad = Integer.MAX_VALUE;
        for (String cs : candidates) {
            String s;
            try {
                s = new String(raw, cs);
            } catch (Exception e) {
                continue; // 字符集不受支持：跳过该候选
            }
            int bad = countReplacement(s);
            if (bad == 0) {
                return s; // 声明优先：先命中的零替换符候选直接胜出
            }
            if (bad < bestBad) {
                bestBad = bad;
                best = s;
            }
        }
        return best != null ? best : new String(raw);
    }

    /** 按指定字符集宽容解码；字符集不受支持时退回 UTF-8。 */
    private static String decodeLenient(byte[] raw, String cs) {
        try {
            return new String(raw, cs);
        } catch (Exception e) {
            try {
                return new String(raw, "UTF-8");
            } catch (Exception e2) {
                return new String(raw);
            }
        }
    }

    /** 统计宽容解码产物中的替换符个数（解码错误程度的代理指标）。 */
    private static int countReplacement(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '�') {
                n++;
            }
        }
        return n;
    }

    /** GB2312 映射为 GBK（GBK 是其超集，解码更全）。 */
    private static String normalize(String cs) {
        String t = cs.trim();
        if ("GB2312".equalsIgnoreCase(t) || "GB_2312-80".equalsIgnoreCase(t)
                || "x-gbk".equalsIgnoreCase(t)) {
            return "GBK";
        }
        return t;
    }

    private static String charsetFromContentType(String contentType) {
        if (contentType == null) {
            return null;
        }
        for (String part : contentType.split(";")) {
            String p = part.trim();
            if (p.toLowerCase(Locale.ROOT).startsWith("charset=")) {
                String v = p.substring("charset=".length()).trim();
                if (v.startsWith("\"") && v.endsWith("\"") && v.length() >= 2) {
                    v = v.substring(1, v.length() - 1);
                }
                return v.length() == 0 ? null : v;
            }
        }
        return null;
    }

    /** 在 body 前 32KB 内嗅探 HTML meta charset（先按 ISO-8859-1 读字节再匹配）。 */
    private static String sniffMetaCharset(byte[] raw) {
        if (raw == null || raw.length == 0) {
            return null;
        }
        try {
            int len = Math.min(raw.length, SNIFF_BYTES);
            String head = new String(raw, 0, len, "ISO-8859-1");
            Matcher m = META_CHARSET.matcher(head);
            if (m.find()) {
                return m.group(1);
            }
        } catch (Exception ignored) {
            // 嗅探失败不影响主流程
        }
        return null;
    }

    /** 只允许 http/https，避免 file:/jar: 等协议让强转 HttpURLConnection 抛 ClassCastException。 */
    private static void checkScheme(String url) throws IOException {
        if (url == null) {
            throw new IOException("URL 为空");
        }
        String u = url.trim();
        int colon = u.indexOf(':');
        String scheme = colon > 0 ? u.substring(0, colon) : "";
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            throw new IOException("不支持的 URL 协议: " + scheme);
        }
    }
}
