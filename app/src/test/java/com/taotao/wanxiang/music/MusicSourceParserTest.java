package com.taotao.wanxiang.music;

public class MusicSourceParserTest {
    private static int failed;
    private static void check(String name, boolean ok) {
        if (!ok) { failed++; System.out.println("FAIL " + name); }
    }
    public static void main(String[] args) {
        MusicSourceParser.Result ok =
                MusicSourceParser.parseConfig(MusicSourceParser.sampleConfig());
        check("sample parses", ok.ok() && ok.sources.size() == 1
                && ok.errors.isEmpty());
        MusicSource source = ok.sources.get(0);
        check("http base rejected", !MusicSourceParser.parseConfig(
                "{\"version\":1,\"sources\":[{\"id\":\"a\",\"baseUrl\":"
                + "\"http://x.example.org\",\"search\":\"/s?q={query}\","
                + "\"play\":\"/p/{id}\"}]}").ok());
        check("missing query rejected", !MusicSourceParser.parseConfig(
                "{\"version\":1,\"sources\":[{\"id\":\"a\",\"baseUrl\":"
                + "\"https://x.example.org\",\"search\":\"/s\","
                + "\"play\":\"/p/{id}\"}]}").ok());
        check("cross origin path rejected", !MusicSourceParser.parseConfig(
                "{\"version\":1,\"sources\":[{\"id\":\"a\",\"baseUrl\":"
                + "\"https://x.example.org\",\"search\":"
                + "\"https://evil.example.net/s?q={query}\","
                + "\"play\":\"/p/{id}\"}]}").ok());
        MusicSourceParser.Result dup = MusicSourceParser.parseConfig(
                "{\"version\":1,\"sources\":["
                + "{\"id\":\"a\",\"baseUrl\":\"https://x.example.org\","
                + "\"search\":\"/s?q={query}\",\"play\":\"/p/{id}\"},"
                + "{\"id\":\"a\",\"baseUrl\":\"https://y.example.org\","
                + "\"search\":\"/s?q={query}\",\"play\":\"/p/{id}\"}]}");
        check("duplicate id", dup.sources.size() == 1 && dup.errors.size() == 1);
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < MusicSourceParser.MAX_CONFIG_BYTES + 1; i++) big.append('x');
        check("oversize rejected",
                !MusicSourceParser.parseConfig(big.toString()).ok());
        MusicSourceParser.SearchResult search = MusicSourceParser.parseSearch(
                "{\"data\":[{\"id\":\"1\",\"title\":\"歌\","
                + "\"user\":{\"name\":\"人\"},"
                + "\"artwork\":{\"150x150\":\"https://evil.example.net/c.jpg\"}},"
                + "{\"id\":\"2\",\"title\":\"歌二\","
                + "\"user\":{\"name\":\"人\"},"
                + "\"artwork\":{\"150x150\":\"https://cdn.example.org/c.jpg\"}}]}",
                source);
        check("search parse", search.tracks.size() == 2
                && search.tracks.get(0).coverUrl.isEmpty()
                && !search.tracks.get(1).coverUrl.isEmpty());
        MusicSourceParser.PlayResult play = MusicSourceParser.parsePlay(
                "{\"url\":\"https://cdn.example.org/a.mp3\","
                + "\"lyricsUrl\":\"https://evil.example.net/a.lrc\"}", source);
        check("play parse host guard", !play.url.isEmpty()
                && play.lyricsUrl.isEmpty());
        check("play plain url denied", MusicSourceParser.parsePlay(
                "https://evil.example.net/a.mp3", source).url.isEmpty());
        MusicSourceParser.Result tpl = MusicSourceParser.parseConfig(
                "{\"version\":2,\"sources\":[{\"id\":\"audius\","
                + "\"baseUrl\":\"https://api.audius.co\","
                + "\"search\":\"/v1/tracks/search?query={query}\","
                + "\"mediaHosts\":[\"*\"],\"mapping\":{\"itemsPath\":\"data\","
                + "\"id\":\"id\",\"title\":\"title\",\"artist\":\"user.name\","
                + "\"playUrl\":\"/v1/tracks/{id}/stream\"}}]}");
        MusicSourceParser.SearchResult tplSearch = MusicSourceParser.parseSearch(
                "{\"data\":[{\"id\":\"yd39P\",\"title\":\"断了的弦\","
                + "\"user\":{\"name\":\"周杰伦\"}}]}",
                tpl.sources.get(0));
        check("playUrl id template", tplSearch.tracks.size() == 1
                && "https://api.audius.co/v1/tracks/yd39P/stream"
                .equals(tplSearch.tracks.get(0).playUrl));
        System.out.println("MusicSourceParserTest failed=" + failed);
        if (failed > 0) System.exit(1);
    }
}
