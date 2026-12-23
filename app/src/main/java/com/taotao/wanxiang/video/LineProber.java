package com.taotao.wanxiang.video;

import com.taotao.wanxiang.util.GuardedFetch;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class LineProber {

    public interface Fetcher {
        byte[] fetch(String url, Map<String, String> headers) throws Exception;
    }

    public static final int MAX_PARALLEL = 3;
    public static final int CONNECT_MS = 3000;
    public static final int READ_MS = 3000;
    public static final long TOTAL_TIMEOUT_MS = 10000L;
    public static final long CACHE_TTL_MS = 10L * 60 * 1000;
    private static final int HEAD_BYTES = 131072;

    private static final ConcurrentHashMap<String, Long> OK_CACHE =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, String[]> OK_VALUES =
            new ConcurrentHashMap<>();
    static final int MAX_CACHE_ENTRIES = 256;

    private LineProber() {
    }

    public static Fetcher guardedFetcher() {
        return (url, headers) -> GuardedFetch.fetchHead(url, headers, true, false,
                HEAD_BYTES, CONNECT_MS, READ_MS);
    }

    public static boolean probe(String url, Map<String, String> headers, Fetcher fetcher) {
        String https = GuardedHttpLogic.enforceHttps(url);
        if (https == null || fetcher == null) {
            return false;
        }
        try {
            if (EpisodeParser.isHlsUrl(https)) {
                return probeHls(https, headers, fetcher, 0);
            }
            byte[] head = fetcher.fetch(https, headers);
            return looksPlayable(https, head);
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean probeHls(String url, Map<String, String> headers,
                                    Fetcher fetcher, int depth) throws Exception {
        if (depth > 2) {
            return false;
        }
        byte[] head = fetcher.fetch(url, headers);
        if (!looksPlayable(url, head)) {
            return false;
        }
        String text = new String(head, java.nio.charset.StandardCharsets.UTF_8);
        String variant = null;
        String key = null;
        String map = null;
        String segment = null;
        boolean expectVariant = false;
        for (String raw : text.split("\\n")) {
            String line = raw.trim();
            if (line.isEmpty()) {
                continue;
            }
            if (expectVariant) {
                if (!line.startsWith("#")) {
                    variant = line;
                    break;
                }
                expectVariant = false;
            }
            if (line.startsWith("#EXT-X-STREAM-INF")) {
                expectVariant = true;
            } else if (line.startsWith("#EXT-X-KEY")) {
                String uri = attrUri(line);
                if (uri != null && !line.contains("METHOD=NONE")) {
                    key = uri;
                }
            } else if (line.startsWith("#EXT-X-MAP")) {
                String uri = attrUri(line);
                if (uri != null) {
                    map = uri;
                }
            } else if (!line.startsWith("#") && segment == null) {
                segment = line;
            }
        }
        if (variant != null) {
            String next = resolveUrl(url, variant);
            return next != null && probeHls(next, headers, fetcher, depth + 1);
        }
        if (segment == null && map == null) {
            return false;
        }
        if (key != null) {
            String keyUrl = resolveUrl(url, key);
            if (keyUrl == null) {
                return false;
            }
            byte[] keyBytes = fetcher.fetch(keyUrl, headers);
            if (keyBytes == null || keyBytes.length != 16) {
                return false;
            }
        }
        if (map != null) {
            String mapUrl = resolveUrl(url, map);
            if (mapUrl == null || !probeSegment(mapUrl, headers, fetcher)) {
                return false;
            }
        }
        if (segment != null) {
            String segmentUrl = resolveUrl(url, segment);
            if (segmentUrl == null || !probeSegment(segmentUrl, headers, fetcher)) {
                return false;
            }
        }
        return true;
    }

    private static boolean probeSegment(String url, Map<String, String> headers,
                                        Fetcher fetcher) throws Exception {
        byte[] head = fetcher.fetch(url, headers);
        if (head == null || head.length == 0) {
            return false;
        }
        int start = 0;
        while (start < head.length && (head[start] == ' ' || head[start] == '\n'
                || head[start] == '\r' || head[start] == '\t')) {
            start++;
        }
        if (start >= head.length) {
            return false;
        }
        int first = head[start] & 0xFF;
        return first != '<' && first != '{' && first != '[';
    }

    private static String attrUri(String line) {
        int idx = line.indexOf("URI=");
        if (idx < 0) {
            return null;
        }
        int start = idx + 4;
        if (start < line.length() && line.charAt(start) == '"') {
            int end = line.indexOf('"', start + 1);
            return end > start ? line.substring(start + 1, end) : null;
        }
        int end = line.indexOf(',', start);
        String value = end >= 0 ? line.substring(start, end) : line.substring(start);
        value = value.trim();
        return value.isEmpty() ? null : value;
    }

    private static String resolveUrl(String base, String ref) {
        try {
            String resolved = new java.net.URL(new java.net.URL(base), ref.trim())
                    .toExternalForm();
            return GuardedHttpLogic.enforceHttps(resolved);
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean looksPlayable(String url, byte[] head) {
        if (head == null || head.length == 0) {
            return false;
        }
        if (EpisodeParser.isHlsUrl(url)) {
            String text = new String(head, 0, Math.min(head.length, 256),
                    java.nio.charset.StandardCharsets.UTF_8);
            String trimmed = text.replace("\uFEFF", "").trim();
            return trimmed.startsWith("#EXTM3U");
        }
        int start = 0;
        while (start < head.length && (head[start] == ' ' || head[start] == '\n'
                || head[start] == '\r' || head[start] == '\t')) {
            start++;
        }
        if (start >= head.length) {
            return false;
        }
        int first = head[start] & 0xFF;
        if (first == '<' || first == '{' || first == '[') {
            return false;
        }
        if (first == 0x47) {
            return true;
        }
        if (head.length - start >= 4) {
            String magic = new String(head, start, 4,
                    java.nio.charset.StandardCharsets.US_ASCII);
            if (magic.startsWith("FLV") || magic.equals("OggS") || magic.equals("RIFF")
                    || magic.startsWith("ID3")) {
                return true;
            }
            if ((head[start] & 0xFF) == 0x1A && (head[start + 1] & 0xFF) == 0x45
                    && (head[start + 2] & 0xFF) == 0xDF && (head[start + 3] & 0xFF) == 0xA3) {
                return true;
            }
        }
        if (head.length - start >= 8) {
            boolean boxType = true;
            for (int i = start + 4; i < start + 8; i++) {
                int c = head[i] & 0xFF;
                if (c < 32 || c > 126) {
                    boxType = false;
                    break;
                }
            }
            if (boxType) {
                return true;
            }
        }
        return first == 0 || first >= 0x80;
    }

    public static List<Integer> orderCandidates(List<EpisodeParser.PlayLine> lines,
                                                int preferred, String episodeName,
                                                Set<Integer> tried) {
        List<Integer> out = new ArrayList<>();
        if (lines == null || lines.isEmpty()) {
            return out;
        }
        int targetSize = preferred >= 0 && preferred < lines.size()
                ? lines.get(preferred).episodes.size() : -1;
        List<Integer> direct = new ArrayList<>();
        List<Integer> parse = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            if (tried != null && tried.contains(i)) {
                continue;
            }
            EpisodeParser.PlayLine line = lines.get(i);
            int idx = EpisodeMatcher.match(episodeName, targetSize, line.episodes);
            if (idx < 0) {
                continue;
            }
            if (line.episodes.get(idx).direct) {
                direct.add(i);
            } else {
                parse.add(i);
            }
        }
        movePreferredFirst(direct, preferred);
        movePreferredFirst(parse, preferred);
        out.addAll(direct);
        out.addAll(parse);
        return out;
    }

    private static void movePreferredFirst(List<Integer> group, int preferred) {
        int idx = group.indexOf(preferred);
        if (idx > 0) {
            group.remove(idx);
            group.add(0, preferred);
        }
    }

    public static String cacheKey(String siteKey, String vodId, String episodeName,
                                  String lineName) {
        return siteKey + "\u0001" + vodId + "\u0001" + episodeName + "\u0001" + lineName;
    }

    public static boolean cachedOk(String key, long nowMs) {
        if (key == null) return false;
        Long expiry = OK_CACHE.get(key);
        if (expiry == null) {
            return false;
        }
        if (nowMs >= expiry) {
            OK_CACHE.remove(key);
            OK_VALUES.remove(key);
            return false;
        }
        return true;
    }

    public static void markOk(String key, long nowMs) {
        markOk(key, nowMs, "", "", "");
    }

    public static void markOk(String key, long nowMs, String url, String referer,
                              String userAgent) {
        if (key == null) return;
        pruneCache(nowMs);
        OK_CACHE.put(key, nowMs + CACHE_TTL_MS);
        OK_VALUES.put(key, new String[]{
                url == null ? "" : url,
                referer == null ? "" : referer,
                userAgent == null ? "" : userAgent});
    }

    private static void pruneCache(long nowMs) {
        if (OK_CACHE.size() < MAX_CACHE_ENTRIES) return;
        for (Map.Entry<String, Long> e : OK_CACHE.entrySet()) {
            if (e.getValue() == null || nowMs >= e.getValue()) {
                OK_CACHE.remove(e.getKey(), e.getValue());
                OK_VALUES.remove(e.getKey());
            }
        }
        while (OK_CACHE.size() >= MAX_CACHE_ENTRIES) {
            String oldestKey = null;
            long oldestExpiry = Long.MAX_VALUE;
            for (Map.Entry<String, Long> e : OK_CACHE.entrySet()) {
                long expiry = e.getValue() == null ? 0 : e.getValue();
                if (expiry < oldestExpiry) {
                    oldestExpiry = expiry;
                    oldestKey = e.getKey();
                }
            }
            if (oldestKey == null) break;
            OK_CACHE.remove(oldestKey);
            OK_VALUES.remove(oldestKey);
        }
    }

    static int cacheSize() {
        return OK_CACHE.size();
    }

    static void clearCacheForTest() {
        OK_CACHE.clear();
        OK_VALUES.clear();
    }

    public static String[] cachedValue(String key, long nowMs) {
        if (!cachedOk(key, nowMs)) {
            return null;
        }
        String[] value = OK_VALUES.get(key);
        return value == null ? null : value.clone();
    }
}
