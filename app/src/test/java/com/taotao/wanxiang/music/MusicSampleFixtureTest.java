package com.taotao.wanxiang.music;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class MusicSampleFixtureTest {
    private static int failed;
    private static void check(String name, boolean ok) {
        if (!ok) { failed++; System.out.println("FAIL " + name); }
    }

    private static String read(String name) throws Exception {
        Path dir = Paths.get(System.getProperty("testdata.dir", "testdata"));
        return new String(Files.readAllBytes(
                dir.resolve("music").resolve(name)), StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        MusicSourceParser.Result audius =
                MusicSourceParser.parseConfig(read("audius.json"));
        check("audius sample imports", audius.ok() && audius.errors.isEmpty());
        MusicSource audiusSource = audius.sources.get(0);
        check("audius no play endpoint", audiusSource.play.isEmpty()
                && audiusSource.mapping.hasPlayUrl());
        MusicSourceParser.SearchResult audiusSearch = MusicSourceParser.parseSearch(
                read("audius-search.json"), audiusSource);
        check("audius search fixture", audiusSearch.tracks.size() == 2);
        MusicTrack a = audiusSearch.tracks.get(0);
        check("audius fields", "示例曲目".equals(a.title)
                && "示例歌手".equals(a.artist) && a.durationMs == 187000L
                && a.coverUrl.contains("480x480")
                && a.playUrl.endsWith("/stream"));
        check("audius http play url dropped",
                audiusSearch.tracks.get(1).playUrl.isEmpty()
                && audiusSearch.tracks.get(1).durationMs == 95500L);
        MusicSourceParser.PlayResult audiusPlay =
                MusicProvider.resolve(audiusSource, a, false);
        check("audius direct resolve", audiusPlay.url.equals(a.playUrl));

        MusicSourceParser.Result openverse =
                MusicSourceParser.parseConfig(read("openverse.json"));
        check("openverse sample imports", openverse.ok()
                && openverse.errors.isEmpty());
        MusicSource openverseSource = openverse.sources.get(0);
        MusicSourceParser.SearchResult openverseSearch =
                MusicSourceParser.parseSearch(
                        read("openverse-search.json"), openverseSource);
        check("openverse search fixture", openverseSearch.tracks.size() == 2);
        MusicTrack o = openverseSearch.tracks.get(0);
        check("openverse fields", "Wish You Were Here".equals(o.title)
                && "The.madpix.project".equals(o.artist)
                && "Wish You Were Here".equals(o.album)
                && o.durationMs == 214000L && o.playUrl.endsWith(".mp3"));
        check("openverse null fields degrade",
                openverseSearch.tracks.get(1).durationMs == 0
                && openverseSearch.tracks.get(1).album.isEmpty()
                && openverseSearch.tracks.get(1).coverUrl.isEmpty());
        MusicSourceParser.PlayResult openversePlay =
                MusicProvider.resolve(openverseSource, o, false);
        check("openverse direct resolve", openversePlay.url.equals(o.playUrl));

        MusicSourceParser.Result subsonic = MusicSourceParser.parseConfig(
                "{\"version\":2,\"sources\":[{\"id\":\"subsonic\","
                + "\"name\":\"Subsonic\",\"baseUrl\":\"https://music.example.org\","
                + "\"search\":\"/rest/search3.view?query={query}&f=json\","
                + "\"play\":\"/rest/stream.view?id={id}\","
                + "\"mapping\":{\"itemsPath\":"
                + "\"subsonic-response.searchResult3.song\","
                + "\"id\":\"id\",\"title\":\"title\",\"artist\":\"artist\","
                + "\"album\":\"album\",\"duration\":\"duration\","
                + "\"durationUnit\":\"s\"}}]}");
        check("subsonic shape imports", subsonic.ok()
                && subsonic.errors.isEmpty());
        MusicSourceParser.SearchResult subsonicSearch =
                MusicSourceParser.parseSearch(read("subsonic-search.json"),
                        subsonic.sources.get(0));
        check("subsonic shape search", subsonicSearch.tracks.size() == 1
                && subsonicSearch.tracks.get(0).durationMs == 203000L
                && subsonicSearch.tracks.get(0).playUrl.isEmpty());

        System.out.println("MusicSampleFixtureTest failed=" + failed);
        if (failed > 0) System.exit(1);
    }
}
