package com.taotao.wanxiang.data;

import com.taotao.wanxiang.util.Json;

import java.nio.charset.StandardCharsets;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.Locale;
import java.util.Map;

public final class BackupLogic {

    public static final String APP_ID = "taotao-wanxiang";
    public static final int FORMAT = 1;
    public static final int MAX_BYTES = 64 * 1024 * 1024;
    public static final String SHELF_GROUPS_KEY = "shelf_groups";

    private BackupLogic() {
    }

    public static final class Table {
        public final String name;
        public final String label;
        public final String[] columns;
        public final String[] pkColumns;
        public final String timeColumn;
        public final int cap;

        Table(String name, String label, String[] columns, String[] pkColumns,
              String timeColumn, int cap) {
            this.name = name;
            this.label = label;
            this.columns = columns;
            this.pkColumns = pkColumns;
            this.timeColumn = timeColumn;
            this.cap = cap;
        }
    }

    public static final List<Table> TABLES = new ArrayList<Table>();

    static {
        TABLES.add(new Table("books", "书架",
                new String[]{"name", "author", "intro", "cover_url", "local_path",
                        "charset", "source_url", "book_url", "toc_url",
                        "total_chapters", "last_chapter_title", "last_chapter_index",
                        "last_read_offset", "last_read_anchor", "local_kind",
                        "last_read_time", "add_time", "type"},
                new String[]{"id"}, "last_read_time", 5000));
        TABLES.add(new Table("chapters", "章节目录",
                new String[]{"idx", "title", "url", "start_offset", "end_offset"},
                new String[]{"book_id", "idx"}, null, 200000));
        TABLES.add(new Table("bookmarks", "书签笔记",
                new String[]{"chapter_index", "char_offset", "end_offset", "kind",
                        "chapter_title", "excerpt", "note", "anchor",
                        "create_time", "update_time"},
                new String[]{"id"}, "update_time", 100000));
        TABLES.add(new Table("sources", "书源",
                new String[]{"source_url", "name", "group_name", "enabled",
                        "raw_json", "add_time"},
                new String[]{"source_url"}, "add_time", 10000));
        TABLES.add(new Table("replace_rules", "净化规则",
                new String[]{"name", "pattern", "replacement", "enabled", "group_name"},
                new String[]{"id"}, null, 20000));
        TABLES.add(new Table("reading_time", "阅读时长",
                new String[]{"book_key", "book_name", "type", "day", "seconds"},
                new String[]{"book_key", "type", "day"}, null, 100000));
        TABLES.add(new Table("video_configs", "影视配置",
                new String[]{"name", "source", "raw_json", "parses_json", "add_time"},
                new String[]{"id"}, "add_time", 200));
        TABLES.add(new Table("video_sites", "影视站点",
                new String[]{"key", "name", "type", "api", "searchable", "filterable",
                        "timeout_ms", "header_json", "categories_json", "ext", "enabled"},
                new String[]{"config_id", "key"}, null, 5000));
        TABLES.add(new Table("video_favorites", "影视收藏",
                new String[]{"site_key", "vod_id", "name", "pic", "add_time"},
                new String[]{"site_key", "vod_id"}, null, 10000));
        TABLES.add(new Table("watch_history", "影视历史",
                new String[]{"site_key", "vod_id", "name", "pic", "line_name",
                        "episode_name", "position_ms", "duration_ms", "update_time"},
                new String[]{"site_key", "vod_id"}, "update_time", 10000));
        TABLES.add(new Table("episode_progress", "选集进度",
                new String[]{"site_key", "vod_id", "line_name", "episode_name",
                        "position_ms", "duration_ms", "watched", "update_time"},
                new String[]{"site_key", "vod_id", "line_name", "episode_name"},
                "update_time", 50000));
        TABLES.add(new Table("music_tracks", "音乐曲库",
                new String[]{"kind", "source_key", "source_id", "track_id", "uri",
                        "title", "artist", "album", "duration_ms", "cover_url",
                        "lyrics_url", "liked_at", "last_played_at", "add_time",
                        "available", "rg_present", "rg_gain_db", "rg_peak",
                        "play_count", "lyric_offset_ms"},
                new String[]{"id"}, null, 50000));
        TABLES.add(new Table("music_playlists", "音乐歌单",
                new String[]{"name", "add_time", "update_time"},
                new String[]{"id"}, "update_time", 1000));
        TABLES.add(new Table("music_playlist_items", "歌单曲目",
                new String[]{"sort_order"},
                new String[]{"playlist_id", "track_id"}, null, 100000));
        TABLES.add(new Table("music_sources", "音乐源",
                new String[]{"id", "name", "base_url", "search", "play", "media_hosts",
                        "protocol_version", "mapping_json", "operations_json",
                        "enabled", "sort_order",
                        "config_url", "add_time"},
                new String[]{"id"}, "add_time", 1000));
    }

    public static Table table(String name) {
        for (Table t : TABLES) {
            if (t.name.equals(name)) return t;
        }
        return null;
    }

    public static String str(Map<String, Object> row, String key) {
        Object v = row == null ? null : row.get(key);
        return v == null ? "" : String.valueOf(v);
    }

    public static long num(Map<String, Object> row, String key) {
        Object v = row == null ? null : row.get(key);
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof Boolean) return ((Boolean) v).booleanValue() ? 1 : 0;
        if (v instanceof String) {
            try {
                return Long.parseLong(((String) v).trim());
            } catch (Exception e) {
                return 0;
            }
        }
        return 0;
    }

    public static String bookIdentity(Map<String, Object> row) {
        String bookUrl = stripUrlCredentials(str(row, "book_url").trim());
        String localPath = str(row, "local_path").trim();
        String base;
        if (!bookUrl.isEmpty()) {
            base = "url:" + bookUrl;
        } else if (!localPath.isEmpty()) {
            base = "local:" + localPath;
        } else {
            base = "name:" + str(row, "name").trim() + "|" + str(row, "author").trim()
                    + "|" + stripUrlCredentials(str(row, "source_url").trim());
        }
        return num(row, "type") + "|" + base;
    }

    public static String configIdentity(Map<String, Object> row) {
        return stripUrlCredentials(str(row, "source").trim()) + "|" + str(row, "name").trim();
    }

    public static String playlistIdentity(Map<String, Object> row) {
        return str(row, "name").trim();
    }

    public static String identityOf(String table, Map<String, Object> row) {
        if (row == null) return "";
        switch (table) {
            case "books":
                return bookIdentity(row);
            case "chapters":
                return str(row, "_book") + "|" + num(row, "idx");
            case "bookmarks":
                return str(row, "_book") + "|" + num(row, "kind")
                        + "|" + num(row, "chapter_index")
                        + "|" + num(row, "char_offset")
                        + "|" + num(row, "end_offset")
                        + "|" + str(row, "excerpt").trim();
            case "sources":
                return stripUrlCredentials(str(row, "source_url").trim());
            case "replace_rules":
                return str(row, "name").trim() + "|" + str(row, "pattern")
                        + "|" + str(row, "group_name").trim();
            case "reading_time":
                return stripUrlCredentials(str(row, "book_key")) + "|" + num(row, "type")
                        + "|" + num(row, "day");
            case "video_configs":
                return configIdentity(row);
            case "video_sites":
                return str(row, "_config") + "|" + str(row, "key");
            case "video_favorites":
            case "watch_history":
                return str(row, "site_key") + "|" + str(row, "vod_id");
            case "episode_progress":
                return str(row, "site_key") + "|" + str(row, "vod_id") + "|"
                        + str(row, "line_name") + "|" + str(row, "episode_name");
            case "music_tracks":
                return stripUrlCredentials(str(row, "source_key").trim());
            case "music_playlists":
                return playlistIdentity(row);
            case "music_playlist_items":
                return str(row, "_playlist") + "|" + stripUrlCredentials(str(row, "_track"));
            case "music_sources":
                return str(row, "id").trim();
            default:
                return "";
        }
    }

    public static boolean identityUsable(String table, Map<String, Object> row) {
        String id = identityOf(table, row);
        if (id.isEmpty() || id.replace("|", "").trim().isEmpty()) return false;
        if ("books".equals(table)) {
            return !str(row, "name").trim().isEmpty()
                    || !str(row, "book_url").trim().isEmpty()
                    || !str(row, "local_path").trim().isEmpty();
        }
        if ("chapters".equals(table)) {
            return !str(row, "_book").isEmpty() && row.get("idx") instanceof Number
                    && num(row, "idx") >= 0
                    && ((Number) row.get("idx")).doubleValue() == num(row, "idx");
        }
        if ("bookmarks".equals(table)) {
            long kind = num(row, "kind");
            return !str(row, "_book").isEmpty()
                    && (kind == 0 || kind == 1)
                    && num(row, "chapter_index") >= 0
                    && num(row, "char_offset") >= 0
                    && num(row, "end_offset") >= num(row, "char_offset");
        }
        if ("sources".equals(table)) {
            return !str(row, "source_url").trim().isEmpty();
        }
        if ("replace_rules".equals(table)) {
            return !str(row, "pattern").isEmpty();
        }
        if ("reading_time".equals(table)) {
            return !str(row, "book_key").trim().isEmpty()
                    && num(row, "day") > 0;
        }
        if ("video_favorites".equals(table)
                || "watch_history".equals(table)) {
            return !str(row, "site_key").trim().isEmpty()
                    && !str(row, "vod_id").trim().isEmpty();
        }
        if ("episode_progress".equals(table)) {
            return !str(row, "site_key").trim().isEmpty()
                    && !str(row, "vod_id").trim().isEmpty()
                    && !str(row, "episode_name").trim().isEmpty();
        }
        if ("music_tracks".equals(table)) {
            return !str(row, "source_key").trim().isEmpty();
        }
        if ("video_sites".equals(table)) {
            return !str(row, "_config").replace("|", "").trim().isEmpty()
                    && !str(row, "key").trim().isEmpty();
        }
        if ("music_playlist_items".equals(table)) {
            return !str(row, "_playlist").trim().isEmpty()
                    && !str(row, "_track").trim().isEmpty();
        }
        if ("music_playlists".equals(table)) return !id.isEmpty();
        return true;
    }

    private static boolean credentialKey(String key) {
        String k = key.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
        return k.contains("cookie") || k.contains("authorization")
                || k.contains("password") || k.contains("passwd")
                || k.contains("secret") || k.contains("token")
                || k.equals("auth") || k.contains("credential")
                || k.equals("apikey") || k.equals("xapikey") || k.equals("sessionid");
    }

    public static final int MAX_PREFS = 10_000;
    public static final int MAX_PREF_KEY_LEN = 128;
    public static final int MAX_PREF_VALUE_LEN = 100000;

    public static boolean prefKeyAllowed(String key) {
        if (key == null || key.isEmpty()
                || key.length() > MAX_PREF_KEY_LEN) return false;
        if (credentialKey(key) || key.startsWith(ComicPositionBackup.PREFIX)) return false;
        if (key.startsWith("db_corrupt_") || key.startsWith("mig_")
                || key.startsWith("seed_") || key.startsWith("backfill_")
                || key.startsWith("srcstats_")) {
            return false;
        }
        if (key.equals("music_tree_uris") || key.equals("home_hidden_items")
                || key.equals("music_rg_rescan_v53")
                || key.equals(SHELF_GROUPS_KEY)) {
            return false;
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    public static Object stripCredentials(Object value) {
        if (value instanceof Map) {
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            for (Map.Entry<String, Object> e
                    : ((Map<String, Object>) value).entrySet()) {
                if (credentialKey(e.getKey())) continue;
                out.put(e.getKey(), stripCredentials(e.getValue()));
            }
            return out;
        }
        if (value instanceof List) {
            List<Object> out = new ArrayList<Object>();
            for (Object item : (List<Object>) value) {
                out.add(stripCredentials(item));
            }
            return out;
        }
        if (value instanceof String) {
            String text = ((String) value).trim();
            if ((text.startsWith("{") && text.endsWith("}"))
                    || (text.startsWith("[") && text.endsWith("]"))) {
                try {
                    return Json.stringify(stripCredentials(Json.parse(text)));
                } catch (Exception ignored) {
                    return hasCredentialText(text) ? "" : value;
                }
            }
            if (text.regionMatches(true, 0, "https://", 0, 8)
                    || text.regionMatches(true, 0, "http://", 0, 7) || text.startsWith("/")) {
                return stripUrlCredentials(text);
            }
            if (hasCredentialText(text)) return "";
        }
        return value;
    }

    static boolean hasCredentialText(String text) {
        if (text == null) return false;
        String lower = text.toLowerCase(Locale.ROOT);
        return lower.contains("cookie:") || lower.contains("cookie=")
                || lower.contains("authorization:")
                || lower.contains("authorization=")
                || lower.contains("bearer ")
                || lower.contains("password=") || lower.contains("passwd=")
                || lower.contains("secret=") || lower.contains("token=")
                || lower.contains("api_key=") || lower.contains("apikey=")
                || lower.contains("api-key=") || lower.contains("api-key:")
                || lower.contains("sessionid=")
                || lower.contains("access_token")
                || lower.contains("refresh_token");
    }

    public static String stripUrlCredentials(String url) {
        if (url == null) return null;
        int scheme = url.indexOf("://");
        int start = url.startsWith("//") ? 2 : scheme >= 0 ? scheme + 3 : -1;
        if (start >= 0 && url.indexOf('@', start) >= 0) {
            int end = start;
            while (end < url.length() && "/?#".indexOf(url.charAt(end)) < 0) end++;
            int at = url.lastIndexOf('@', end - 1);
            if (at >= start) url = url.substring(0, start) + url.substring(at + 1);
        }
        int frag = url.indexOf('#');
        String fragment = frag < 0 ? "" : url.substring(frag + 1);
        if (frag >= 0) url = url.substring(0, frag);
        int q = url.indexOf('?');
        if (q >= 0) {
            String kept = cleanQuery(url.substring(q + 1));
            url = url.substring(0, q) + (kept.isEmpty() ? "" : "?" + kept);
        }
        if (!fragment.isEmpty()) {
            int split = fragment.indexOf('?');
            String kept = cleanQuery(fragment.substring(split + 1));
            if (split >= 0) kept = fragment.substring(0, split) + (kept.isEmpty() ? "" : "?" + kept);
            if (!kept.isEmpty() && !hasCredentialText(kept)) url += "#" + kept;
        }
        return url;
    }

    private static String cleanQuery(String query) {
        StringBuilder kept = new StringBuilder();
        for (String pair : query.split("&", -1)) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            String key = eq < 0 ? pair : pair.substring(0, eq);
            if (key.indexOf('%') >= 0) {
                try {
                    key = URLDecoder.decode(key, "UTF-8");
                } catch (Exception invalid) {
                    continue;
                }
            }
            key = key.trim().toLowerCase(Locale.ROOT);
            if (credentialKey(key) || key.equals("sign")
                    || key.equals("signature") || key.equals("expires")
                    || key.startsWith("x-amz-") || key.startsWith("x-oss-")) {
                continue;
            }
            if (kept.length() > 0) kept.append('&');
            kept.append(pair);
        }
        return kept.toString();
    }

    public static String stripCredentialsJson(String raw) {
        if (raw == null || raw.trim().isEmpty()) return raw;
        try {
            Object parsed = Json.parse(raw);
            return Json.stringify(stripCredentials(parsed));
        } catch (Exception e) {
            return hasCredentialText(raw) ? "" : raw;
        }
    }

    private static final Set<String> URL_FIELDS = new HashSet<>(java.util.Arrays.asList(
            "cover_url", "uri", "lyrics_url", "pic", "source_url", "book_url", "toc_url",
            "url", "source", "api", "base_url", "config_url", "search", "play",
            "source_key", "book_key", "_book", "_track"));

    public static Map<String, Object> sanitizeRow(String table,
                                                  Map<String, Object> row) {
        Table t = table(table);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (t == null || row == null) return out;
        for (String col : t.columns) {
            if (row.containsKey(col)) out.put(col, row.get(col));
        }
        for (String ref : new String[]{"_id", "_book", "_config", "_playlist", "_track"}) {
            if (row.containsKey(ref)) out.put(ref, row.get(ref));
        }
        if ("sources".equals(table) || "video_configs".equals(table)) {
            if (out.containsKey("raw_json")) {
                out.put("raw_json", stripCredentialsJson(str(out, "raw_json")));
            }
            if (out.containsKey("parses_json")) {
                out.put("parses_json", stripCredentialsJson(str(out, "parses_json")));
            }
        }
        if ("video_sites".equals(table) && out.containsKey("header_json")) {
            out.put("header_json", stripCredentialsJson(str(out, "header_json")));
        }
        if ("music_sources".equals(table) && out.containsKey("mapping_json")) {
            out.put("mapping_json", stripCredentialsJson(str(out, "mapping_json")));
        }
        if ("music_sources".equals(table) && out.containsKey("operations_json")) {
            out.put("operations_json",
                    stripCredentialsJson(str(out, "operations_json")));
        }
        if ("video_sites".equals(table) && out.get("ext") instanceof String) {
            out.put("ext", stripCredentials(str(out, "ext")));
        }
        if (out.get("_config") instanceof String) {
            String config = str(out, "_config");
            int bar = config.lastIndexOf('|');
            out.put("_config", bar < 0 ? stripUrlCredentials(config)
                    : stripUrlCredentials(config.substring(0, bar)) + config.substring(bar));
        }
        for (Map.Entry<String, Object> e : out.entrySet()) {
            if (e.getValue() instanceof String) {
                String v = (String) e.getValue();
                if (URL_FIELDS.contains(e.getKey())) {
                    v = stripUrlCredentials(v);
                    e.setValue(v);
                }
                int cap = fieldCap(e.getKey());
                if (v.length() > cap) {
                    e.setValue(v.substring(0, cap));
                }
            }
        }
        return out;
    }

    private static int fieldCap(String col) {
        switch (col) {
            case "raw_json":
            case "parses_json":
            case "mapping_json":
            case "operations_json":
            case "header_json":
            case "categories_json":
            case "ext":
                return 2 * 1024 * 1024;
            case "note":
                return 500;
            case "excerpt":
                return 2000;
            case "anchor":
                return 500;
            case "chapter_title":
            case "name":
            case "title":
            case "author":
            case "artist":
            case "album":
            case "book_name":
            case "episode_name":
            case "line_name":
            case "group_name":
                return 500;
            case "intro":
                return 5000;
            case "pattern":
            case "replacement":
                return 5000;
            default:
                return 20000;
        }
    }

    public static Map<String, Object> encodePrefValue(Object v) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (v instanceof String) {
            if (((String) v).length() > MAX_PREF_VALUE_LEN
                    || hasCredentialText((String) v)) return null;
            out.put("t", "s");
            out.put("v", v);
        } else if (v instanceof Boolean) {
            out.put("t", "b");
            out.put("v", v);
        } else if (v instanceof Integer) {
            out.put("t", "i");
            out.put("v", v);
        } else if (v instanceof Long) {
            out.put("t", "l");
            out.put("v", v);
        } else if (v instanceof Float) {
            out.put("t", "f");
            out.put("v", ((Float) v).doubleValue());
        } else if (v instanceof java.util.Set) {
            List<Object> items = new ArrayList<Object>();
            for (Object item : (java.util.Set<?>) v) {
                if (item == null) continue;
                String s = String.valueOf(item);
                if (s.length() > 500 || hasCredentialText(s)) continue;
                items.add(s);
                if (items.size() >= 1000) break;
            }
            out.put("t", "ss");
            out.put("v", items);
        } else {
            return null;
        }
        return out;
    }

    public static Map<String, Object> sanitizePrefs(Map<String, Object> raw) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (raw == null) return out;
        for (Map.Entry<String, Object> e : raw.entrySet()) {
            if (!prefKeyAllowed(e.getKey())) continue;
            Map<String, Object> encoded = encodePrefValue(e.getValue());
            if (encoded != null) {
                checkPrefsCount(out.size() + 1);
                out.put(e.getKey(), encoded);
            }
        }
        return out;
    }

    public static Map<String, Object> shelfGroupsToBackup(String encoded,
            Map<Long, String> bookIdentityById) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        List<Object> names = new ArrayList<Object>();
        Map<String, Object> assign = new LinkedHashMap<String, Object>();
        if (encoded != null) {
            for (String line : encoded.split("\n")) {
                String[] parts = line.split("\t", -1);
                if (parts.length == 2 && "g".equals(parts[0])) {
                    String name = dec(parts[1]);
                    if (name != null && !name.isEmpty() && !names.contains(name)) {
                        names.add(name);
                    }
                } else if (parts.length == 3 && "b".equals(parts[0])) {
                    try {
                        long id = Long.parseLong(parts[1]);
                        String group = dec(parts[2]);
                        String identity = bookIdentityById == null
                                ? null : bookIdentityById.get(id);
                        if (group != null && identity != null) {
                            assign.put(identity, group);
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        out.put("names", names);
        out.put("assign", assign);
        return out;
    }

    public static String mergeShelfGroups(String currentEncoded,
            Map<String, Object> backupGroups, Map<String, Long> bookIdByIdentity) {
        List<String> names = new ArrayList<String>();
        Map<Long, String> assign = new LinkedHashMap<Long, String>();
        if (currentEncoded != null) {
            for (String line : currentEncoded.split("\n")) {
                String[] parts = line.split("\t", -1);
                if (parts.length == 2 && "g".equals(parts[0])) {
                    String name = dec(parts[1]);
                    if (name != null && !name.isEmpty() && !names.contains(name)) {
                        names.add(name);
                    }
                } else if (parts.length == 3 && "b".equals(parts[0])) {
                    try {
                        long id = Long.parseLong(parts[1]);
                        String group = dec(parts[2]);
                        if (group != null && names.contains(group)) {
                            assign.put(id, group);
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        if (backupGroups != null) {
            for (Object item : Json.asArray(backupGroups.get("names"))) {
                String name = Json.asString(item, "").trim();
                if (!name.isEmpty() && name.length() <= 20
                        && !names.contains(name) && names.size() < 50) {
                    names.add(name);
                }
            }
            Map<String, Object> incoming = Json.asObject(backupGroups.get("assign"));
            for (Map.Entry<String, Object> e : incoming.entrySet()) {
                Long bookId = bookIdByIdentity == null
                        ? null : bookIdByIdentity.get(e.getKey());
                String group = Json.asString(e.getValue(), "").trim();
                if (bookId != null && bookId > 0 && names.contains(group)
                        && !assign.containsKey(bookId)) {
                    assign.put(bookId, group);
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String name : names) {
            sb.append("g\t").append(enc(name)).append('\n');
        }
        for (Map.Entry<Long, String> e : assign.entrySet()) {
            sb.append("b\t").append(e.getKey()).append('\t')
                    .append(enc(e.getValue())).append('\n');
        }
        return sb.toString();
    }

    private static String enc(String s) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }

    private static String dec(String s) {
        try {
            return new String(Base64.getUrlDecoder().decode(s),
                    StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private static void checkAddress(Table t, Map<String, Object> row, Map<String, String> seen) {
        String column;
        switch (t.name) {
            case "books":
                if (!str(row, "book_url").trim().isEmpty()) column = "book_url";
                else if (str(row, "local_path").trim().isEmpty()) column = "source_url";
                else return;
                break;
            case "sources": column = "source_url"; break;
            case "video_configs": column = "source"; break;
            case "music_tracks": column = "source_key"; break;
            case "reading_time": column = "book_key"; break;
            default: return;
        }
        String raw = str(row, column).trim();
        String previous = seen.put(identityOf(t.name, row), raw);
        if (previous != null && !previous.equals(raw)) {
            throw new IllegalArgumentException(t.label + "有多个地址脱敏后相同，无法安全合并");
        }
    }

    public static Map<String, Object> buildDocument(
            Map<String, List<Map<String, Object>>> tables,
            Map<String, Object> mainPrefs, Map<String, Object> readerPrefs,
            String shelfGroupsEncoded, long exportedAt, String appVersion,
            int dbVersion) {
        Map<String, Object> doc = new LinkedHashMap<String, Object>();
        doc.put("app", APP_ID);
        doc.put("format", FORMAT);
        doc.put("exported_at", exportedAt);
        doc.put("app_version", appVersion == null ? "" : appVersion);
        doc.put("db_version", dbVersion);
        Map<String, Object> tablesOut = new LinkedHashMap<String, Object>();
        Map<Long, String> bookIdentityById = new LinkedHashMap<Long, String>();
        for (Table t : TABLES) {
            List<Object> rowsOut = new ArrayList<Object>();
            List<Map<String, Object>> rows = tables == null ? null : tables.get(t.name);
            if (rows != null) {
                checkRowCount(t, rows.size());
                Map<String, String> seen = new java.util.HashMap<>();
                for (Map<String, Object> row : rows) {
                    checkAddress(t, row, seen);
                    Map<String, Object> clean = sanitizeRow(t.name, row);
                    if (!identityUsable(t.name, clean)) continue;
                    rowsOut.add(clean);
                    if ("books".equals(t.name) && clean.containsKey("_id")) {
                        bookIdentityById.put(num(clean, "_id"), bookIdentity(clean));
                    }
                }
            }
            tablesOut.put(t.name, rowsOut);
        }
        doc.put("tables", tablesOut);
        Map<String, Object> settings = new LinkedHashMap<String, Object>();
        settings.put("main", sanitizePrefs(mainPrefs));
        settings.put("reader", sanitizePrefs(readerPrefs));
        doc.put("settings", settings);
        doc.put("comic_positions", ComicPositionBackup.export(mainPrefs, bookIdentityById));
        doc.put("shelf_groups",
                shelfGroupsToBackup(shelfGroupsEncoded, bookIdentityById));
        return doc;
    }

    public static Map<String, Object> validate(Object parsed) {
        Map<String, Object> doc = Json.asObject(parsed);
        if (!APP_ID.equals(Json.asString(doc.get("app"), ""))) {
            throw new IllegalArgumentException("不是涛涛万象备份文件");
        }
        long format = num(doc, "format");
        if (format < 1 || format > FORMAT) {
            throw new IllegalArgumentException("备份格式版本不支持，请升级应用后重试");
        }
        if (!(doc.get("tables") instanceof Map)) {
            throw new IllegalArgumentException("备份文件损坏：缺少数据区");
        }
        ComicPositionBackup.validate(doc);
        return doc;
    }

    public static byte[] encodeExport(String json) {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES) {
            throw new IllegalArgumentException("备份超过 64 MiB，未写入文件");
        }
        return bytes;
    }

    static void checkRowCount(Table table, int count) {
        if (count > table.cap) {
            throw new IllegalArgumentException(table.label + "超过备份上限 " + table.cap + " 条");
        }
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> rowsOf(Map<String, Object> doc,
                                                   String table) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        Map<String, Object> tables = Json.asObject(doc.get("tables"));
        Table t = table(table);
        if (t == null) return out;
        List<Object> rows = Json.asArray(tables.get(table));
        checkRowCount(t, rows.size());
        Map<String, String> seen = new java.util.HashMap<>();
        for (Object item : rows) {
            if (item instanceof Map) {
                checkAddress(t, (Map<String, Object>) item, seen);
                Map<String, Object> clean =
                        sanitizeRow(table, (Map<String, Object>) item);
                if (identityUsable(table, clean)) out.add(clean);
            }
        }
        return out;
    }

    public static final class Action {
        public final String table;
        public final Map<String, Object> row;
        public final Map<String, Object> existing;

        Action(String table, Map<String, Object> row,
               Map<String, Object> existing) {
            this.table = table;
            this.row = row;
            this.existing = existing;
        }
    }

    public static final class TablePlan {
        public int insert;
        public int update;
        public int skip;
    }

    public static final class Plan {
        public final List<Action> actions = new ArrayList<Action>();
        public final Map<String, TablePlan> byTable =
                new LinkedHashMap<String, TablePlan>();
        public int settingsMain;
        public int settingsReader;
        public int shelfGroupNames;
        public int unresolvedVideo;
        public int preservedParents;

        public TablePlan of(String table) {
            TablePlan p = byTable.get(table);
            if (p == null) {
                p = new TablePlan();
                byTable.put(table, p);
            }
            return p;
        }

        public int totalInsert() {
            int n = 0;
            for (TablePlan p : byTable.values()) n += p.insert;
            return n;
        }

        public int totalUpdate() {
            int n = 0;
            for (TablePlan p : byTable.values()) n += p.update;
            return n;
        }

        public int totalSkip() {
            int n = 0;
            for (TablePlan p : byTable.values()) n += p.skip;
            return n;
        }
    }

    private static void protectIncomplete(Table table,
            Map<String, Map<String, Object>> current, Map<String, Map<String, Object>> incoming,
            Map<String, Action> refreshed, Plan plan) {
        if (refreshed.isEmpty()) return;
        boolean chapters = "chapters".equals(table.name);
        String ref = chapters ? "_book" : "_config";
        String address = chapters ? "url" : "api";
        Set<String> partial = new HashSet<>();
        for (Map.Entry<String, Map<String, Object>> e : current.entrySet()) {
            String parent = str(e.getValue(), ref);
            if (!refreshed.containsKey(parent)) continue;
            Map<String, Object> replacement = incoming.get(e.getKey());
            if (replacement == null || (!str(e.getValue(), address).isEmpty()
                    && replacement.containsKey(address) && str(replacement, address).trim().isEmpty())) {
                partial.add(parent);
            }
        }
        if (chapters) {
            Map<String, Integer> counts = new LinkedHashMap<>();
            for (Map<String, Object> child : incoming.values()) {
                String parent = str(child, ref);
                Action action = refreshed.get(parent);
                if (action == null) continue;
                counts.put(parent, counts.getOrDefault(parent, 0) + 1);
                long total = num(action.row, "total_chapters");
                if (action.row.containsKey("total_chapters") && num(child, "idx") >= total) {
                    partial.add(parent);
                }
            }
            for (Map.Entry<String, Action> e : refreshed.entrySet()) {
                long total = num(e.getValue().row, "total_chapters");
                if (counts.getOrDefault(e.getKey(), 0) < total) partial.add(e.getKey());
            }
        }
        if (chapters && !partial.isEmpty()) {
            int count = incoming.size();
            incoming.values().removeIf(child -> partial.contains(str(child, ref)));
            plan.of(table.name).skip += count - incoming.size();
        }
        for (String parent : partial) {
            Action action = refreshed.remove(parent);
            if (action == null) continue;
            plan.preservedParents++;
            long index = num(action.row, "last_chapter_index");
            long count = num(action.existing, "total_chapters");
            if (chapters && index >= 0 && (count <= 0 || index < count)) {
                for (String key : new String[]{"source_url", "toc_url", "total_chapters", "last_chapter_title",
                        "local_path", "charset", "local_kind"}) {
                    action.row.remove(key);
                }
            } else {
                plan.actions.remove(action);
                TablePlan stats = plan.of(action.table);
                stats.update--;
                stats.skip++;
            }
        }
    }

    private static void preserveLocalAddresses(Map<String, Object> local, Map<String, Object> merged) {
        for (Map.Entry<String, Object> e : merged.entrySet()) {
            String key = e.getKey();
            if (!(e.getValue() instanceof String) || !(local.get(key) instanceof String)) continue;
            String original = (String) local.get(key);
            if (original.equals(e.getValue())) continue;
            Object redacted;
            if (URL_FIELDS.contains(key)) redacted = stripUrlCredentials(original);
            else if (key.endsWith("_json")) redacted = stripCredentialsJson(original);
            else if ("ext".equals(key)) redacted = stripCredentials(original);
            else continue;
            if (e.getValue().equals(redacted)) e.setValue(original);
        }
    }

    public static Plan plan(Map<String, List<Map<String, Object>>> existing,
                            Map<String, Object> doc) {
        Plan plan = new Plan();
        Map<String, Action> refreshedBooks = new LinkedHashMap<>();
        Map<String, Action> refreshedConfigs = new LinkedHashMap<>();
        BackupVideoLinks localVideo = new BackupVideoLinks();
        BackupVideoLinks backupVideo = new BackupVideoLinks();
        for (Table t : TABLES) {
            boolean videoRecord = BackupVideoLinks.isRecord(t.name);
            Map<String, Map<String, Object>> existingById =
                    new LinkedHashMap<String, Map<String, Object>>();
            List<Map<String, Object>> current =
                    existing == null ? null : existing.get(t.name);
            if (current != null) {
                Map<String, String> seen = new java.util.HashMap<>();
                for (Map<String, Object> row : current) {
                    checkAddress(t, row, seen);
                    localVideo.index(t.name, row);
                    String id = videoRecord ? localVideo.identity(t.name, row, false)
                            : identityOf(t.name, row);
                    if (!id.isEmpty() && !existingById.containsKey(id)) {
                        existingById.put(id, row);
                    }
                }
            }
            Map<String, Map<String, Object>> deduped =
                    new LinkedHashMap<String, Map<String, Object>>();
            TablePlan tp = plan.of(t.name);
            for (Map<String, Object> incoming : rowsOf(doc, t.name)) {
                backupVideo.index(t.name, incoming);
                String id = videoRecord ? backupVideo.identity(t.name, incoming, true)
                        : identityOf(t.name, incoming);
                if (id.isEmpty()) {
                    tp.skip++;
                    if (videoRecord) plan.unresolvedVideo++;
                    continue;
                }
                Map<String, Object> kept = deduped.get(id);
                if (kept == null) {
                    deduped.put(id, incoming);
                } else {
                    tp.skip++;
                    if (t.timeColumn != null
                            && num(incoming, t.timeColumn)
                                    > num(kept, t.timeColumn)) {
                        deduped.put(id, incoming);
                    }
                }
            }
            if ("chapters".equals(t.name)) {
                protectIncomplete(t, existingById, deduped, refreshedBooks, plan);
            } else if ("video_sites".equals(t.name)) {
                protectIncomplete(t, existingById, deduped, refreshedConfigs, plan);
            }
            for (Map.Entry<String, Map<String, Object>> e
                    : deduped.entrySet()) {
                String id = e.getKey();
                Map<String, Object> incoming = e.getValue();
                Map<String, Object> local = existingById.get(id);
                boolean freshParent =
                        ("chapters".equals(t.name)
                                && refreshedBooks.containsKey(
                                        str(incoming, "_book")))
                        || ("video_sites".equals(t.name)
                                && refreshedConfigs.containsKey(
                                        str(incoming, "_config")));
                if (local == null) {
                    tp.insert++;
                    plan.actions.add(new Action(t.name, incoming, null));
                    continue;
                }
                Map<String, Object> merged = freshParent ? incoming : mergeRow(t, local, incoming);
                if (merged == null) {
                    tp.skip++;
                } else {
                    preserveLocalAddresses(local, merged);
                    tp.update++;
                    Action action = new Action(t.name, merged, local);
                    plan.actions.add(action);
                    if ("books".equals(t.name)) refreshedBooks.put(id, action);
                    if ("video_configs".equals(t.name)) {
                        refreshedConfigs.put(id, action);
                    }
                }
            }
        }
        Map<String, Object> settings = Json.asObject(doc.get("settings"));
        plan.settingsMain = countAllowedPrefs(Json.asObject(settings.get("main")));
        plan.settingsReader = countAllowedPrefs(Json.asObject(settings.get("reader")));
        Map<String, Object> groups = Json.asObject(doc.get("shelf_groups"));
        plan.shelfGroupNames = Json.asArray(groups.get("names")).size();
        return plan;
    }

    private static int countAllowedPrefs(Map<String, Object> prefs) {
        int n = 0;
        for (Map.Entry<String, Object> e : prefs.entrySet()) {
            if (!prefKeyAllowed(e.getKey())) continue;
            Map<String, Object> item = Json.asObject(e.getValue());
            Object v = item.get("v");
            if (v instanceof String
                    && (((String) v).length() > MAX_PREF_VALUE_LEN
                            || hasCredentialText((String) v))) {
                continue;
            }
            checkPrefsCount(++n);
        }
        return n;
    }

    static void checkPrefsCount(int count) {
        if (count > MAX_PREFS) throw new IllegalArgumentException("设置超过备份上限 " + MAX_PREFS + " 项");
    }

    static Map<String, Object> mergeRow(Table t, Map<String, Object> local,
                                        Map<String, Object> incoming) {
        switch (t.name) {
            case "chapters":
            case "replace_rules":
            case "video_sites":
            case "video_favorites":
            case "music_playlist_items":
                return null;
            case "reading_time": {
                if (num(incoming, "seconds") <= num(local, "seconds")) return null;
                Map<String, Object> merged = new LinkedHashMap<String, Object>(local);
                merged.put("seconds", num(incoming, "seconds"));
                if (str(merged, "book_name").isEmpty()) {
                    merged.put("book_name", str(incoming, "book_name"));
                }
                return merged;
            }
            case "music_tracks":
                return mergeTrack(local, incoming);
            case "music_playlists": {
                long newer = Math.max(num(local, "update_time"),
                        num(incoming, "update_time"));
                if (newer == num(local, "update_time")) return null;
                Map<String, Object> merged = new LinkedHashMap<String, Object>(local);
                merged.put("update_time", newer);
                return merged;
            }
            case "books": {
                if (num(incoming, "last_read_time")
                        <= num(local, "last_read_time")) {
                    return null;
                }
                Map<String, Object> merged = new LinkedHashMap<String, Object>(incoming);
                if (str(merged, "cover_url").isEmpty()) {
                    merged.put("cover_url", str(local, "cover_url"));
                }
                if (str(merged, "intro").isEmpty()) {
                    merged.put("intro", str(local, "intro"));
                }
                merged.put("add_time", Math.min(
                        num(local, "add_time") > 0 ? num(local, "add_time")
                                : num(incoming, "add_time"),
                        num(incoming, "add_time") > 0 ? num(incoming, "add_time")
                                : num(local, "add_time")));
                return merged;
            }
            default: {
                if (t.timeColumn == null) return null;
                if (num(incoming, t.timeColumn) <= num(local, t.timeColumn)) {
                    return null;
                }
                return new LinkedHashMap<String, Object>(incoming);
            }
        }
    }

    private static Map<String, Object> mergeTrack(Map<String, Object> local,
                                                  Map<String, Object> incoming) {
        Map<String, Object> merged = new LinkedHashMap<String, Object>(local);
        boolean changed = false;
        for (String col : new String[]{"liked_at", "last_played_at", "play_count"}) {
            long value = Math.max(num(local, col), num(incoming, col));
            if (value != num(local, col)) changed = true;
            merged.put(col, value);
        }
        if (num(incoming, "last_played_at") > num(local, "last_played_at")
                && num(incoming, "lyric_offset_ms")
                        != num(local, "lyric_offset_ms")) {
            merged.put("lyric_offset_ms", num(incoming, "lyric_offset_ms"));
            changed = true;
        }
        for (String col : new String[]{"title", "artist", "album", "cover_url",
                "lyrics_url", "uri", "source_id", "track_id"}) {
            if (str(local, col).isEmpty() && !str(incoming, col).isEmpty()) {
                merged.put(col, incoming.get(col));
                changed = true;
            }
        }
        if (num(local, "duration_ms") <= 0 && num(incoming, "duration_ms") > 0) {
            merged.put("duration_ms", num(incoming, "duration_ms"));
            changed = true;
        }
        if (num(local, "rg_present") == 0 && num(incoming, "rg_present") != 0) {
            merged.put("rg_present", incoming.get("rg_present"));
            merged.put("rg_gain_db", incoming.get("rg_gain_db"));
            merged.put("rg_peak", incoming.get("rg_peak"));
            changed = true;
        }
        return changed ? merged : null;
    }

    public static String summaryLine(Plan plan, Map<String, Object> doc) {
        StringBuilder sb = new StringBuilder();
        for (Table t : TABLES) {
            TablePlan tp = plan.byTable.get(t.name);
            if (tp == null || tp.insert + tp.update + tp.skip == 0) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(t.label).append("：新增 ").append(tp.insert)
                    .append("，更新 ").append(tp.update)
                    .append("，跳过 ").append(tp.skip);
        }
        if (plan.settingsMain + plan.settingsReader > 0) {
            if (sb.length() > 0) sb.append('\n');
            sb.append("设置：").append(plan.settingsMain + plan.settingsReader)
                    .append(" 项将覆盖当前设置");
        }
        if (sb.length() == 0) {
            sb.append("备份中没有可导入的数据");
        }
        if (plan.preservedParents > 0) {
            sb.append("\n目录或站点不完整，将保留本机数据：").append(plan.preservedParents);
        }
        if (plan.unresolvedVideo > 0) {
            sb.append("\n无法匹配站点，跳过影视记录：").append(plan.unresolvedVideo);
        }
        sb.append("\n已有更新的数据不会被旧备份覆盖。");
        return sb.toString();
    }
}
