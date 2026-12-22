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
        public String lyricsUrl = "";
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
                || ((Number) version).doubleValue() != 1.0) {
            result.errors.add("不支持的配置版本");
            return result;
        }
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
        if (!MusicLogic.isHttps(s.baseUrl) || MusicLogic.hostOf(s.baseUrl).isEmpty()) {
            return "baseUrl 必须是 HTTPS 地址";
        }
        if (s.search.isEmpty() || !s.search.contains("{query}")) {
            return "search 必须包含 {query}";
        }
        if (s.play.isEmpty() || !s.play.contains("{id}")) {
            return "play 必须包含 {id}";
        }
        if (!sameOriginPath(s.baseUrl, s.search) || !sameOriginPath(s.baseUrl, s.play)) {
            return "search/play 只能是同源相对路径";
        }
        for (String host : s.mediaHosts) {
            if (!host.matches("[a-z0-9.-]+") || host.contains("..")) {
                return "mediaHosts 含无效域名";
            }
        }
        return null;
    }

    private static boolean sameOriginPath(String baseUrl, String path) {
        if (path.startsWith("http://") || path.startsWith("https://") || path.startsWith("//")) {
            return false;
        }
        return true;
    }

    public static SearchResult parseSearch(String text, MusicSource source) {
        SearchResult result = new SearchResult();
        if (text == null || text.trim().isEmpty()) return result;
        Object root = Json.parse(text);
        Map<String, Object> map = Json.asObject(root);
        List<Object> items = Json.asArray(map.get("items"));
        result.hasMore = Json.getBool(map, "hasMore", false);
        if (items.isEmpty()) items = Json.asArray(root);
        java.util.Set<String> seenKeys = new java.util.HashSet<>();
        for (Object o : items) {
            if (result.tracks.size() >= 200) break;
            Map<String, Object> item = Json.asObject(o);
            if (item.isEmpty()) continue;
            String id = Json.getString(item, "id", "").trim();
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
            t.title = title;
            t.artist = artist;
            t.album = Json.getString(item, "album", "").trim();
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
        Map<String, Object> map = Json.asObject(Json.parse(trimmed));
        if (map.isEmpty()) return result;
        String url = Json.getString(map, "url", "").trim();
        if (MusicLogic.hostAllowed(url, source.baseUrl, source.mediaHosts)) {
            result.url = url;
        }
        Object exp = map.get("expiresAt");
        if (exp instanceof Number) result.expiresAt = ((Number) exp).longValue();
        String lyrics = Json.getString(map, "lyricsUrl", "").trim();
        if (MusicLogic.hostAllowed(lyrics, source.baseUrl, source.mediaHosts)) {
            result.lyricsUrl = lyrics;
        }
        return result;
    }

    public static String sampleConfig() {
        return "{\n"
                + "  \"version\": 1,\n"
                + "  \"sources\": [{\n"
                + "    \"id\": \"demo.audio\",\n"
                + "    \"name\": \"示例曲库\",\n"
                + "    \"baseUrl\": \"https://music.example.org\",\n"
                + "    \"search\": \"/tracks?q={query}&page={page}\",\n"
                + "    \"play\": \"/tracks/{id}/stream\",\n"
                + "    \"mediaHosts\": [\"cdn.example.org\"]\n"
                + "  }]\n"
                + "}\n";
    }
}
