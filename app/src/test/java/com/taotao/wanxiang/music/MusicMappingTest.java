package com.taotao.wanxiang.music;

import com.taotao.wanxiang.util.Json;

public class MusicMappingTest {
    private static int failed;
    private static void check(String name, boolean ok) {
        if (!ok) { failed++; System.out.println("FAIL " + name); }
    }

    private static MusicSource mappedSource() {
        MusicSourceParser.Result r = MusicSourceParser.parseConfig(
                "{\"version\":2,\"sources\":[{\"id\":\"m\",\"name\":\"映射源\","
                + "\"baseUrl\":\"https://api.example.org\","
                + "\"search\":\"/s?q={query}&page={page}\","
                + "\"mediaHosts\":[\"cdn.example.org\",\"*.nodes.example.net\"],"
                + "\"mapping\":{\"itemsPath\":\"data.list\",\"id\":\"track.id\","
                + "\"title\":\"track.title\",\"artist\":\"artists[0].name\","
                + "\"album\":\"album.name\",\"duration\":\"len\","
                + "\"durationUnit\":\"s\",\"coverUrl\":\"img.150x150\","
                + "\"playUrl\":\"stream.url\",\"lyricsUrl\":\"lyrics\","
                + "\"hasMore\":\"meta.more\"}}]}");
        check("v2 config parses", r.ok() && r.errors.isEmpty());
        return r.sources.get(0);
    }

    public static void main(String[] args) {
        MusicSource source = mappedSource();
        check("protocol v2", source.protocolVersion == 2 && source.mapping != null);
        check("play optional with direct url", source.play.isEmpty());

        MusicSourceParser.SearchResult search = MusicSourceParser.parseSearch(
                "{\"meta\":{\"more\":true},\"data\":{\"list\":["
                + "{\"track\":{\"id\":123,\"title\":\"歌\"},"
                + "\"artists\":[{\"name\":\"人\"}],\"album\":{\"name\":\"碟\"},"
                + "\"len\":61.5,\"img\":{\"150x150\":\"https://cdn.example.org/c.jpg\"},"
                + "\"stream\":{\"url\":\"https://a.nodes.example.net/x.mp3\"},"
                + "\"lyrics\":\"https://evil.example.net/x.lrc\"},"
                + "{\"track\":{\"id\":\"2\",\"title\":\"歌二\"},\"artists\":[],"
                + "\"len\":\"bad\",\"stream\":{\"url\":\"http://cdn.example.org/y.mp3\"}},"
                + "{\"track\":{\"title\":\"缺 id\"}},"
                + "{\"track\":{\"id\":\"4\"}},"
                + "\"not-an-object\","
                + "{\"track\":{\"id\":\"2\",\"title\":\"重复\"}}"
                + "]}}", source);
        check("mapped tracks", search.tracks.size() == 2 && search.hasMore);
        MusicTrack first = search.tracks.get(0);
        check("nested fields", "123".equals(first.trackId)
                && "歌".equals(first.title) && "人".equals(first.artist)
                && "碟".equals(first.album));
        check("duration seconds", first.durationMs == 61500L);
        check("mapped urls guarded", first.coverUrl.endsWith("c.jpg")
                && first.playUrl.endsWith("x.mp3") && first.lyricsUrl.isEmpty());
        MusicTrack second = search.tracks.get(1);
        check("missing and type errors degrade", second.artist.isEmpty()
                && second.album.isEmpty() && second.durationMs == 0
                && second.playUrl.isEmpty());

        Object root = Json.parse("{\"a\":{\"b\":[{\"c\":\"v\"}]}}");
        check("eval index", "v".equals(MusicMapping.eval(root, "a.b[0].c")));
        check("eval missing", MusicMapping.eval(root, "a.x.c") == null
                && MusicMapping.eval(root, "a.b[9].c") == null
                && MusicMapping.eval(root, "a.b.c") == null);
        check("path limits", MusicMapping.compile("a.b.c.d.e.f.g.h.i") == null
                && MusicMapping.compile("a..b") == null
                && MusicMapping.compile("a[1000]") == null
                && MusicMapping.compile("a.*") == null
                && MusicMapping.compile("a['b']") == null
                && MusicMapping.compile("$.a") == null
                && MusicMapping.compile("a b") == null
                && MusicMapping.compile("") == null);
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 40; i++) deep.append("aaaa.");
        check("path too long", MusicMapping.compile(deep.toString()) == null);

        check("bad mapping rejected", !MusicSourceParser.parseConfig(
                "{\"version\":2,\"sources\":[{\"id\":\"m\","
                + "\"baseUrl\":\"https://api.example.org\","
                + "\"search\":\"/s?q={query}\",\"play\":\"/p/{id}\","
                + "\"mapping\":{\"id\":\"a..b\",\"title\":\"t\"}}]}").ok());
        check("mapping needs title", !MusicSourceParser.parseConfig(
                "{\"version\":2,\"sources\":[{\"id\":\"m\","
                + "\"baseUrl\":\"https://api.example.org\","
                + "\"search\":\"/s?q={query}\",\"play\":\"/p/{id}\","
                + "\"mapping\":{\"id\":\"id\"}}]}").ok());
        check("bad duration unit rejected", !MusicSourceParser.parseConfig(
                "{\"version\":2,\"sources\":[{\"id\":\"m\","
                + "\"baseUrl\":\"https://api.example.org\","
                + "\"search\":\"/s?q={query}\",\"play\":\"/p/{id}\","
                + "\"mapping\":{\"id\":\"id\",\"title\":\"t\","
                + "\"durationUnit\":\"min\"}}]}").ok());
        check("no play and no direct rejected", !MusicSourceParser.parseConfig(
                "{\"version\":2,\"sources\":[{\"id\":\"m\","
                + "\"baseUrl\":\"https://api.example.org\","
                + "\"search\":\"/s?q={query}\"}]}").ok());
        check("version 3 rejected", !MusicSourceParser.parseConfig(
                "{\"version\":3,\"sources\":[{\"id\":\"m\","
                + "\"baseUrl\":\"https://api.example.org\","
                + "\"search\":\"/s?q={query}\",\"play\":\"/p/{id}\"}]}").ok());

        MusicSourceParser.Result v1 = MusicSourceParser.parseConfig(
                "{\"version\":1,\"sources\":[{\"id\":\"old\","
                + "\"baseUrl\":\"https://music.example.org\","
                + "\"search\":\"/s?q={query}\",\"play\":\"/p/{id}\","
                + "\"mediaHosts\":[\"cdn.example.org\"]}]}");
        check("v1 config still parses", v1.ok()
                && v1.sources.get(0).protocolVersion == 1
                && v1.sources.get(0).mapping == null);
        MusicSourceParser.SearchResult v1Search = MusicSourceParser.parseSearch(
                "{\"items\":[{\"id\":\"1\",\"title\":\"旧歌\",\"artist\":\"人\","
                + "\"durationMs\":90000}],\"hasMore\":false}",
                v1.sources.get(0));
        check("v1 search regression", v1Search.tracks.size() == 1
                && v1Search.tracks.get(0).durationMs == 90000L
                && v1Search.tracks.get(0).playUrl.isEmpty());

        MusicMapping roundTrip = MusicMapping.fromJson(source.mapping.toJson());
        check("mapping json round trip", roundTrip != null
                && "data.list".equals(roundTrip.itemsPath)
                && "s".equals(roundTrip.durationUnit)
                && "stream.url".equals(roundTrip.playUrl));

        check("media host entries", MusicLogic.validMediaHost("cdn.example.org")
                && MusicLogic.validMediaHost("*.example.org")
                && MusicLogic.validMediaHost("*")
                && !MusicLogic.validMediaHost("*.org")
                && !MusicLogic.validMediaHost("exa mple.org")
                && !MusicLogic.validMediaHost("-bad.example.org")
                && !MusicLogic.validMediaHost("example..org"));
        check("wildcard host match",
                MusicLogic.hostAllowed("https://a.nodes.example.net/x",
                        "https://api.example.org",
                        java.util.Collections.singletonList("*.nodes.example.net"))
                && !MusicLogic.hostAllowed("https://nodes.example.net/x",
                        "https://api.example.org",
                        java.util.Collections.singletonList("*.nodes.example.net"))
                && !MusicLogic.hostAllowed("https://evilnodes.example.net/x",
                        "https://api.example.org",
                        java.util.Collections.singletonList("*.nodes.example.net"))
                && MusicLogic.hostAllowed("https://anything.example.com/x",
                        "https://api.example.org",
                        java.util.Collections.singletonList("*"))
                && !MusicLogic.hostAllowed("http://anything.example.com/x",
                        "https://api.example.org",
                        java.util.Collections.singletonList("*")));

        MusicMapping ms = new MusicMapping();
        ms.durationUnit = "ms";
        check("duration clamp", ms.durationMs(999999999999L)
                == MusicMapping.MAX_DURATION_MS
                && ms.durationMs(-5) == 0 && ms.durationMs("12x") == 0
                && ms.durationMs(null) == 0);

        System.out.println("MusicMappingTest failed=" + failed);
        if (failed > 0) System.exit(1);
    }
}
