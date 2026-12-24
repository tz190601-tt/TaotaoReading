package com.taotao.wanxiang.music;

import com.taotao.wanxiang.util.Json;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class MusicSourceParser {

    public static final int MAX_CONFIG_BYTES = 2 * 1024 * 1024;
    public static final int MAX_SOURCES = 100;

    public static final class Result {
        public final List<MusicSource> sources = new ArrayList<>();
        public final List<String> errors = new ArrayList<>();

        public boolean ok() {
            return !sources.isEmpty();
        }
    }

    public static final class SearchResult {
        public final List<MusicTrack> tracks = new ArrayList<>();
        public boolean hasMore;
    }

    public static final class PlayResult {
        public String url = "";
        public long expiresAt;
        public long expiresAtMs;
        public String playKind = "";
        public String version = "";
        public String lyricsUrl = "";

        public boolean isPreview() {
            return MusicV3.isPreview(playKind);
        }
    }

    private MusicSourceParser() {}

    public static Result parseConfig(String text) {
        Result result = new Result();
        if (text == null || text.trim().isEmpty()) {
            result.errors.add("配置为空");
            return result;
        }
        if (text.length() > MAX_CONFIG_BYTES) {
            result.errors.add("配置超过 2 MiB 上限");
            return result;
        }
        Object root;
        try {
            root = Json.parse(text);
        } catch (Exception e) {
            result.errors.add("配置不是有效 JSON");
            return result;
        }
        Map<String, Object> map = Json.asObject(root);
        if (map.isEmpty()) {
            result.errors.add("配置根节点必须是对象");
            return result;
        }
        Object version = map.get("version");
        if (!(version instanceof Number)
                || (((Number) version).doubleValue() != 1.0
                && ((Number) version).doubleValue() != 2.0
                && ((Number) version).doubleValue() != 3.0)) {
            result.errors.add("不支持的配置版本（只支持 1/2/3）");
            return result;
        }
        int protocolVersion = (int) ((Number) version).doubleValue();
        List<Object> arr = Json.asArray(map.get("sources"));
        if (arr.isEmpty()) {
            result.errors.add("配置缺少 sources");
            return result;
        }
        if (arr.size() > MAX_SOURCES) {
            result.errors.add("单次导入超过 100 个源");
            return result;
        }
        Set<String> seenIds = new HashSet<>();
        for (int i = 0; i < arr.size(); i++) {
            Map<String, Object> item = Json.asObject(arr.get(i));
            if (item.isEmpty()) {
                result.errors.add("第 " + (i + 1) + " 个源格式错误");
                continue;
            }
            MusicSource s = new MusicSource();
            s.id = Json.getString(item, "id", "").trim();
            s.name = Json.getString(item, "name", "").trim();
            s.baseUrl = Json.getString(item, "baseUrl", "").trim();
            s.search = Json.getString(item, "search", "").trim();
            s.play = Json.getString(item, "play", "").trim();
            s.protocolVersion = protocolVersion;
            String dangerous = MusicV3.findDangerousKey(item);
            if (dangerous != null) {
                result.errors.add((s.name.isEmpty()
                        ? "第 " + (i + 1) + " 个源" : s.name)
                        + "：禁止配置 " + dangerous
                        + "（不执行脚本、不保存登录凭证）");
                continue;
            }
            if (item.get("operations") != null) {
                if (protocolVersion != 3) {
                    result.errors.add((s.name.isEmpty()
                            ? "第 " + (i + 1) + " 个源" : s.name)
                            + "：operations 只支持 version 3");
                    continue;
                }
                String[] opError = new String[1];
                java.util.Map<String, MusicV3.Operation> ops =
                        MusicV3.parseOperations(item.get("operations"), opError);
                if (ops == null) {
                    result.errors.add((s.name.isEmpty()
                            ? "第 " + (i + 1) + " 个源" : s.name)
                            + "：" + opError[0]);
                    continue;
                }
                s.operationsJson = MusicV3.operationsToJson(ops);
            } else if (protocolVersion == 3) {
                result.errors.add((s.name.isEmpty()
                        ? "第 " + (i + 1) + " 个源" : s.name)
                        + "：version 3 必须提供 operations");
                continue;
            }
            if (item.get("mapping") != null) {
                s.mapping = MusicMapping.fromMap(Json.asObject(item.get("mapping")));
                if (s.mapping == null) {
                    result.errors.add((s.name.isEmpty()
                            ? "第 " + (i + 1) + " 个源" : s.name)
                            + "：mapping 必须是对象");
                    continue;
                }
            }
            List<Object> hosts = Json.asArray(item.get("mediaHosts"));
            if (hosts != null) {
                for (Object h : hosts) {
                    String host = Json.asString(h, "").trim().toLowerCase(java.util.Locale.ROOT);
                    if (!host.isEmpty() && !s.mediaHosts.contains(host)) s.mediaHosts.add(host);
                }
            }
            String error = validate(s);
            if (error != null) {
                result.errors.add((s.name.isEmpty() ? "第 " + (i + 1) + " 个源" : s.name) + "：" + error);
                continue;
            }
            if (!seenIds.add(s.id)) {
                result.errors.add(s.name + "：源 ID 重复");
                continue;
            }
            if (s.name.isEmpty()) s.name = s.host();
            result.sources.add(s);
        }
        return result;
    }

    public static String validate(MusicSource s) {
        if (s.id.isEmpty()) return "缺少 id";
        if (!s.id.matches("[A-Za-z0-9._-]{1,64}")) return "id 只能含字母数字与 ._-";
        if (!MusicLogic.isHttps(s.baseUrl) || MusicLogic.hostOf(s.baseUrl).isEmpty()
                || s.baseUrl.contains("?") || s.baseUrl.contains("#")
                || s.baseUrl.contains("\\")
                || !MusicLogic.hostAllowed(s.baseUrl, s.baseUrl, null)) {
            return "baseUrl 必须是 HTTPS 地址";
        }
        if (s.protocolVersion < 1 || s.protocolVersion > 3) {
            return "不支持的配置版本（只支持 1/2/3）";
        }
        if (s.protocolVersion == 3) {
            if (s.operationsJson == null || s.operationsJson.trim().isEmpty()) {
                return "version 3 必须提供 operations";
            }
            String[] opError = new String[1];
            java.util.Map<String, MusicV3.Operation> ops = null;
            try {
                ops = MusicV3.parseOperations(
                        com.taotao.wanxiang.util.Json.parse(s.operationsJson),
                        opError);
            } catch (Exception e) {
                return "operations 不是有效 JSON";
            }
            if (ops == null) return opError[0];
            if (!s.search.isEmpty() && !sameOriginPath(s.baseUrl, s.search)) {
                return "search 只能是同源相对路径";
            }
            if (!s.play.isEmpty() && !sameOriginPath(s.baseUrl, s.play)) {
                return "play 只能是同源相对路径";
            }
        } else {
            if (s.operationsJson != null && !s.operationsJson.trim().isEmpty()) {
                return "operations 只支持 version 3";
            }
            if (s.search.isEmpty() || !s.search.contains("{query}")) {
                return "search 必须包含 {query}";
            }
            boolean directPlay = s.mapping != null && s.mapping.hasPlayUrl();
            if (s.play.isEmpty()) {
                if (!directPlay) return "play 必须包含 {id}";
            } else if (!s.play.contains("{id}")) {
                return "play 必须包含 {id}";
            }
            if (!sameOriginPath(s.baseUrl, s.search)
                    || (!s.play.isEmpty() && !sameOriginPath(s.baseUrl, s.play))) {
                return "search/play 只能是同源相对路径";
            }
        }
        if (s.mapping != null) {
            String mappingError = s.mapping.validate();
            if (mappingError != null) return mappingError;
        }
        if (s.mediaHosts.size() > 64) return "mediaHosts 超过 64 个";
        for (String host : s.mediaHosts) {
            if (!MusicLogic.validMediaHost(host)) {
                return "mediaHosts 含无效域名";
            }
            if (s.protocolVersion == 3 && host.contains("*")) {
                return "version 3 的 mediaHosts 只能写精确域名";
            }
        }
        return null;
    }

    private static boolean sameOriginPath(String baseUrl, String path) {
        if (path.startsWith("http://") || path.startsWith("https://") || path.startsWith("//")) {
            return false;
        }
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c <= ' ' || c == 0x7F || c == '\\') return false;
        }
        return true;
    }

    private static String capField(String value) {
        if (value == null) return "";
        return value.length() > 512 ? value.substring(0, 512) : value;
    }

    public static SearchResult parseSearch(String text, MusicSource source) {
        SearchResult result = new SearchResult();
        if (text == null || text.trim().isEmpty()) return result;
        Object root = Json.parse(text);
        if (source.mapping != null) return parseSearchMapped(root, source);
        Map<String, Object> map = Json.asObject(root);
        List<Object> items = Json.asArray(map.get("items"));
        result.hasMore = Json.getBool(map, "hasMore", false);
        if (items.isEmpty()) items = Json.asArray(root);
        java.util.Set<String> seenKeys = new java.util.HashSet<>();
        for (Object o : items) {
            if (result.tracks.size() >= 200) break;
            Map<String, Object> item = Json.asObject(o);
            if (item.isEmpty()) continue;
            String id = capField(Json.getString(item, "id", "").trim());
            if (id.isEmpty()) {
                Object rawId = item.get("id");
                if (rawId instanceof Number) id = String.valueOf(((Number) rawId).longValue());
            }
            String title = Json.getString(item, "title", "").trim();
            String artist = Json.getString(item, "artist", "").trim();
            if (id.isEmpty() || title.isEmpty()) continue;
            MusicTrack t = new MusicTrack();
            t.kind = MusicTrack.KIND_ONLINE;
            t.sourceId = source.id;
            t.trackId = id;
            t.sourceKey = MusicLogic.onlineSourceKey(source.id, id);
            t.title = capField(title);
            t.artist = capField(artist);
            t.playKind = declaredKind(source, Json.getString(item, "playKind", ""));
            t.album = capField(Json.getString(item, "album", "").trim());
            t.version = capField(Json.getString(item, "version", "").trim());
            Object dur = item.get("durationMs");
            if (dur instanceof Number) t.durationMs = ((Number) dur).longValue();
            String cover = Json.getString(item, "coverUrl", "").trim();
            if (MusicLogic.hostAllowed(cover, source.baseUrl, source.mediaHosts)) {
                t.coverUrl = cover;
            }
            if (seenKeys.add(t.sourceKey)) result.tracks.add(t);
        }
        return result;
    }

    private static SearchResult parseSearchMapped(Object root, MusicSource source) {
        SearchResult result = new SearchResult();
        MusicMapping m = source.mapping;
        Object itemsValue = m.itemsPath == null || m.itemsPath.trim().isEmpty()
                ? root : MusicMapping.eval(root, m.itemsPath);
        List<Object> items = Json.asArray(itemsValue);
        if (m.hasMore != null && !m.hasMore.trim().isEmpty()) {
            result.hasMore = MusicMapping.asBool(MusicMapping.eval(root, m.hasMore));
        }
        java.util.Set<String> seenKeys = new java.util.HashSet<>();
        for (Object o : items) {
            if (result.tracks.size() >= 200) break;
            if (Json.asObject(o).isEmpty()) continue;
            String id = capField(MusicMapping.asText(MusicMapping.eval(o, m.id)));
            String title = MusicMapping.asText(MusicMapping.eval(o, m.title));
            if (id.isEmpty() || title.isEmpty()) continue;
            MusicTrack t = new MusicTrack();
            t.kind = MusicTrack.KIND_ONLINE;
            t.sourceId = source.id;
            t.trackId = id;
            t.sourceKey = MusicLogic.onlineSourceKey(source.id, id);
            t.title = capField(title);
            t.artist = capField(MusicMapping.asText(MusicMapping.eval(o, m.artist)));
            t.album = capField(MusicMapping.asText(MusicMapping.eval(o, m.album)));
            t.version = capField(MusicMapping.asText(MusicMapping.eval(o, m.version)));
            t.playKind = declaredKind(source, m.playKind == null || m.playKind.isEmpty()
                    ? "" : MusicMapping.asText(MusicMapping.eval(o, m.playKind)));
            t.durationMs = m.durationMs(MusicMapping.eval(o, m.duration));
            String cover = MusicMapping.asText(MusicMapping.eval(o, m.coverUrl));
            if (MusicLogic.hostAllowed(cover, source.baseUrl, source.mediaHosts)) {
                t.coverUrl = cover;
            }
            String play = MusicMapping.asText(MusicMapping.eval(o, m.playUrl));
            if (play.isEmpty() && m.playUrl != null
                    && m.playUrl.contains("{id}")) {
                String path = m.playUrl.replace("{id}",
                        MusicLogic.encode(id));
                play = path.startsWith("https://") ? path
                        : source.baseUrl.replaceAll("/+$", "")
                        + (path.startsWith("/") ? path : "/" + path);
            }
            if (MusicLogic.hostAllowed(play, source.baseUrl, source.mediaHosts)) {
                t.playUrl = play;
            }
            String lyrics = MusicMapping.asText(MusicMapping.eval(o, m.lyricsUrl));
            if (MusicLogic.hostAllowed(lyrics, source.baseUrl, source.mediaHosts)) {
                t.lyricsUrl = lyrics;
            }
            if (seenKeys.add(t.sourceKey)) result.tracks.add(t);
        }
        return result;
    }

    static String declaredKind(MusicSource source, String value) {
        String kind = MusicV3.normalizePlayKind(value);
        if (!kind.isEmpty()) return kind;
        String mapping = source.mapping == null ? "" : String.valueOf(source.mapping.playUrl);
        String name = String.valueOf(source.name);
        if (mapping.toLowerCase(java.util.Locale.ROOT).contains("previewurl")
                || name.contains("试听") || name.contains("試聽")) return "preview";
        return "";
    }

    public static PlayResult parsePlay(String text, MusicSource source) {
        PlayResult result = new PlayResult();
        if (text == null || text.trim().isEmpty()) return result;
        String trimmed = text.trim();
        if (trimmed.startsWith("https://")) {
            if (MusicLogic.hostAllowed(trimmed, source.baseUrl, source.mediaHosts)) {
                result.url = trimmed;
            }
            return result;
        }
        Object root;
        try {
            root = Json.parse(trimmed);
        } catch (Exception e) {
            return result;
        }
        Map<String, Object> map = Json.asObject(root);
        if (map.isEmpty()) return result;
        MusicMapping m = source.mapping;
        String url = "";
        String lyrics = "";
        Object expiresValue = null;
        String expiresUnit = "";
        String playKind = "";
        String versionText = "";
        if (m != null && m.hasPlayUrl()) {
            url = MusicMapping.asText(MusicMapping.eval(root, m.playUrl));
        }
        if (m != null && m.expiresAt != null && !m.expiresAt.trim().isEmpty()) {
            expiresValue = MusicMapping.eval(root, m.expiresAt);
            expiresUnit = m.expiresUnit == null ? "" : m.expiresUnit.trim();
        }
        if (m != null && m.playKind != null && !m.playKind.trim().isEmpty()) {
            playKind = MusicMapping.asText(MusicMapping.eval(root, m.playKind));
        }
        if (m != null && m.version != null && !m.version.trim().isEmpty()) {
            versionText = MusicMapping.asText(MusicMapping.eval(root, m.version));
        }
        if (m != null && m.lyricsUrl != null && !m.lyricsUrl.trim().isEmpty()) {
            lyrics = MusicMapping.asText(MusicMapping.eval(root, m.lyricsUrl));
        }
        if (url.isEmpty()) url = Json.getString(map, "url", "").trim();
        if (expiresValue == null) expiresValue = map.get("expiresAt");
        if (expiresUnit.isEmpty()) {
            expiresUnit = Json.getString(map, "expiresUnit", "").trim();
        }
        if (playKind.isEmpty()) {
            playKind = Json.getString(map, "playKind", "").trim();
        }
        if (versionText.isEmpty()) {
            versionText = Json.getString(map, "version", "").trim();
        }
        if (lyrics.isEmpty()) lyrics = Json.getString(map, "lyricsUrl", "").trim();
        if (MusicLogic.hostAllowed(url, source.baseUrl, source.mediaHosts)) {
            result.url = url;
        }
        result.expiresAtMs = MusicMapping.normalizeExpiresMs(expiresValue,
                expiresUnit);
        result.expiresAt = result.expiresAtMs;
        result.playKind = declaredKind(source, playKind);
        result.version = capField(versionText);
        if (MusicLogic.hostAllowed(lyrics, source.baseUrl, source.mediaHosts)) {
            result.lyricsUrl = lyrics;
        }
        return result;
    }

    public static String sampleConfig() {
        return "{\n"
                + "  \"version\": 2,\n"
                + "  \"sources\": [{\n"
                + "    \"id\": \"demo.audio\",\n"
                + "    \"name\": \"示例曲库\",\n"
                + "    \"baseUrl\": \"https://music.example.org\",\n"
                + "    \"search\": \"/tracks?q={query}&page={page}\",\n"
                + "    \"play\": \"/tracks/{id}/stream\",\n"
                + "    \"mediaHosts\": [\"cdn.example.org\"],\n"
                + "    \"mapping\": {\n"
                + "      \"itemsPath\": \"data\",\n"
                + "      \"id\": \"id\",\n"
                + "      \"title\": \"title\",\n"
                + "      \"artist\": \"user.name\",\n"
                + "      \"album\": \"album\",\n"
                + "      \"duration\": \"duration\",\n"
                + "      \"durationUnit\": \"s\",\n"
                + "      \"coverUrl\": \"artwork.150x150\",\n"
                + "      \"playUrl\": \"stream.url\",\n"
                + "      \"lyricsUrl\": \"lyrics.url\"\n"
                + "    }\n"
                + "  }]\n"
                + "}\n";
    }
}
