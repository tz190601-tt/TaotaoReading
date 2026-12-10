package com.taotao.reading.source;

import com.taotao.reading.util.Json;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 字符集判定与解码（纯类，JVM 可测）。v1.1.2 新增。
 *
 * <p>背景：tickmao 等书源包里大量站点是 GBK 编码，且 charset 只声明在
 * URL 选项（{@code url,{...,"charset":"gbk"}}）里。旧链路的问题不在解码器
 * 本身，而在「选项里的 charset 传不到抓取层」：搜索 GET 丢弃 charset、
 * 详情/目录/正文压根不解析 URL 选项。本类把判定逻辑收成一处，抓取各路径
 * 统一调用。</p>
 *
 * <p>解码优先级：①调用方给的强制 charset（来自 URL 选项）→ ②响应头
 * Content-Type → ③HTML meta 声明 → ④字节嗅探（BOM / 严格 UTF-8 校验，
 * 失败回退 GBK）。任一路径解出的文本若含大量替换符 U+FFFD（判错信号），
 * 自动换候选编码重试，取替换符最少者——这是正文显示的最后兜底。</p>
 */
public final class CharsetDecider {

    private static final int SNIFF_BYTES = 32768;
    private static final Pattern META_CHARSET = Pattern.compile(
            "<meta[^>]+charset\\s*=\\s*[\"']?\\s*([A-Za-z0-9_\\-]+)", Pattern.CASE_INSENSITIVE);

    private CharsetDecider() {
    }

    // ------------------------------------------------------------------
    // URL 选项解析（Legado 的 url,{...} 后缀）
    // ------------------------------------------------------------------

    /** URL 选项解析结果：剥掉选项后缀的干净 URL + 选项字段。 */
    public static final class UrlOptions {
        public String url = "";
        public String charset;
        public String method;
        public String body;
        /** Legado 的 {"webView":true} 选项（v2.2.8）：该页需用 WebView 抓取。 */
        public boolean webView;
        public Map<String, String> headers = new LinkedHashMap<>();
    }

    /**
     * 解析 Legado 风格的 {@code url,{选项JSON}}：无合法选项后缀时原样返回
     * （charset/method/body 为 null）。选项 JSON 非法时同样按无选项处理，
     * 与引擎既有容错口径一致。
     */
    public static UrlOptions parseUrlOptions(String rawUrl) {
        UrlOptions out = new UrlOptions();
        if (rawUrl == null) {
            out.url = "";
            return out;
        }
        String raw = rawUrl.trim();
        out.url = raw;
        int optIdx = raw.indexOf(",{");
        if (optIdx <= 0 || !raw.endsWith("}")) {
            return out;
        }
        try {
            Map<String, Object> opt = Json.asObject(Json.parse(raw.substring(optIdx + 1)));
            String cs = Json.getString(opt, "charset", "");
            if (!cs.isEmpty()) {
                out.charset = cs;
            }
            String m = Json.getString(opt, "method", "");
            if (!m.isEmpty()) {
                out.method = m.toUpperCase(Locale.ROOT);
            }
            String b = Json.getString(opt, "body", "");
            if (!b.isEmpty()) {
                out.body = b;
            }
            out.webView = Json.getBool(opt, "webView", false);
            Object headers = opt.get("headers");
            if (headers instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> hm = (Map<String, Object>) headers;
                for (Map.Entry<String, Object> e : hm.entrySet()) {
                    if (e.getKey() != null) {
                        out.headers.put(e.getKey(), Json.asString(e.getValue(), ""));
                    }
                }
            }
            out.url = raw.substring(0, optIdx);
        } catch (RuntimeException ignored) {
            // 选项 JSON 非法：按无选项处理，url 保持原样
            out.url = raw;
            out.charset = null;
            out.method = null;
            out.body = null;
            out.webView = false;
            out.headers.clear();
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 声明提取
    // ------------------------------------------------------------------

    /** GB2312 等别名统一映射（GBK 是 GB2312 超集，解码更全）。 */
    public static String normalize(String cs) {
        if (cs == null) {
            return null;
        }
        String t = cs.trim();
        if (t.isEmpty()) {
            return null;
        }
        if ("GB2312".equalsIgnoreCase(t) || "GB_2312-80".equalsIgnoreCase(t)
                || "x-gbk".equalsIgnoreCase(t)) {
            return "GBK";
        }
        return t;
    }

    /** 从 Content-Type 头提取 charset，无则 null。 */
    public static String charsetFromContentType(String contentType) {
        if (contentType == null) {
            return null;
        }
        for (String part : contentType.split(";")) {
            String p = part.trim();
            if (p.toLowerCase(Locale.ROOT).startsWith("charset=")) {
                String v = p.substring("charset=".length()).trim();
                if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) {
                    v = v.substring(1, v.length() - 1);
                }
                return v.isEmpty() ? null : v;
            }
        }
        return null;
    }

    /** 在 body 前 32KB 内嗅探 HTML meta charset（字节按 ISO-8859-1 读）。 */
    public static String charsetFromMeta(byte[] raw) {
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

    /** 字节嗅探：BOM 优先；其余做严格 UTF-8 校验，通过→UTF-8，失败→GBK。 */
    public static String sniff(byte[] raw) {
        if (raw == null || raw.length == 0) {
            return "UTF-8";
        }
        if (raw.length >= 3 && (raw[0] & 0xFF) == 0xEF
                && (raw[1] & 0xFF) == 0xBB && (raw[2] & 0xFF) == 0xBF) {
            return "UTF-8";
        }
        if (raw.length >= 2 && (raw[0] & 0xFF) == 0xFE && (raw[1] & 0xFF) == 0xFF) {
            return "UTF-16BE";
        }
        if (raw.length >= 2 && (raw[0] & 0xFF) == 0xFF && (raw[1] & 0xFF) == 0xFE) {
            return "UTF-16LE";
        }
        return isStrictUtf8(raw) ? "UTF-8" : "GBK";
    }

    /** 严格 UTF-8 校验（解码器 REPORT 模式，任一非法序列即失败）。 */
    public static boolean isStrictUtf8(byte[] raw) {
        if (raw == null) {
            return false;
        }
        try {
            StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(raw));
            return true;
        } catch (CharacterCodingException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------
    // 解码（优先级链 + U+FFFD 兜底重试）
    // ------------------------------------------------------------------

    /** 统计替换符 U+FFFD 个数（解码错误程度的代理指标）。 */
    public static int countReplacement(String s) {
        if (s == null) {
            return 0;
        }
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '�') {
                n++;
            }
        }
        return n;
    }

    /**
     * 按优先级链解码，永不抛异常。
     *
     * @param forcedCharset URL 选项声明的 charset（最高优先级，可为 null）
     * @param contentType   响应头 Content-Type（可为 null）
     */
    public static String decode(byte[] raw, String forcedCharset, String contentType) {
        if (raw == null || raw.length == 0) {
            return "";
        }
        // 候选顺序 = 优先级：强制 > Content-Type > meta > 嗅探 > UTF-8 > GB18030
        List<String> candidates = new ArrayList<>();
        addCandidate(candidates, forcedCharset);
        addCandidate(candidates, charsetFromContentType(contentType));
        addCandidate(candidates, charsetFromMeta(raw));
        addCandidate(candidates, sniff(raw));
        addCandidate(candidates, "UTF-8");
        addCandidate(candidates, "GB18030");

        String first = null;
        String best = null;
        int bestBad = Integer.MAX_VALUE;
        for (String cs : candidates) {
            String s = tryDecode(raw, cs);
            if (s == null) {
                continue; // 字符集不受支持
            }
            if (first == null) {
                first = s;
            }
            int bad = countReplacement(s);
            // v2.3.19 审查 M17：源作者强制声明的 charset 只要替换符极少
            // （个别坏字节/正文 legit 含 U+FFFD）就直接采用，不让 GB18030
            // 以「零替换符乱码」推翻声明（疑与 GBK 源搜索为 0 相关）
            if (forcedCharset != null && s == first
                    && bad <= Math.max(2, s.length() / 1000)) {
                return s;
            }
            if (bad == 0) {
                // 最高优先级候选零替换符即胜出（正常路径不被低优先级候选干扰）；
                // 若高优先级候选有替换符，后面的候选零替换符同样在此胜出，
                // 这正是「判错自动换编码重试」的兜底。
                return s;
            }
            if (bad < bestBad) {
                bestBad = bad;
                best = s;
            }
        }
        if (best != null) {
            return best;
        }
        return first != null ? first : new String(raw, StandardCharsets.UTF_8);
    }

    private static void addCandidate(List<String> list, String cs) {
        String n = normalize(cs);
        if (n == null) {
            return;
        }
        for (String existing : list) {
            if (existing.equalsIgnoreCase(n)) {
                return;
            }
        }
        // GBK 与 GB18030 解码结果对常见中文一致，保留先出现者即可
        list.add(n);
    }

    private static String tryDecode(byte[] raw, String cs) {
        try {
            return new String(raw, Charset.forName(cs));
        } catch (Exception e) {
            return null;
        }
    }

    /** 按指定 charset 做表单编码（搜索关键词提交用）；charset 为空按 UTF-8。 */
    public static String encodeFormValue(String value, String charset) {
        if (value == null) {
            return "";
        }
        String cs = normalize(charset);
        try {
            return URLEncoder.encode(value, cs == null ? "UTF-8" : cs).replace("+", "%20");
        } catch (UnsupportedEncodingException | RuntimeException e) {
            try {
                return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
            } catch (UnsupportedEncodingException e2) {
                return value;
            }
        }
    }
}
