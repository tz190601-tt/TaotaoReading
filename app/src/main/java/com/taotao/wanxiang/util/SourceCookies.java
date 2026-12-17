package com.taotao.wanxiang.util;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class SourceCookies {

    public interface Store {
        String load();

        void save(String data);
    }

    static final int MAX_COOKIES_PER_SOURCE = 64;
    static final int MAX_SOURCES = 256;
    static final int MAX_NAME_CHARS = 256;
    static final int MAX_VALUE_CHARS = 4096;
    static final int MAX_HEADER_CHARS = 16 * 1024;

    static final class Entry {
        String name = "";
        String value = "";
        long expiresAtMs;
        String domain = "";
        String path = "";
        boolean secure;
        boolean hostOnly;
    }

    private static volatile Store store;
    private static Map<String, Map<String, Entry>> jar;
    private static boolean loaded;

    private SourceCookies() {
    }

    public static synchronized void initStore(Store s) {
        store = s;
        loaded = false;
        ensureLoaded();
    }

    private static synchronized void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        jar = new LinkedHashMap<>();
        if (store != null) {
            try {
                deserialize(store.load());
            } catch (Exception ignored) {

                jar = new LinkedHashMap<>();
            }
        }
    }

    private static synchronized void persist() {
        if (store != null) {
            try {
                store.save(serialize());
            } catch (Exception ignored) {

            }
        }
    }

    public static synchronized String headerFor(String sourceKey) {
        return headerFor(sourceKey, null);
    }

    public static synchronized String headerFor(String sourceKey, String requestUrl) {
        ensureLoaded();
        String key = normKey(sourceKey);
        Map<String, Entry> m = jar.get(key);
        if (m == null || m.isEmpty()) {
            return "";
        }
        if (purgeExpired(m, System.currentTimeMillis())) {
            if (m.isEmpty()) {
                jar.remove(key);
            }
            persist();
            if (m.isEmpty()) {
                return "";
            }
        }
        String host = hostOf(requestUrl);
        String path = pathOf(requestUrl);
        String sourceHost = hostOf(key);
        boolean https = requestUrl != null
                && requestUrl.trim().toLowerCase(Locale.ROOT).startsWith("https://");
        StringBuilder sb = new StringBuilder();
        for (Entry c : m.values()) {
            if (host != null) {
                if (c.hostOnly || c.domain.isEmpty()) {
                    String scope = c.domain.isEmpty() ? sourceHost : c.domain;
                    if (scope == null || !host.equalsIgnoreCase(scope)) {
                        continue;
                    }
                } else if (!domainMatches(host, c.domain)) {
                    continue;
                }
            }
            if (requestUrl != null && c.secure && !https) {
                continue;
            }
            String pair = c.name + "=" + c.value;
            if (sb.length() > 0 && sb.length() + 2 + pair.length() > MAX_HEADER_CHARS) {
                break;
            }
            if (sb.length() > 0) {
                sb.append("; ");
            }
            sb.append(pair);
        }
        return sb.toString();
    }

    public static synchronized boolean hasAny(String sourceKey) {
        ensureLoaded();
        Map<String, Entry> m = jar.get(normKey(sourceKey));
        if (m == null || m.isEmpty()) {
            return false;
        }
        purgeExpired(m, System.currentTimeMillis());
        return !m.isEmpty();
    }

    public static synchronized void absorbSetCookies(String sourceKey, List<String> setCookieHeaders) {
        absorbSetCookies(sourceKey, setCookieHeaders, null);
    }

    public static synchronized void absorbSetCookies(String sourceKey,
                                                     List<String> setCookieHeaders,
                                                     String requestUrl) {
        if (setCookieHeaders == null || setCookieHeaders.isEmpty()) {
            return;
        }
        ensureLoaded();
        boolean changed = false;
        for (String h : setCookieHeaders) {
            changed |= absorbOne(sourceKey, h, requestUrl);
        }
        if (changed) {
            persist();
        }
    }

    static synchronized boolean absorbOne(String sourceKey, String setCookie) {
        return absorbOne(sourceKey, setCookie, null);
    }

    static synchronized boolean absorbOne(String sourceKey, String setCookie, String requestUrl) {
        if (setCookie == null) {
            return false;
        }
        String[] parts = setCookie.split(";");
        String first = parts[0].trim();
        int eq = first.indexOf('=');
        if (eq <= 0) {
            return false;
        }
        String name = first.substring(0, eq).trim();
        String value = first.substring(eq + 1).trim();
        if (name.isEmpty() || name.length() > MAX_NAME_CHARS
                || value.length() > MAX_VALUE_CHARS || hasCtl(name) || hasCtl(value)) {
            return false;
        }
        long expiresAtMs = 0L;
        boolean delete = value.isEmpty();
        String domain = "";
        String path = "";
        boolean secure = false;
        boolean hostOnly = false;
        long now = System.currentTimeMillis();
        for (int i = 1; i < parts.length; i++) {
            String attr = parts[i].trim();
            int aeq = attr.indexOf('=');
            String an = (aeq > 0 ? attr.substring(0, aeq) : attr).trim().toLowerCase(Locale.ROOT);
            String av = aeq > 0 ? attr.substring(aeq + 1).trim() : "";
            switch (an) {
                case "max-age":
                    try {
                        long secs = Long.parseLong(av);
                        if (secs <= 0) {
                            delete = true;
                        } else {
                            expiresAtMs = now + Math.min(secs, 400L * 24 * 3600) * 1000L;
                        }
                    } catch (NumberFormatException ignored) {

                    }
                    break;
                case "expires":
                    if (expiresAtMs == 0L) {
                        long t = parseExpires(av);
                        if (t > 0) {
                            if (t <= now) {
                                delete = true;
                            } else {
                                expiresAtMs = t;
                            }
                        }
                    }
                    break;
                case "domain":
                    domain = av.toLowerCase(Locale.ROOT);
                    if (domain.startsWith(".")) {
                        domain = domain.substring(1);
                    }
                    break;
                case "path":
                    path = av.startsWith("/") ? av : "";
                    break;
                case "secure":
                    secure = true;
                    break;
                default:
                    break;
            }
        }

        String setterHost = hostOf(requestUrl);
        if (!domain.isEmpty()) {
            if (domain.indexOf('.') < 0 || publicSuffixLike(domain)) {
                return false;
            }
            if (setterHost != null && !domainMatches(setterHost, domain)) {
                return false;
            }
        } else if (setterHost != null) {
            domain = setterHost;
            hostOnly = true;
        } else {
            hostOnly = true;
        }
        String key = normKey(sourceKey);
        Map<String, Entry> m = jar.get(key);
        String slot = slotKey(name, domain);
        if (delete) {
            if (m != null && m.remove(slot) != null) {
                if (m.isEmpty()) {
                    jar.remove(key);
                }
                return true;
            }
            return false;
        }
        if (m == null) {
            m = new LinkedHashMap<>();
            jar.put(key, m);
            evictSources();
        }
        Entry e = new Entry();
        e.name = name;
        e.value = value;
        e.expiresAtMs = expiresAtMs;
        e.domain = domain;
        e.path = path;
        e.secure = secure;
        e.hostOnly = hostOnly;
        Entry old = m.put(slot, e);
        trimSource(m);
        return old == null || !value.equals(old.value)
                || old.expiresAtMs != expiresAtMs || !domain.equals(old.domain);
    }

    public static synchronized void absorbCookieHeader(String sourceKey, String cookieHeader) {
        absorbCookieHeader(sourceKey, cookieHeader, null);
    }

    public static synchronized void absorbCookieHeader(String sourceKey, String cookieHeader,
                                                        String sourceUrl) {
        if (cookieHeader == null || cookieHeader.trim().isEmpty()) {
            return;
        }
        ensureLoaded();
        String key = normKey(sourceKey);
        Map<String, Entry> m = jar.get(key);
        if (m == null) {
            m = new LinkedHashMap<>();
            jar.put(key, m);
            evictSources();
        }
        boolean changed = false;
        String originRaw = sourceUrl != null ? sourceUrl : sourceKey;
        String origin = hostOf(originRaw);
        String scope = origin == null ? "" : origin;
        for (String part : cookieHeader.split(";")) {
            String p = part.trim();
            int eq = p.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String name = p.substring(0, eq).trim();
            String value = p.substring(eq + 1).trim();
            if (name.isEmpty() || name.length() > MAX_NAME_CHARS
                    || value.length() > MAX_VALUE_CHARS || hasCtl(name) || hasCtl(value)) {
                continue;
            }
            String slot = slotKey(name, scope);
            Entry old = m.get(slot);
            if (old == null || !value.equals(old.value)) {
                Entry e = new Entry();
                e.name = name;
                e.value = value;

                if (old != null) {
                    e.expiresAtMs = old.expiresAtMs;
                    e.path = old.path;
                    e.secure = old.secure;
                } else {
                    e.secure = originRaw != null
                            && originRaw.trim().toLowerCase(Locale.ROOT).startsWith("https://");
                }
                e.domain = scope;
                e.hostOnly = true;
                m.put(slot, e);
                changed = true;
            }
        }
        trimSource(m);
        if (m.isEmpty()) {
            jar.remove(key);
        }
        if (changed) {
            persist();
        }
    }

    public static synchronized void clear(String sourceKey) {
        ensureLoaded();
        if (jar.remove(normKey(sourceKey)) != null) {
            persist();
        }
    }

    public static synchronized void clearForUrl(String sourceKey, String requestUrl) {
        ensureLoaded();
        String key = normKey(sourceKey);
        Map<String, Entry> m = jar.get(key);
        if (m == null) return;
        String host = hostOf(requestUrl);
        if (host == null) {
            clear(sourceKey);
            return;
        }
        boolean changed = m.values().removeIf(c -> c.hostOnly ? host.equalsIgnoreCase(c.domain)
                : domainMatches(host, c.domain));
        if (changed) {
            if (m.isEmpty()) jar.remove(key);
            persist();
            if (m.isEmpty()) {
                clear(sourceKey);
            }
        }
    }

    private static String slotKey(String name, String domain) {
        return name + "\u0000" + (domain == null ? "" : domain.toLowerCase(Locale.ROOT));
    }

    private static boolean publicSuffixLike(String domain) {
        switch (domain) {
            case "co.uk": case "org.uk": case "ac.uk": case "gov.uk":
            case "com.cn": case "net.cn": case "org.cn": case "gov.cn":
            case "com.hk": case "com.tw": case "co.jp": case "ne.jp": case "or.jp":
            case "com.au": case "net.au": case "org.au": case "co.kr":
            case "com.br": case "github.io": case "appspot.com":
            case "pages.dev": case "workers.dev": case "blogspot.com":
                return true;
            default:
                return false;
        }
    }

    private static void trimSource(Map<String, Entry> m) {
        while (m.size() > MAX_COOKIES_PER_SOURCE) {
            Iterator<String> it = m.keySet().iterator();
            it.next();
            it.remove();
        }
    }

    private static void evictSources() {
        while (jar.size() > MAX_SOURCES) {
            Iterator<String> it = jar.keySet().iterator();
            it.next();
            it.remove();
        }
    }

    private static boolean purgeExpired(Map<String, Entry> m, long nowMs) {
        boolean changed = false;
        Iterator<Map.Entry<String, Entry>> it = m.entrySet().iterator();
        while (it.hasNext()) {
            Entry e = it.next().getValue();
            if (e.expiresAtMs > 0 && e.expiresAtMs <= nowMs) {
                it.remove();
                changed = true;
            }
        }
        return changed;
    }

    static boolean domainMatches(String host, String domain) {
        if (host == null || domain == null || domain.isEmpty()) {
            return false;
        }
        String h = host.toLowerCase(Locale.ROOT);
        String d = domain.toLowerCase(Locale.ROOT);
        return h.equals(d) || h.endsWith("." + d);
    }

    private static String hostOf(String url) {
        if (url == null) {
            return null;
        }
        try {
            String h = new java.net.URL(url.trim()).getHost();
            return h == null || h.isEmpty() ? null : h.toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean isRelatedHost(String sourceKey, String requestUrl) {
        String a = hostOf(sourceKey);
        String b = hostOf(requestUrl);
        if (a == null || b == null) return false;
        return a.equals(b) || a.endsWith("." + b) || b.endsWith("." + a);
    }

    private static String pathOf(String url) {
        if (url == null) {
            return null;
        }
        try {
            String p = new java.net.URL(url.trim()).getPath();
            return p == null || p.isEmpty() ? "/" : p;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean hasCtl(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == 0x7F || c == ';') {
                return true;
            }
        }
        return false;
    }

    static long parseExpires(String v) {
        if (v == null || v.trim().isEmpty()) {
            return 0L;
        }
        String[] patterns = {
                "EEE, dd MMM yyyy HH:mm:ss zzz",
                "EEEE, dd-MMM-yy HH:mm:ss zzz",
                "EEE MMM d HH:mm:ss yyyy"};
        for (String pat : patterns) {
            try {
                java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(pat, Locale.US);
                f.setTimeZone(java.util.TimeZone.getTimeZone("GMT"));
                return f.parse(v.trim()).getTime();
            } catch (Exception ignored) {

            }
        }
        return 0L;
    }

    public static synchronized String serialize() {
        ensureLoaded();
        long now = System.currentTimeMillis();
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Map<String, Entry>> e : jar.entrySet()) {
            for (Map.Entry<String, Entry> c : e.getValue().entrySet()) {
                Entry v = c.getValue();
                if (v.expiresAtMs > 0 && v.expiresAtMs <= now) {
                    continue;
                }
                sb.append(enc(e.getKey())).append('\t')
                        .append(enc(v.name)).append('\t')
                        .append(enc(v.value)).append('\t')
                        .append(v.expiresAtMs).append('\t')
                        .append(enc(v.domain)).append('\t')
                .append(enc(v.path)).append('\t')
                .append(v.secure ? '1' : '0').append('\t')
                .append(v.hostOnly ? '1' : '0').append('\n');
            }
        }
        return sb.toString();
    }

    public static synchronized void deserialize(String data) {
        jar = new LinkedHashMap<>();
        if (data == null || data.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        for (String line : data.split("\n")) {
            if (line.isEmpty()) {
                continue;
            }
            String[] parts = line.split("\t", -1);
            if (parts.length != 3 && parts.length != 7 && parts.length != 8) {
                continue;
            }
            String key = dec(parts[0]);
            String name = dec(parts[1]);
            String value = dec(parts[2]);
            if (name.isEmpty() || name.length() > MAX_NAME_CHARS
                    || value.length() > MAX_VALUE_CHARS) {
                continue;
            }
            Entry e = new Entry();
            e.name = name;
            e.value = value;
            if (parts.length >= 7) {
                try {
                    e.expiresAtMs = Long.parseLong(parts[3]);
                } catch (NumberFormatException ignored) {
                    e.expiresAtMs = 0L;
                }
                if (e.expiresAtMs > 0 && e.expiresAtMs <= now) {
                    continue;
                }
                e.domain = dec(parts[4]);
                e.path = dec(parts[5]);
                e.secure = "1".equals(parts[6]);
                e.hostOnly = parts.length == 8 ? "1".equals(parts[7]) : e.domain.isEmpty();
            } else {
                e.hostOnly = true;
            }
            Map<String, Entry> m = jar.get(key);
            if (m == null) {
                m = new LinkedHashMap<>();
                jar.put(key, m);
            }
            m.put(slotKey(name, e.domain), e);
            trimSource(m);
        }
        evictSources();
    }

    public static synchronized void resetForTest() {
        jar = new LinkedHashMap<>();
        loaded = true;
        store = null;
    }

    private static String normKey(String sourceKey) {
        return sourceKey == null ? "" : sourceKey.trim();
    }

    private static String enc(String s) {
        try {
            return java.net.URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private static String dec(String s) {
        try {
            return java.net.URLDecoder.decode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    public static synchronized List<String> sourceKeys() {
        ensureLoaded();
        return new ArrayList<>(jar.keySet());
    }
}
