package com.taotao.wanxiang.source;

import com.taotao.wanxiang.util.Json;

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

public final class CharsetDecider {

    private static final int SNIFF_BYTES = 32768;
    private static final Pattern META_CHARSET = Pattern.compile(
            "<meta[^>]+charset\\s*=\\s*[\"']?\\s*([A-Za-z0-9_\\-]+)", Pattern.CASE_INSENSITIVE);

    private CharsetDecider() {
    }

    public static final class UrlOptions {
        public String url = "";
        public String charset;
        public String method;
        public String body;

        public boolean webView;
        public Map<String, String> headers = new LinkedHashMap<>();
    }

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

            out.url = raw;
            out.charset = null;
            out.method = null;
            out.body = null;
            out.webView = false;
            out.headers.clear();
        }
        return out;
    }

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

        }
        return null;
    }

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

    public static String decode(byte[] raw, String forcedCharset, String contentType) {
        if (raw == null || raw.length == 0) {
            return "";
        }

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
                continue;
            }
            if (first == null) {
                first = s;
            }
            int bad = countReplacement(s);

            if (forcedCharset != null && s == first
                    && bad <= Math.max(2, s.length() / 1000)) {
                return s;
            }
            if (bad == 0) {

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

        list.add(n);
    }

    private static String tryDecode(byte[] raw, String cs) {
        try {
            return new String(raw, Charset.forName(cs));
        } catch (Exception e) {
            return null;
        }
    }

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
