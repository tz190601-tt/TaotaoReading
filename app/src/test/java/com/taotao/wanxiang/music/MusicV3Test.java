package com.taotao.wanxiang.music;

import com.taotao.wanxiang.data.BackupLogic;
import com.taotao.wanxiang.data.DbHelper;
import com.taotao.wanxiang.util.GuardedFetch;
import com.taotao.wanxiang.util.Json;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class MusicV3Test {
    private static int failed;

    private static void check(String name, boolean ok) {
        if (!ok) {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(Paths.get(path)),
                StandardCharsets.UTF_8);
    }

    private static MusicTrack track(String title, String artist, String version,
                                    long durationMs) {
        MusicTrack t = new MusicTrack();
        t.kind = MusicTrack.KIND_ONLINE;
        t.title = title;
        t.artist = artist;
        t.version = version;
        t.durationMs = durationMs;
        return t;
    }

    public static void main(String[] args) throws Exception {
        String config = "{\"version\":3,\"sources\":[{"
                + "\"id\":\"demo.v3\",\"name\":\"示例 V3\","
                + "\"baseUrl\":\"https://music.example.org\","
                + "\"mediaHosts\":[\"audio.example.org\"],"
                + "\"operations\":{"
                + "\"search\":{\"method\":\"POST\",\"path\":\"/api/search\","
                + "\"params\":{\"keyword\":\"{query}\",\"page\":\"{page}\","
                + "\"exact\":true,\"limit\":20}},"
                + "\"resolve\":{\"method\":\"POST\",\"path\":\"/api/resolve\","
                + "\"params\":{\"id\":\"{id}\"}}},"
                + "\"mapping\":{\"itemsPath\":\"data.songs\",\"id\":\"id\","
                + "\"title\":\"name\",\"artist\":\"artist\",\"version\":\"version\","
                + "\"playUrl\":\"data.song.url\","
                + "\"expiresAt\":\"data.song.expiresAt\",\"expiresUnit\":\"s\","
                + "\"playKind\":\"data.song.playKind\","
                + "\"lyricsUrl\":\"data.song.lyricsUrl\"}}]}";
        MusicSourceParser.Result parsed = MusicSourceParser.parseConfig(config);
        check("v3 parses", parsed.ok() && parsed.sources.size() == 1
                && parsed.errors.isEmpty());
        MusicSource source = parsed.sources.get(0);
        check("v3 protocol", source.protocolVersion == 3
                && source.operationsJson.contains("\"search\""));
        check("v3 describe", MusicV3.describeOperations(source)
                .contains("search POST /api/search"));

        MusicV3.Operation searchOp = MusicV3.operation(source, "search");
        Map<String, Object> bound = MusicV3.bindParams(searchOp,
                "晴天 \"原唱\" & +", 1, "");
        String body = Json.stringify(bound);
        Map<String, Object> roundTrip = Json.asObject(Json.parse(body));
        check("fixture body roundtrip",
                "晴天 \"原唱\" & +".equals(roundTrip.get("keyword")));
        check("fixture page int", roundTrip.get("page") instanceof Number
                && ((Number) roundTrip.get("page")).longValue() == 1
                && body.contains("\"page\":1"));
        check("fixture bool number", Boolean.TRUE.equals(roundTrip.get("exact"))
                && ((Number) roundTrip.get("limit")).longValue() == 20);

        MusicSourceParser.SearchResult search = MusicSourceParser.parseSearch(
                "{\"data\":{\"songs\":[{\"id\":\"t1\",\"name\":\"晴天\","
                        + "\"artist\":\"周杰伦\",\"version\":\"Live\"}]}}", source);
        check("fixture search nested", search.tracks.size() == 1
                && "Live".equals(search.tracks.get(0).version));
        MusicTrack original = track("晴天", "周杰伦", "", 269000);
        check("live not auto replace",
                !MusicV3.mayAutoReplace(original, search.tracks.get(0))
                        && MusicV3.classifyMatch(original, search.tracks.get(0))
                        == MusicV3.MATCH_MANUAL);

        long clockMs = 1800000000L * 1000L;
        MusicSourceParser.PlayResult expired = MusicSourceParser.parsePlay(
                "{\"data\":{\"song\":{\"url\":\"https://audio.example.org/old\","
                        + "\"expiresAt\":1799999999}}}", source);
        check("fixture expired nested", expired.url.endsWith("/old")
                && expired.expiresAtMs == 1799999999000L
                && MusicV3.expiredOrNear(expired.expiresAtMs, clockMs));
        MusicV3.RefreshGate gate = new MusicV3.RefreshGate();
        check("refresh once", gate.tryRefresh() && !gate.tryRefresh());
        check("expired decide refresh", MusicV3.decideResolve(true, true,
                true, false) == MusicV3.DECIDE_REFRESH);
        check("expired no fallback", !MusicV3.mayFallbackToDirect(true, false)
                && !MusicV3.mayFallbackToDirect(false, true)
                && MusicV3.mayFallbackToDirect(false, false));
        check("expired no endpoint fails", MusicV3.decideResolve(false, true,
                true, false) == MusicV3.DECIDE_FAIL_EXPIRED);

        MusicSourceParser.PlayResult preview = MusicSourceParser.parsePlay(
                "{\"data\":{\"song\":{\"url\":\"https://audio.example.org/sample\","
                        + "\"playKind\":\"preview\"}}}", source);
        check("fixture preview", preview.isPreview()
                && "preview".equals(preview.playKind));
        byte[] mp3 = new byte[]{'I', 'D', '3', 3, 0, 0, 0, 0};
        check("preview media not full", MusicV3.classifyMedia(200, "audio/mpeg",
                mp3, preview.playKind) == MusicV3.MEDIA_PREVIEW);
        check("audio media ok", MusicV3.classifyMedia(200, "audio/mpeg", mp3, "")
                == MusicV3.MEDIA_AUDIO);
        check("health label not full claim",
                "音频可读".equals(MusicProvider.healthLabel(3)));

        check("fixture html invalid", MusicV3.classifyMedia(200, "text/html",
                "<html>login</html>".getBytes(StandardCharsets.UTF_8), "")
                == MusicV3.MEDIA_INVALID);
        check("error json invalid", MusicV3.classifyMedia(200,
                "application/json",
                "{\"error\":\"login\"}".getBytes(StandardCharsets.UTF_8), "")
                == MusicV3.MEDIA_INVALID);
        check("fixture 429", MusicV3.classifyMedia(429, "", mp3, "")
                == MusicV3.MEDIA_RATE_LIMITED
                && GuardedFetch.parseRetryAfter("60") == 60);
        check("manifest separate", MusicV3.classifyMedia(200,
                "application/vnd.apple.mpegurl",
                "#EXTM3U\n#EXTINF:10,\nseg.ts".getBytes(StandardCharsets.UTF_8),
                "") == MusicV3.MEDIA_MANIFEST);

        MusicV3.SearchSession session = new MusicV3.SearchSession(7, 1000);
        check("late result ignored", session.accept(7, 11000)
                && !session.accept(7, 16000)
                && !session.accept(8, 2000)
                && session.expired(16000));

        check("exact match auto", MusicV3.mayAutoReplace(original,
                track("晴天", "周杰伦", "", 270000)));
        check("traditional recall manual or exact", MusicV3.classifyMatch(
                track("晴天", "周杰伦", "", 269000),
                track("晴天", "周傑倫", "", 269000)) == MusicV3.MATCH_EXACT);
        check("fullwidth recall", MusicV3.normalizeForMatch("Ｌｉｖｅ 晴天")
                .equals(MusicV3.normalizeForMatch("live晴天")));
        check("cover not auto", !MusicV3.mayAutoReplace(original,
                track("晴天", "周杰伦", "翻唱", 269000)));
        check("duration far manual", MusicV3.classifyMatch(original,
                track("晴天", "周杰伦", "", 120000)) == MusicV3.MATCH_MANUAL);
        check("different song none", MusicV3.classifyMatch(original,
                track("稻香", "周杰伦", "", 269000)) == MusicV3.MATCH_NONE);

        String[] dangerous = {
                "{\"version\":3,\"sources\":[{\"id\":\"a\","
                        + "\"baseUrl\":\"https://x.example.org\","
                        + "\"headers\":{\"Authorization\":\"x\"},"
                        + "\"operations\":{\"search\":{\"method\":\"GET\","
                        + "\"path\":\"/s\"}}}]}",
                "{\"version\":3,\"sources\":[{\"id\":\"a\","
                        + "\"baseUrl\":\"https://x.example.org\","
                        + "\"operations\":{\"search\":{\"method\":\"POST\","
                        + "\"path\":\"/s\",\"params\":{\"cookie\":\"x\"}}}}]}",
                "{\"version\":3,\"sources\":[{\"id\":\"a\","
                        + "\"baseUrl\":\"https://x.example.org\","
                        + "\"script\":\"evil()\","
                        + "\"operations\":{\"search\":{\"method\":\"GET\","
                        + "\"path\":\"/s\"}}}]}",
                "{\"version\":4,\"sources\":[{\"id\":\"a\","
                        + "\"baseUrl\":\"https://x.example.org\","
                        + "\"search\":\"/s?q={query}\",\"play\":\"/p/{id}\"}]}",
                "{\"version\":3,\"sources\":[{\"id\":\"a\","
                        + "\"baseUrl\":\"https://x.example.org\","
                        + "\"operations\":{\"playlist\":{\"method\":\"GET\","
                        + "\"path\":\"/s\"}}}]}",
                "{\"version\":3,\"sources\":[{\"id\":\"a\","
                        + "\"baseUrl\":\"https://x.example.org\","
                        + "\"operations\":{\"search\":{\"method\":\"DELETE\","
                        + "\"path\":\"/s\"}}}]}",
                "{\"version\":3,\"sources\":[{\"id\":\"a\","
                        + "\"baseUrl\":\"https://x.example.org\","
                        + "\"operations\":{\"search\":{\"method\":\"POST\","
                        + "\"path\":\"https://evil.example.net/s\"}}}]}",
                "{\"version\":3,\"sources\":[{\"id\":\"a\","
                        + "\"baseUrl\":\"https://x.example.org\","
                        + "\"operations\":{\"search\":{\"method\":\"POST\","
                        + "\"path\":\"/s\",\"params\":{\"q\":{\"nested\":1}}}}}]}",
                "{\"version\":3,\"sources\":[{\"id\":\"a\","
                        + "\"baseUrl\":\"https://x.example.org\","
                        + "\"mediaHosts\":[\"*\"],"
                        + "\"operations\":{\"search\":{\"method\":\"GET\","
                        + "\"path\":\"/s\"}}}]}",
                "{\"version\":2,\"sources\":[{\"id\":\"a\","
                        + "\"baseUrl\":\"https://x.example.org\","
                        + "\"search\":\"/s?q={query}\",\"play\":\"/p/{id}\","
                        + "\"operations\":{\"search\":{\"method\":\"GET\","
                        + "\"path\":\"/s\"}}}]}",
        };
        for (int i = 0; i < dangerous.length; i++) {
            MusicSourceParser.Result rejected =
                    MusicSourceParser.parseConfig(dangerous[i]);
            check("dangerous rejected " + i, !rejected.ok()
                    && !rejected.errors.isEmpty());
        }

        MusicSourceParser.Result v1 = MusicSourceParser.parseConfig(
                "{\"version\":1,\"sources\":[{\"id\":\"a\","
                        + "\"baseUrl\":\"https://x.example.org\","
                        + "\"search\":\"/s?q={query}&page={page}\","
                        + "\"play\":\"/p/{id}\"}]}");
        check("v1 regression", v1.ok()
                && v1.sources.get(0).protocolVersion == 1);
        MusicSourceParser.Result v2 = MusicSourceParser.parseConfig(
                MusicSourceParser.sampleConfig());
        check("v2 regression", v2.ok()
                && v2.sources.get(0).protocolVersion == 2);
        MusicSourceParser.PlayResult legacyPlay = MusicSourceParser.parsePlay(
                "{\"url\":\"https://cdn.example.org/a.mp3\","
                        + "\"expiresAt\":1800003600}", v2.sources.get(0));
        check("legacy expires seconds normalized",
                legacyPlay.expiresAtMs == 1800003600000L);

        check("post https same host only", GuardedFetch.postAllowed(
                "https://music.example.org/api/search",
                u -> MusicLogic.hostAllowed(u, "https://music.example.org", null))
                && !GuardedFetch.postAllowed("http://music.example.org/api",
                        u -> true)
                && !GuardedFetch.postAllowed("https://evil.example.net/api",
                        u -> MusicLogic.hostAllowed(u,
                                "https://music.example.org", null)));

        check("db v15", DbHelper.DB_VERSION == 15);
        check("migration 14 to 15", DbHelper.migrationSteps(14).equals(
                Arrays.asList("music_tables",
                        "column:music_sources.operations_json")));
        check("migration 15 no steps", DbHelper.migrationSteps(15).isEmpty());
        BackupLogic.Table table = BackupLogic.table("music_sources");
        check("backup operations column", table != null
                && Arrays.asList(table.columns).contains("operations_json"));
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", "demo.v3");
        row.put("operations_json", source.operationsJson);
        row.put("mapping_json", source.mapping.toJson());
        Map<String, Object> clean = BackupLogic.sanitizeRow("music_sources", row);
        check("backup roundtrip operations",
                source.operationsJson.equals(clean.get("operations_json")));
        Map<String, MusicV3.Operation> restored =
                MusicV3.operationsFromJson(String.valueOf(
                        clean.get("operations_json")));
        check("backup operations parse", restored != null
                && restored.containsKey("resolve"));

        String provider = read("app/src/main/java/com/taotao/wanxiang/music/"
                + "MusicProvider.java");
        check("provider post and probe wiring", provider.contains("postJson")
                && provider.contains("fetchRange")
                && provider.contains("Math.min(3")
                && provider.contains("countsAsHealth = false"));
        String page = read("app/src/main/java/com/taotao/wanxiang/music/"
                + "MusicPage.java");
        check("page alternate and deadline wiring",
                page.contains("换个来源")
                        && page.contains("SEARCH_DEADLINE_MS")
                        && page.contains("showAlternateSources"));
        String service = read("app/src/main/java/com/taotao/wanxiang/music/"
                + "MusicPlaybackService.java");
        check("service expiry wiring", service.contains("preloadExpiresAtMs")
                && service.contains("lastResolvedUrl")
                && service.contains("prepGen != prepareGeneration"));
        String gradle = read("app/build.gradle");
        String manifest = read("app/src/main/AndroidManifest.xml");
        check("version 122", gradle.contains("versionCode = 122")
                && gradle.contains("versionName = \"2.3.66\"")
                && manifest.contains("android:versionCode=\"122\"")
                && manifest.contains("android:versionName=\"2.3.66\""));

        System.out.println("MusicV3Test failed=" + failed);
        if (failed > 0) System.exit(1);
    }
}
