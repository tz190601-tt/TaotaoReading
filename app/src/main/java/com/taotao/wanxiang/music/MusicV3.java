package com.taotao.wanxiang.music;

import com.taotao.wanxiang.util.ChineseConvert;
import com.taotao.wanxiang.util.Json;
import com.taotao.wanxiang.util.SearchText;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class MusicV3 {

    public static final long EXPIRY_MARGIN_MS = 60000L;
    public static final long SEARCH_DEADLINE_MS = 10000L;

    private static final String[] DANGEROUS_KEYS = {
            "headers", "header", "script", "js", "javascript", "cookie",
            "cookies", "authorization", "token", "password", "passwd",
            "secret", "auth", "credential", "credentials", "apikey",
            "sessionid", "bearer", "privatekey", "oauth",
    };

    private static final String[] DANGEROUS_CONTAINS = {
            "cookie", "authorization", "authenticat", "password", "passwd",
            "secret", "apikey", "privatekey", "sessionid", "sessionkey",
            "bearer", "credential", "accesskey", "javascript",
    };

    private static final String[] DANGEROUS_SUFFIXES = {
            "token", "auth", "header", "headers",
    };

    private static final String[] DANGEROUS_PREFIX_TAILS = {
            "id", "value", "key", "code", "string", "url", "text",
            "content", "data",
    };

    private static final String[][] VERSION_TAGS = {
            {"live", "live", "现场", "現場", "演唱会", "演唱會"},
            {"cover", "翻唱", "cover"},
            {"remix", "remix", "混音", "重制", "重製", "remaster"},
            {"instrumental", "伴奏", "纯音乐", "純音樂", "instrumental", "karaoke"},
            {"duet", "合唱", "对唱", "對唱", "duet", "feat"},
            {"acoustic", "不插电", "不插電", "acoustic"},
            {"demo", "demo", "试听", "試聽", "preview"},
    };

    private MusicV3() {}

    public static final class Operation {
        public String method = "GET";
        public String path = "";
        public final LinkedHashMap<String, Object> params = new LinkedHashMap<>();
    }

    public static boolean dangerousKey(String key) {
        if (key == null) return false;
        String k = normalizeKey(key);
        if (k.isEmpty()) return false;
        for (String d : DANGEROUS_KEYS) {
            if (k.equals(d)) return true;
        }
        for (String d : DANGEROUS_CONTAINS) {
            if (k.contains(d)) return true;
        }
        for (String d : DANGEROUS_SUFFIXES) {
            if (k.length() > d.length() && k.endsWith(d)) return true;
        }
        for (String prefix : new String[]{"token", "auth", "script"}) {
            if (k.startsWith(prefix) && k.length() > prefix.length()) {
                String tail = k.substring(prefix.length());
                for (String d : DANGEROUS_PREFIX_TAILS) {
                    if (tail.equals(d)) return true;
                }
            }
        }
        return false;
    }

    private static String normalizeKey(String key) {
        String lower = key.trim().toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (Character.isLetterOrDigit(c)) sb.append(c);
        }
        return sb.toString();
    }

    public static String findDangerousKey(Object node) {
        if (node instanceof Map) {
            for (Map.Entry<?, ?> e : ((Map<?, ?>) node).entrySet()) {
                String key = String.valueOf(e.getKey());
                if (dangerousKey(key)) return key;
                String nested = findDangerousKey(e.getValue());
                if (nested != null) return nested;
            }
        } else if (node instanceof List) {
            for (Object item : (List<?>) node) {
                String nested = findDangerousKey(item);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    public static Map<String, Operation> parseOperations(Object node,
                                                         String[] errorOut) {
        Map<String, Operation> out = new LinkedHashMap<>();
        Map<String, Object> map = Json.asObject(node);
        if (map.isEmpty()) {
            errorOut[0] = "operations 必须是对象";
            return null;
        }
        for (String name : map.keySet()) {
            if (!"search".equals(name) && !"resolve".equals(name)) {
                errorOut[0] = "operations 只支持 search/resolve，不支持 " + name;
                return null;
            }
        }
        for (String name : new String[]{"search", "resolve"}) {
            if (!map.containsKey(name)) continue;
            Map<String, Object> item = Json.asObject(map.get(name));
            if (item.isEmpty()) {
                errorOut[0] = "operations." + name + " 必须是对象";
                return null;
            }
            for (String key : item.keySet()) {
                if (!"method".equals(key) && !"path".equals(key)
                        && !"params".equals(key)) {
                    errorOut[0] = "operations." + name + " 不支持字段 " + key;
                    return null;
                }
            }
            Operation op = new Operation();
            op.method = Json.getString(item, "method", "GET").trim()
                    .toUpperCase(Locale.ROOT);
            if (!"GET".equals(op.method) && !"POST".equals(op.method)) {
                errorOut[0] = "operations." + name + ".method 只能是 GET 或 POST";
                return null;
            }
            op.path = Json.getString(item, "path", "").trim();
            String pathError = validatePath(op.path, name);
            if (pathError != null) {
                errorOut[0] = pathError;
                return null;
            }
            if (item.get("params") != null) {
                Map<String, Object> params = Json.asObject(item.get("params"));
                if (params.isEmpty() && !(item.get("params") instanceof Map)) {
                    errorOut[0] = "operations." + name + ".params 必须是对象";
                    return null;
                }
                if (params.size() > 32) {
                    errorOut[0] = "operations." + name + ".params 超过 32 项";
                    return null;
                }
                for (Map.Entry<String, Object> e : params.entrySet()) {
                    String key = e.getKey();
                    if (!key.matches("[A-Za-z0-9_-]{1,64}")) {
                        errorOut[0] = "operations." + name + ".params 键名无效: " + key;
                        return null;
                    }
                    Object value = e.getValue();
                    if (!(value instanceof String) && !(value instanceof Number)
                            && !(value instanceof Boolean)) {
                        errorOut[0] = "operations." + name + ".params." + key
                                + " 只能是字符串/数字/布尔";
                        return null;
                    }
                    if (value instanceof String) {
                        String placeholderError = validatePlaceholders(
                                (String) value, name);
                        if (placeholderError != null) {
                            errorOut[0] = placeholderError;
                            return null;
                        }
                        if (((String) value).length() > 512) {
                            errorOut[0] = "operations." + name + ".params." + key
                                    + " 过长";
                            return null;
                        }
                    }
                    if (value instanceof Number) {
                        double d = ((Number) value).doubleValue();
                        if (Double.isNaN(d) || Double.isInfinite(d)) {
                            errorOut[0] = "operations." + name + ".params." + key
                                    + " 数字无效";
                            return null;
                        }
                    }
                    op.params.put(key, value);
                }
            }
            out.put(name, op);
        }
        if (!out.containsKey("search")) {
            errorOut[0] = "operations 缺少 search";
            return null;
        }
        return out;
    }

    private static String validatePath(String path, String name) {
        if (path == null || path.isEmpty()) {
            return "operations." + name + ".path 不能为空";
        }
        if (path.length() > 512) return "operations." + name + ".path 过长";
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")
                || path.startsWith("//")) {
            return "operations." + name + ".path 只能是同源相对路径";
        }
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c <= ' ' || c == 0x7F || c == '\\' || c == '#') {
                return "operations." + name + ".path 含非法字符";
            }
        }
        return validatePlaceholders(path, name);
    }

    private static String validatePlaceholders(String text, String name) {
        int i = 0;
        while (i < text.length()) {
            int open = text.indexOf('{', i);
            int close = text.indexOf('}', i);
            if (open < 0 && close < 0) return null;
            if (open < 0 || close < open) {
                return "operations." + name + " 占位符格式无效";
            }
            String token = text.substring(open + 1, close);
            if (!"query".equals(token) && !"page".equals(token)
                    && !"id".equals(token)) {
                return "operations." + name + " 不支持占位符 {" + token + "}";
            }
            i = close + 1;
        }
        return null;
    }

    public static String operationsToJson(Map<String, Operation> operations) {
        Map<String, Object> root = new LinkedHashMap<>();
        for (Map.Entry<String, Operation> e : operations.entrySet()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("method", e.getValue().method);
            item.put("path", e.getValue().path);
            if (!e.getValue().params.isEmpty()) {
                item.put("params", new LinkedHashMap<>(e.getValue().params));
            }
            root.put(e.getKey(), item);
        }
        return Json.stringify(root);
    }

    public static Map<String, Operation> operationsFromJson(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        try {
            String[] error = new String[1];
            return parseOperations(Json.parse(text), error);
        } catch (Exception e) {
            return null;
        }
    }

    public static Operation operation(MusicSource source, String name) {
        if (source == null || source.protocolVersion != 3) return null;
        Map<String, Operation> ops = operationsFromJson(source.operationsJson);
        return ops == null ? null : ops.get(name);
    }

    public static boolean hasResolve(MusicSource source) {
        if (source == null) return false;
        if (source.protocolVersion == 3) return operation(source, "resolve") != null;
        return source.play != null && !source.play.trim().isEmpty();
    }

    public static Map<String, Object> bindParams(Operation op, String query,
                                                 int page, String id) {
        Map<String, Object> bound = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : op.params.entrySet()) {
            Object value = e.getValue();
            if (value instanceof String) {
                String text = (String) value;
                if ("{query}".equals(text)) {
                    bound.put(e.getKey(), query == null ? "" : query);
                } else if ("{page}".equals(text)) {
                    bound.put(e.getKey(), Math.max(1, page));
                } else if ("{id}".equals(text)) {
                    bound.put(e.getKey(), id == null ? "" : id);
                } else {
                    bound.put(e.getKey(), text
                            .replace("{query}", query == null ? "" : query)
                            .replace("{page}", String.valueOf(Math.max(1, page)))
                            .replace("{id}", id == null ? "" : id));
                }
            } else if (value instanceof Number) {
                double d = ((Number) value).doubleValue();
                if (d == Math.floor(d) && Math.abs(d) < 1e15) {
                    bound.put(e.getKey(), (long) d);
                } else {
                    bound.put(e.getKey(), d);
                }
            } else {
                bound.put(e.getKey(), value);
            }
        }
        return bound;
    }

    public static String buildOperationUrl(MusicSource source, Operation op,
                                           String query, int page, String id) {
        String path = op.path
                .replace("{query}", MusicLogic.encode(query == null ? "" : query))
                .replace("{page}", String.valueOf(Math.max(1, page)))
                .replace("{id}", MusicLogic.encode(id == null ? "" : id));
        String url = MusicLogic.joinUrl(source.baseUrl, path);
        if ("GET".equals(op.method) && !op.params.isEmpty()) {
            Map<String, Object> bound = bindParams(op, query, page, id);
            StringBuilder sb = new StringBuilder(url);
            sb.append(url.contains("?") ? '&' : '?');
            boolean first = true;
            for (Map.Entry<String, Object> e : bound.entrySet()) {
                if (!first) sb.append('&');
                first = false;
                sb.append(MusicLogic.encode(e.getKey())).append('=')
                        .append(MusicLogic.encode(String.valueOf(e.getValue())));
            }
            url = sb.toString();
        }
        return url;
    }

    public static String describeOperations(MusicSource source) {
        Map<String, Operation> ops = operationsFromJson(source.operationsJson);
        if (ops == null) return "";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Operation> e : ops.entrySet()) {
            if (sb.length() > 0) sb.append("，");
            sb.append(e.getKey()).append(' ').append(e.getValue().method)
                    .append(' ').append(e.getValue().path);
        }
        return sb.toString();
    }

    public static boolean expiredOrNear(long expiresAtMs, long nowMs) {
        return expiresAtMs > 0 && expiresAtMs - nowMs <= EXPIRY_MARGIN_MS;
    }

    public static final int DECIDE_DIRECT = 0;
    public static final int DECIDE_REFRESH = 1;
    public static final int DECIDE_FAIL_EXPIRED = 2;

    public static int decideResolve(boolean hasEndpoint, boolean hasDirect,
                                    boolean directKnownExpiredOrNear,
                                    boolean directKnownBad) {
        if (hasDirect && !directKnownExpiredOrNear && !directKnownBad) {
            return DECIDE_DIRECT;
        }
        if (hasEndpoint) return DECIDE_REFRESH;
        if (hasDirect) return DECIDE_FAIL_EXPIRED;
        return DECIDE_FAIL_EXPIRED;
    }

    public static boolean mayFallbackToDirect(boolean directKnownExpiredOrNear,
                                              boolean directKnownBad) {
        return !directKnownExpiredOrNear && !directKnownBad;
    }

    public static final int MEDIA_AUDIO = 0;
    public static final int MEDIA_INVALID = 1;
    public static final int MEDIA_RATE_LIMITED = 2;
    public static final int MEDIA_PREVIEW = 3;
    public static final int MEDIA_MANIFEST = 4;

    public static int classifyMedia(int status, String contentType, byte[] body,
                                    String playKind) {
        if (status == 429) return MEDIA_RATE_LIMITED;
        if (status / 100 != 2) return MEDIA_INVALID;
        if (body == null || body.length < 4) return MEDIA_INVALID;
        String head = new String(body, 0, Math.min(body.length, 512),
                StandardCharsets.UTF_8).replace("\uFEFF", "").trim()
                .toLowerCase(Locale.ROOT);
        String ct = contentType == null ? ""
                : contentType.toLowerCase(Locale.ROOT);
        if (ct.contains("text/html") || head.startsWith("<!doctype")
                || head.startsWith("<html") || head.startsWith("<head")
                || head.startsWith("<?xml")) {
            return MEDIA_INVALID;
        }
        if (ct.contains("application/json") || head.startsWith("{")
                || head.startsWith("[")) {
            return MEDIA_INVALID;
        }
        if (head.startsWith("#extm3u")) return MEDIA_MANIFEST;
        if (!looksLikeAudio(body) && !ct.startsWith("audio/")
                && !ct.contains("application/octet-stream")
                && !ct.contains("video/mp4")) {
            return MEDIA_INVALID;
        }
        if (!looksLikeAudio(body) && ct.startsWith("audio/")) {
            return MEDIA_INVALID;
        }
        if (isPreview(playKind)) return MEDIA_PREVIEW;
        return MEDIA_AUDIO;
    }

    public static boolean looksLikeAudio(byte[] b) {
        if (b == null || b.length < 4) return false;
        if (hasMagic(b, 0, 'I', 'D', '3')) return true;
        if (hasMagic(b, 0, 'O', 'g', 'g', 'S')) return true;
        if (hasMagic(b, 0, 'f', 'L', 'a', 'C')) return true;
        if (hasMagic(b, 0, 'R', 'I', 'F', 'F')
                && hasMagic(b, 8, 'W', 'A', 'V', 'E')) return true;
        if (hasMagic(b, 4, 'f', 't', 'y', 'p')) return true;
        if (hasMagic(b, 0, 0x1A, 0x45, 0xDF, 0xA3)) return true;
        if (hasMagic(b, 0, '#', '!', 'A', 'M', 'R', '\n')) return true;
        if (hasMagic(b, 0, '#', '!', 'A', 'M', 'R', '-', 'W', 'B', '\n')) {
            return true;
        }
        if (hasMagic(b, 0, 0x30, 0x26, 0xB2, 0x75, 0x8E, 0x66, 0xCF, 0x11,
                0xA6, 0xD9, 0x00, 0xAA, 0x00, 0x62, 0xCE, 0x6C)) return true;
        if (hasMagic(b, 0, 'F', 'O', 'R', 'M')
                && (hasMagic(b, 8, 'A', 'I', 'F', 'F')
                || hasMagic(b, 8, 'A', 'I', 'F', 'C'))) return true;
        if (hasMagic(b, 0, 'c', 'a', 'f', 'f')) return true;
        if (hasMagic(b, 0, '.', 's', 'n', 'd')) return true;
        if (hasMagic(b, 0, 'w', 'v', 'p', 'k')) return true;
        if (hasMagic(b, 0, 'M', 'A', 'C', ' ')) return true;
        if (hasMagic(b, 0, 'M', 'P', 'C', 'K')) return true;
        if (hasMagic(b, 0, 'T', 'T', 'A', '1')) return true;
        if (hasMagic(b, 0, 'D', 'S', 'D', ' ')) return true;
        if (hasMagic(b, 0, '.', 'r', 'a', 0xFD)) return true;
        if (hasMagic(b, 0, 0x0B, 0x77)) return true;
        if (hasMagic(b, 0, 0x7F, 0xFE, 0x80, 0x01)) return true;
        if (hasMagic(b, 0, 0xFE, 0x7F, 0x01, 0x80)) return true;
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xE0) == 0xE0) return true;
        return false;
    }

    private static boolean hasMagic(byte[] b, int offset, int... magic) {
        if (b.length < offset + magic.length) return false;
        for (int i = 0; i < magic.length; i++) {
            if ((b[offset + i] & 0xFF) != magic[i]) return false;
        }
        return true;
    }

    public static boolean isPreview(String playKind) {
        if (playKind == null) return false;
        String k = playKind.trim().toLowerCase(Locale.ROOT);
        return k.equals("preview") || k.equals("trial") || k.equals("sample")
                || k.equals("试听") || k.equals("試聽");
    }

    public static String normalizePlayKind(String playKind) {
        if (playKind == null || playKind.trim().isEmpty()) return "";
        return isPreview(playKind) ? "preview" : playKind.trim()
                .toLowerCase(Locale.ROOT);
    }

    public static String normalizeForMatch(String text) {
        if (text == null) return "";
        String s = ChineseConvert.t2s(SearchText.normalize(text));
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) sb.append(c);
        }
        return sb.toString();
    }

    public static Set<String> versionTags(String title, String version) {
        String combined = ChineseConvert.t2s(
                ((title == null ? "" : title) + " " + (version == null ? "" : version))
                        .toLowerCase(Locale.ROOT));
        Set<String> tags = new HashSet<>();
        for (String[] group : VERSION_TAGS) {
            for (int i = 1; i < group.length; i++) {
                if (containsTag(combined, group[i])) {
                    tags.add(group[0]);
                    break;
                }
            }
        }
        return tags;
    }

    static boolean isAsciiWord(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 'a' || c > 'z') return false;
        }
        return !s.isEmpty();
    }

    static boolean containsTag(String text, String tag) {
        if (!isAsciiWord(tag)) return text.contains(tag);
        int from = 0;
        while (true) {
            int at = text.indexOf(tag, from);
            if (at < 0) return false;
            boolean leftOk = at == 0 || !isAsciiLetter(text.charAt(at - 1));
            int end = at + tag.length();
            boolean rightOk = end >= text.length()
                    || !isAsciiLetter(text.charAt(end));
            if (leftOk && rightOk) return true;
            from = at + 1;
        }
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    static String stripTag(String text, String tag) {
        if (!isAsciiWord(tag)) return text.replace(tag, " ");
        StringBuilder sb = new StringBuilder();
        int from = 0;
        while (true) {
            int at = text.indexOf(tag, from);
            if (at < 0) {
                sb.append(text.substring(from));
                return sb.toString();
            }
            boolean leftOk = at == 0 || !isAsciiLetter(text.charAt(at - 1));
            int end = at + tag.length();
            boolean rightOk = end >= text.length()
                    || !isAsciiLetter(text.charAt(end));
            if (leftOk && rightOk) {
                sb.append(text, from, at).append(' ');
                from = end;
            } else {
                sb.append(text, from, at + 1);
                from = at + 1;
            }
        }
    }

    public static String coreTitle(String title, String version) {
        String s = ChineseConvert.t2s(SearchText.normalize(title == null ? "" : title));
        for (String[] group : VERSION_TAGS) {
            for (int i = 1; i < group.length; i++) {
                s = stripTag(s, group[i]);
            }
        }
        if (version != null && !version.trim().isEmpty()) {
            s = s.replace(ChineseConvert.t2s(
                    SearchText.normalize(version)), " ");
        }
        return normalizeForMatch(s);
    }

    public static final int MATCH_NONE = 0;
    public static final int MATCH_MANUAL = 1;
    public static final int MATCH_EXACT = 2;

    public static int classifyMatch(MusicTrack original, MusicTrack candidate) {
        if (original == null || candidate == null) return MATCH_NONE;
        String origTitle = coreTitle(original.title, original.version);
        String candTitle = coreTitle(candidate.title, candidate.version);
        if (origTitle.isEmpty() || candTitle.isEmpty()) return MATCH_NONE;
        boolean titleEqual = origTitle.equals(candTitle);
        boolean titleClose = titleEqual || origTitle.contains(candTitle)
                || candTitle.contains(origTitle);
        if (!titleClose) return MATCH_NONE;
        String origArtist = normalizeForMatch(original.artist);
        String candArtist = normalizeForMatch(candidate.artist);
        boolean artistEqual = !origArtist.isEmpty() && origArtist.equals(candArtist);
        boolean artistClose = artistEqual
                || (!origArtist.isEmpty() && !candArtist.isEmpty()
                && (origArtist.contains(candArtist)
                || candArtist.contains(origArtist)));
        if (!artistClose && !origArtist.isEmpty() && !candArtist.isEmpty()) {
            return MATCH_MANUAL;
        }
        Set<String> origTags = versionTags(original.title, original.version);
        Set<String> candTags = versionTags(candidate.title, candidate.version);
        if (!origTags.equals(candTags)) return MATCH_MANUAL;
        if (!titleEqual || !artistEqual) return MATCH_MANUAL;
        if (original.durationMs > 0 && candidate.durationMs > 0) {
            long diff = Math.abs(original.durationMs - candidate.durationMs);
            return diff <= 3000 ? MATCH_EXACT : MATCH_MANUAL;
        }
        return MATCH_MANUAL;
    }

    public static boolean mayAutoReplace(MusicTrack original,
                                         MusicTrack candidate) {
        return classifyMatch(original, candidate) == MATCH_EXACT;
    }

    public static void sortCandidates(final MusicTrack original,
                                      List<MusicTrack> candidates) {
        Collections.sort(candidates, new Comparator<MusicTrack>() {
            @Override
            public int compare(MusicTrack a, MusicTrack b) {
                int ca = classifyMatch(original, a);
                int cb = classifyMatch(original, b);
                if (ca != cb) return Integer.compare(cb, ca);
                long da = durationDiff(original, a);
                long db = durationDiff(original, b);
                if (da != db) return Long.compare(da, db);
                return a.displayTitle().compareTo(b.displayTitle());
            }
        });
    }

    private static long durationDiff(MusicTrack original, MusicTrack candidate) {
        if (original.durationMs <= 0 || candidate.durationMs <= 0) {
            return Long.MAX_VALUE;
        }
        return Math.abs(original.durationMs - candidate.durationMs);
    }

    public static final class SearchSession {
        public final int generation;
        public final long deadlineMs;

        public SearchSession(int generation, long startMs) {
            this.generation = generation;
            this.deadlineMs = startMs + SEARCH_DEADLINE_MS;
        }

        public boolean accept(int resultGeneration, long nowMs) {
            return resultGeneration == generation && nowMs <= deadlineMs;
        }

        public boolean expired(long nowMs) {
            return nowMs > deadlineMs;
        }
    }
}
