package com.taotao.wanxiang.video;

import com.taotao.wanxiang.util.Json;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class VideoConfigParser {

    public static class Result {
        public final List<VideoSite> sites = new ArrayList<>();
        public final List<ParseService> parses = new ArrayList<>();
        public int skippedSpider;
        public int skippedUnknown;
        public int skippedInvalid;
        public int duplicateKeys;
        public int httpSites;

        public boolean isEmpty() {
            return sites.isEmpty();
        }
    }

    static final int MAX_SITES = 500;
    static final int MAX_PARSES = 50;
    static final int MAX_HEADERS = 20;
    static final int MAX_HEADER_VALUE = 4096;
    static final int MAX_CATEGORIES = 100;
    static final int MAX_JSON_CHARS = 16_000_000;

    private VideoConfigParser() {
    }

    public static Result parse(String json) throws VideoException {
        if (json != null && json.length() > MAX_JSON_CHARS) {
            throw new VideoException(VideoException.Kind.PARSE, "配置过大");
        }
        Object root;
        try {
            root = Json.parse(json == null ? "" : json);
        } catch (Exception e) {
            throw new VideoException(VideoException.Kind.PARSE, "配置不是有效 JSON", e);
        }
        if (!(root instanceof Map)) {
            throw new VideoException(VideoException.Kind.PARSE, "配置格式不支持");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) root;
        Result result = new Result();
        if (!(map.get("sites") instanceof List)) {
            throw new VideoException(VideoException.Kind.PARSE, "配置缺少 sites");
        }
        List<Object> sites = Json.asArray(map.get("sites"));
        java.util.HashSet<String> seenKeys = new java.util.HashSet<>();
        for (Object o : sites) {
            Map<String, Object> s = Json.asObject(o);
            if (s == null) {
                result.skippedUnknown++;
                continue;
            }
            int type = parseType(s.get("type"));
            if (type == 3) {
                result.skippedSpider++;
                continue;
            }
            if (type != 0 && type != 1 && type != 4) {
                result.skippedUnknown++;
                continue;
            }
            String api = Json.getString(s, "api", "").trim();
            String key = Json.getString(s, "key", "").trim();
            if (api.isEmpty() || key.isEmpty()) {
                result.skippedUnknown++;
                continue;
            }
            if (!validApi(api) || key.length() > 128) {
                result.skippedInvalid++;
                continue;
            }
            if (!seenKeys.add(key)) {
                result.duplicateKeys++;
                continue;
            }
            if (result.sites.size() >= MAX_SITES) {
                result.skippedInvalid++;
                continue;
            }
            VideoSite site = new VideoSite();
            site.key = key;
            site.name = truncate(Json.getString(s, "name", key).trim(), 128);
            site.type = type;
            site.api = api;
            site.searchable = parseFlag(s.get("searchable"), true);
            site.filterable = parseFlag(s.get("filterable"), true);
            site.timeoutMs = parseTimeout(s.get("timeout"));
            Map<String, Object> header = Json.asObject(s.get("header"));
            if (header != null) {
                for (Map.Entry<String, Object> e : header.entrySet()) {
                    if (site.header.size() >= MAX_HEADERS) {
                        break;
                    }
                    String v = Json.asString(e.getValue(), "");
                    if (e.getKey() != null && !v.isEmpty()
                            && e.getKey().length() <= 128
                            && v.length() <= MAX_HEADER_VALUE) {
                        site.header.put(e.getKey(), v);
                    }
                }
            }
            List<Object> categories = Json.asArray(s.get("categories"));
            if (categories != null && !categories.isEmpty()) {
                site.categories = new ArrayList<>();
                for (Object c : categories) {
                    if (site.categories.size() >= MAX_CATEGORIES) {
                        break;
                    }
                    String name = Json.asString(c, "").trim();
                    if (!name.isEmpty() && name.length() <= 64) {
                        site.categories.add(name);
                    }
                }
                if (site.categories.isEmpty()) {
                    site.categories = null;
                }
            }
            site.ext = truncate(Json.getString(s, "ext", ""), 8192);
            if (HttpsUpgrade.isHttp(api)) {
                result.httpSites++;
            }
            result.sites.add(site);
        }
        List<Object> parses = Json.asArray(map.get("parses"));
        if (parses.isEmpty()) {
            parses = Json.asArray(map.get("parse"));
        }
        if (!parses.isEmpty()) {
            for (Object o : parses) {
                Map<String, Object> p = Json.asObject(o);
                if (p == null) {
                    continue;
                }
                if (result.parses.size() >= MAX_PARSES) {
                    break;
                }
                ParseService service = new ParseService();
                service.name = truncate(Json.getString(p, "name", "").trim(), 128);
                service.url = Json.getString(p, "url", "").trim();
                service.type = parseType(p.get("type"));
                if (service.url.length() <= 2048 && service.usable()) {
                    result.parses.add(service);
                }
            }
        }
        return result;
    }

    static boolean validApi(String api) {
        if (api == null || api.length() > 2048) {
            return false;
        }
        try {
            java.net.URL url = new java.net.URL(api);
            String protocol = url.getProtocol();
            if (!"http".equals(protocol) && !"https".equals(protocol)) {
                return false;
            }
            if (url.getUserInfo() != null) {
                return false;
            }
            String host = url.getHost();
            return host != null && !host.isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max);
    }

    static int parseType(Object o) {
        if (o instanceof Number) {
            return ((Number) o).intValue();
        }
        String s = Json.asString(o, "").trim();
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return -1;
        }
    }

    static boolean parseFlag(Object o, boolean def) {
        if (o == null) {
            return def;
        }
        if (o instanceof Boolean) {
            return (Boolean) o;
        }
        if (o instanceof Number) {
            return ((Number) o).intValue() != 0;
        }
        String s = Json.asString(o, "").trim();
        if (s.equals("1") || s.equalsIgnoreCase("true")) {
            return true;
        }
        if (s.equals("0") || s.equalsIgnoreCase("false")) {
            return false;
        }
        return def;
    }

    static int parseTimeout(Object o) {
        long seconds;
        if (o instanceof Number) {
            seconds = ((Number) o).longValue();
        } else {
            String s = Json.asString(o, "").trim();
            try {
                seconds = Long.parseLong(s);
            } catch (Exception e) {
                return 12000;
            }
        }
        if (seconds <= 0) {
            return 12000;
        }
        long ms = seconds * 1000L;
        if (ms < 3000) {
            ms = 3000;
        }
        if (ms > 60000) {
            ms = 60000;
        }
        return (int) ms;
    }
}
