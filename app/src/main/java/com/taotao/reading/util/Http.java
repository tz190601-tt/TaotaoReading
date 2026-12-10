package com.taotao.reading.util;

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
    /** 响应体上限（解压后计数）：书源页面/接口正常远小于此值。 */
    static final int MAX_BODY_BYTES = 16 * 1024 * 1024;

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

    /**
     * GET（带解码 charset 与 Cookie 归属源）。v1.1.2 新增：旧 GET 签名把
     * URL 选项的 charset 丢在门外，是 GBK 站搜索/发现乱码的直接原因。
     *
     * @param cookieKey 归属书源的 bookSourceUrl，非空时自动带该源 Cookie
     *                  并吸收响应 Set-Cookie；null 表示不使用 Cookie
     */
    public static Response get(String url, Map<String, String> headers, int timeoutMs,
                               String charset, String cookieKey)
            throws IOException {
        return request(url, "GET", headers, null, charset, timeoutMs, cookieKey);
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
        return request(url, method, headers, postBody, charset, timeoutMs, null);
    }

    /** 通用请求（带 Cookie 归属源版本）；重试语义与无 Cookie 版一致。 */
    public static Response request(String url, String method, Map<String, String> headers,
                                   String postBody, String charset, int timeoutMs,
                                   String cookieKey)
            throws IOException {
        try {
            return doRequest(url, method, headers, postBody, charset, timeoutMs, cookieKey);
        } catch (IOException e) {
            // v2.3.19 审查 H7：非幂等方法不自动重试——POST 在服务端已
            // 处理后超时会重复提交。仅 GET/HEAD 重试一次。
            boolean idempotent = method == null || method.isEmpty()
                    || "GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method);
            if (!idempotent || !isRetryable(e)) {
                throw e;
            }
            return doRequest(url, method, headers, postBody, charset, timeoutMs, cookieKey);
        }
    }

    private static String hostOf(String url) {
        try {
            return new URL(url).getHost();
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isCredentialHeader(String name) {
        return "Authorization".equalsIgnoreCase(name)
                || "Cookie".equalsIgnoreCase(name)
                || "Proxy-Authorization".equalsIgnoreCase(name);
    }

    /** header 名只允许 token 字符，非法返回 null（丢弃该头）。 */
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

    /** header 值含 CR/LF/NUL 直接丢弃（防请求走私与运行时异常）。 */
    public static String sanitizeHeaderValue(String value) {
        if (value == null) return null;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\r' || c == '\n' || c == 0) return null;
        }
        return value;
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
                                      String postBody, String charset, int timeoutMs,
                                      String cookieKey)
            throws IOException {
        if (timeoutMs <= 0) {
            timeoutMs = 15000;
        }
        checkScheme(url);
        String curUrl = url;
        String originHost = hostOf(url);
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
                // v2.3.19 审查 M1/M2：跨 host 重定向不带 Authorization/Cookie
                // 等凭据头；野 header 名/值含 CR/LF 等非法字符直接丢弃，
                // 防 setRequestProperty 抛运行时异常穿透引擎。
                boolean sameHost = originHost != null
                        && originHost.equalsIgnoreCase(hostOf(curUrl));
                if (headers != null) {
                    for (Map.Entry<String, String> e : headers.entrySet()) {
                        if (e.getKey() == null || e.getValue() == null) continue;
                        if (!sameHost && isCredentialHeader(e.getKey())) continue;
                        String name = sanitizeHeaderName(e.getKey());
                        String value = sanitizeHeaderValue(e.getValue());
                        if (name == null || value == null) continue;
                        conn.setRequestProperty(name, value);
                    }
                }
                // v1.1.2：per-source Cookie——调用方未显式给 Cookie 头时，
                // 自动带上该源已存的 Cookie（登录态靠它续上）。
                if (cookieKey != null && sameHost && !hasHeader(headers, "Cookie")) {
                    String cookie = SourceCookies.headerFor(cookieKey);
                    if (!cookie.isEmpty()) {
                        conn.setRequestProperty("Cookie", cookie);
                    }
                }
                if (curBody != null) {
                    // v1.1.2：POST body 按源声明的 charset 编码（GBK 站的搜索
                    // 表单按 UTF-8 提交会搜不到/乱码，Legado 同此语义）。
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
                    // 响应头读取失败不影响正文
                }
                // v1.1.2：吸收本跳的 Set-Cookie（含重定向中间跳，登录跳转链
                // 常在中间跳种 Cookie）。getHeaderFields 里 Set-Cookie 可能
                // 有多条，respHeaders 只留第一条，故单独取全量列表。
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
                            SourceCookies.absorbSetCookies(cookieKey, setCookies);
                        }
                    } catch (Exception ignored) {
                        // Cookie 吸收失败不影响正文
                    }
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
            // gzip：整段读全后再统一解压——多成员 gzip（服务端分段 flush 时
            // 产生，浏览器/curl 都会读全成员）用单个 GZIPInputStream 只读得到
            // 第一个成员，后段正文会静默丢失，故走 gunzipAll 逐成员解。
            return gunzipAll(baos.toByteArray(), deadlineMs);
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
     * 解压 gzip 响应体，读全全部串联成员（包内可见以便 JVM 自测）。
     *
     * <p>gzip 格式允许把多段独立成员串联成一个响应（IIS/ASP.NET 分段
     * flush 时会出现），浏览器与 curl 都按全成员解压；
     * {@code GZIPInputStream} 只解第一个成员就报 EOF，后段正文静默丢失。
     * 这里逐成员用裸 {@link Inflater} 解压，靠 {@code getRemaining()}
     * 精确定位成员边界（含 8 字节 CRC/ISIZE 尾）。数据不以 gzip 魔数
     * 开头时抛 IOException（与旧行为一致，不把坏数据当正文）；
     * 成员中途截断时保留已解出的部分，让上层解析尽力而为。
     */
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
                        // 需要更多输入（成员被截断）或字典：保留已解出部分收尾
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
                pos = pos + headerLen + consumed + 8; // +8：CRC32 + ISIZE 尾
            } finally {
                inf.end();
            }
        }
        return out.toByteArray();
    }

    /** 计算 gzip 成员头长度（定长 10 字节 + FEXTRA/FNAME/FCOMMENT/FHCRC 可选段），损坏返回 -1。 */
    private static int gzipHeaderLength(byte[] data, int off) {
        if (off + 10 > data.length) {
            return -1;
        }
        if (data[off + 2] != 8) { // CM=deflate
            return -1;
        }
        int flg = data[off + 3] & 0xFF;
        int p = off + 10;
        if ((flg & 0x04) != 0) { // FEXTRA
            if (p + 2 > data.length) {
                return -1;
            }
            int xlen = (data[p] & 0xFF) | ((data[p + 1] & 0xFF) << 8);
            p += 2 + xlen;
            if (p > data.length) {
                return -1;
            }
        }
        if ((flg & 0x08) != 0) { // FNAME
            while (p < data.length && data[p] != 0) {
                p++;
            }
            p++;
            if (p > data.length) {
                return -1;
            }
        }
        if ((flg & 0x10) != 0) { // FCOMMENT
            while (p < data.length && data[p] != 0) {
                p++;
            }
            p++;
            if (p > data.length) {
                return -1;
            }
        }
        if ((flg & 0x02) != 0) { // FHCRC
            p += 2;
            if (p > data.length) {
                return -1;
            }
        }
        return p - off;
    }

    /**
     * 解码入口（包内可见以便 JVM 自测）。v1.1.2 起实现收敛到
     * {@link com.taotao.reading.source.CharsetDecider}：优先级
     * 强制 charset → Content-Type → meta → 字节嗅探，且任一候选解出
     * 大量 U+FFFD 时自动换编码重试取最少替换符者。
     */
    static String decode(byte[] raw, String charsetParam, String contentType) {
        return com.taotao.reading.source.CharsetDecider.decode(raw, charsetParam, contentType);
    }

    /** headers map 是否已含某头（大小写不敏感）。 */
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
