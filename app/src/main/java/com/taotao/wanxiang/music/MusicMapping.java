package com.taotao.wanxiang.music;

import com.taotao.wanxiang.util.Json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class MusicMapping {

    public static final int MAX_PATH_LENGTH = 128;
    public static final int MAX_TOKENS = 8;
    public static final int MAX_INDEX = 999;
    public static final long MAX_DURATION_MS = 24L * 60L * 60L * 1000L;

    public String itemsPath = "";
    public String id = "";
    public String title = "";
    public String artist = "";
    public String album = "";
    public String duration = "";
    public String durationUnit = "ms";
    public String coverUrl = "";
    public String playUrl = "";
    public String lyricsUrl = "";
    public String hasMore = "";
    public String expiresAt = "";
    public String expiresUnit = "";
    public String playKind = "";
    public String version = "";

    public MusicMapping copy() {
        MusicMapping m = new MusicMapping();
        m.itemsPath = itemsPath;
        m.id = id;
        m.title = title;
        m.artist = artist;
        m.album = album;
        m.duration = duration;
        m.durationUnit = durationUnit;
        m.coverUrl = coverUrl;
        m.playUrl = playUrl;
        m.lyricsUrl = lyricsUrl;
        m.hasMore = hasMore;
        m.expiresAt = expiresAt;
        m.expiresUnit = expiresUnit;
        m.playKind = playKind;
        m.version = version;
        return m;
    }

    public boolean hasPlayUrl() {
        return playUrl != null && !playUrl.trim().isEmpty();
    }

    public String validate() {
        String[][] fields = {
                {"itemsPath", itemsPath}, {"id", id}, {"title", title},
                {"artist", artist}, {"album", album}, {"duration", duration},
                {"coverUrl", coverUrl}, {"playUrl", playUrl},
                {"lyricsUrl", lyricsUrl}, {"hasMore", hasMore},
                {"expiresAt", expiresAt}, {"playKind", playKind},
                {"version", version},
        };
        for (String[] field : fields) {
            String path = field[1] == null ? "" : field[1].trim();
            if (path.isEmpty()) continue;
            if ("playUrl".equals(field[0]) && path.contains("{id}")
                    && (path.startsWith("/") || path.startsWith("https://"))
                    && !path.contains(" ") && !path.contains("..")) {
                continue;
            }
            if (compile(path) == null) return "mapping." + field[0] + " 路径无效";
        }
        if (id == null || id.trim().isEmpty()) return "mapping 缺少 id";
        if (title == null || title.trim().isEmpty()) return "mapping 缺少 title";
        String unit = durationUnit == null ? "" : durationUnit.trim();
        if (!unit.isEmpty() && !"s".equals(unit) && !"ms".equals(unit)) {
            return "mapping.durationUnit 只能是 s 或 ms";
        }
        String expUnit = expiresUnit == null ? "" : expiresUnit.trim();
        if (!expUnit.isEmpty() && !"s".equals(expUnit) && !"ms".equals(expUnit)) {
            return "mapping.expiresUnit 只能是 s 或 ms";
        }
        return null;
    }

    public static List<Object> compile(String path) {
        if (path == null) return null;
        String p = path.trim();
        if (p.isEmpty() || p.length() > MAX_PATH_LENGTH) return null;
        List<Object> tokens = new ArrayList<>();
        String[] segments = p.split("\\.", -1);
        for (String segment : segments) {
            if (segment.isEmpty()) return null;
            int i = 0;
            int bracket = segment.indexOf('[');
            String key = bracket < 0 ? segment : segment.substring(0, bracket);
            if (!key.isEmpty()) {
                if (!key.matches("[A-Za-z0-9_-]{1,64}")) return null;
                tokens.add(key);
                i = key.length();
            }
            while (i < segment.length()) {
                if (segment.charAt(i) != '[') return null;
                int close = segment.indexOf(']', i);
                if (close < 0) return null;
                String num = segment.substring(i + 1, close);
                if (!num.matches("[0-9]{1,3}")) return null;
                int index = Integer.parseInt(num);
                if (index > MAX_INDEX) return null;
                tokens.add(index);
                i = close + 1;
            }
            if (tokens.size() > MAX_TOKENS) return null;
        }
        if (tokens.isEmpty() || tokens.size() > MAX_TOKENS) return null;
        return tokens;
    }

    public static Object eval(Object root, String path) {
        if (path == null || path.trim().isEmpty()) return root;
        List<Object> tokens = compile(path);
        if (tokens == null) return null;
        Object cur = root;
        for (Object token : tokens) {
            if (token instanceof String) {
                Map<String, Object> map = Json.asObject(cur);
                if (map.isEmpty() || !map.containsKey(token)) return null;
                cur = map.get(token);
            } else {
                List<Object> arr = Json.asArray(cur);
                int index = (Integer) token;
                if (arr == null || index >= arr.size()) return null;
                cur = arr.get(index);
            }
            if (cur == null) return null;
        }
        return cur;
    }

    public static String asText(Object value) {
        if (value instanceof String) return ((String) value).trim();
        if (value instanceof Number) {
            double d = ((Number) value).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) return "";
            if (d == Math.floor(d) && Math.abs(d) < 1e15) {
                return String.valueOf((long) d);
            }
            return String.valueOf(d);
        }
        return "";
    }

    public long durationMs(Object value) {
        double raw;
        if (value instanceof Number) {
            raw = ((Number) value).doubleValue();
        } else if (value instanceof String) {
            try {
                raw = Double.parseDouble(((String) value).trim());
            } catch (NumberFormatException e) {
                return 0;
            }
        } else {
            return 0;
        }
        if (Double.isNaN(raw) || Double.isInfinite(raw) || raw <= 0) return 0;
        double ms = "s".equals(durationUnit == null ? "" : durationUnit.trim())
                ? raw * 1000.0 : raw;
        if (ms > MAX_DURATION_MS) return MAX_DURATION_MS;
        return Math.round(ms);
    }

    public static boolean asBool(Object value) {
        if (value instanceof Boolean) return (Boolean) value;
        if (value instanceof Number) return ((Number) value).doubleValue() != 0;
        if (value instanceof String) {
            String s = ((String) value).trim();
            return s.equalsIgnoreCase("true") || s.equals("1");
        }
        return false;
    }

    public static long normalizeExpiresMs(Object value, String unit) {
        double raw;
        if (value instanceof Number) {
            raw = ((Number) value).doubleValue();
        } else if (value instanceof String) {
            try {
                raw = Double.parseDouble(((String) value).trim());
            } catch (NumberFormatException e) {
                return 0;
            }
        } else {
            return 0;
        }
        if (Double.isNaN(raw) || Double.isInfinite(raw) || raw <= 0) return 0;
        String u = unit == null ? "" : unit.trim();
        double ms;
        if ("s".equals(u)) {
            ms = raw * 1000.0;
        } else if ("ms".equals(u)) {
            ms = raw;
        } else {
            ms = raw < 100000000000.0 ? raw * 1000.0 : raw;
        }
        if (ms > 4102444800000.0) return 0;
        return Math.round(ms);
    }

    public String toJson() {
        Map<String, Object> map = new LinkedHashMap<>();
        putIf(map, "itemsPath", itemsPath);
        putIf(map, "id", id);
        putIf(map, "title", title);
        putIf(map, "artist", artist);
        putIf(map, "album", album);
        putIf(map, "duration", duration);
        putIf(map, "durationUnit", durationUnit);
        putIf(map, "coverUrl", coverUrl);
        putIf(map, "playUrl", playUrl);
        putIf(map, "lyricsUrl", lyricsUrl);
        putIf(map, "hasMore", hasMore);
        putIf(map, "expiresAt", expiresAt);
        putIf(map, "expiresUnit", expiresUnit);
        putIf(map, "playKind", playKind);
        putIf(map, "version", version);
        return Json.stringify(map);
    }

    private static void putIf(Map<String, Object> map, String key, String value) {
        if (value != null && !value.trim().isEmpty()) map.put(key, value.trim());
    }

    public static MusicMapping fromMap(Map<String, Object> map) {
        if (map == null || map.isEmpty()) return null;
        MusicMapping m = new MusicMapping();
        m.itemsPath = Json.getString(map, "itemsPath", "").trim();
        m.id = Json.getString(map, "id", "").trim();
        m.title = Json.getString(map, "title", "").trim();
        m.artist = Json.getString(map, "artist", "").trim();
        m.album = Json.getString(map, "album", "").trim();
        m.duration = Json.getString(map, "duration", "").trim();
        String unit = Json.getString(map, "durationUnit", "ms").trim();
        m.durationUnit = unit.isEmpty() ? "ms" : unit;
        m.coverUrl = Json.getString(map, "coverUrl", "").trim();
        m.playUrl = Json.getString(map, "playUrl", "").trim();
        m.lyricsUrl = Json.getString(map, "lyricsUrl", "").trim();
        m.hasMore = Json.getString(map, "hasMore", "").trim();
        m.expiresAt = Json.getString(map, "expiresAt", "").trim();
        m.expiresUnit = Json.getString(map, "expiresUnit", "").trim();
        m.playKind = Json.getString(map, "playKind", "").trim();
        m.version = Json.getString(map, "version", "").trim();
        return m;
    }

    public static MusicMapping fromJson(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        try {
            return fromMap(Json.asObject(Json.parse(text)));
        } catch (Exception e) {
            return null;
        }
    }
}
