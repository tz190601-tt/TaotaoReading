package com.taotao.wanxiang.music;

import com.taotao.wanxiang.data.AggregateImporter;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class NightPolishV242Test {
    private static int failed;

    private NightPolishV242Test() {
    }

    private static void check(String name, boolean ok) {
        if (!ok) {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    public static void main(String[] args) {
        MusicLogic.QueueState q = new MusicLogic.QueueState();
        q.setQueue(null, Arrays.asList(10L, 11L, 12L, 13L), 0);
        q.mode = MusicLogic.MODE_SHUFFLE;
        q.shuffleOrder = Arrays.asList(2, 0, 3, 1);
        q.currentIndex = 3;
        q.shufflePos = 2;
        q.history.clear();
        check("shuffle previous predecessor", q.movePrevious()
                && q.currentIndex == 0 && q.shufflePos == 1);
        check("shuffle previous to anchor", q.movePrevious()
                && q.currentIndex == 2 && q.shufflePos == 0);
        check("shuffle anchor no fallback", !q.movePrevious()
                && q.currentIndex == 2);

        MusicLogic.QueueState stale = new MusicLogic.QueueState();
        stale.setQueue(null, Arrays.asList(20L, 21L, 22L), 2);
        stale.mode = MusicLogic.MODE_SHUFFLE;
        stale.shuffleOrder = Arrays.asList(0, 1, 2);
        stale.shufflePos = 2;
        stale.history.clear();
        stale.history.add(1);
        stale.history.add(99);
        stale.history.add(2);
        check("stale history popped", stale.movePrevious()
                && stale.currentIndex == 1);

        String[] blocked = {"accessToken", "refresh_token", "sessionId",
                "bearerToken", "privateKey", "myApiKey", "x-api-key",
                "customHeaders", "scriptUrl", "tokenValue", "authentication"};
        for (String key : blocked) {
            check("dangerous " + key, MusicV3.dangerousKey(key));
        }
        String[] allowed = {"tokenize", "tokenizer", "author", "authority",
                "sessionPage", "description", "transcript", "baseUrl",
                "mediaHosts", "operations", "mapping", "playUrl", "keyword"};
        for (String key : allowed) {
            check("allowed " + key, !MusicV3.dangerousKey(key));
        }

        byte[] manifest = "#EXTM3U\n#EXT-X-VERSION:3\n"
                .getBytes(StandardCharsets.UTF_8);
        check("hls manifest class", MusicV3.classifyMedia(200,
                "application/vnd.apple.mpegurl", manifest, "")
                == MusicV3.MEDIA_MANIFEST);
        check("rate limited class", MusicV3.classifyMedia(429, "",
                manifest, "") == MusicV3.MEDIA_RATE_LIMITED);

        String aggregate = "{\"taotaoAggregate\":1,\"name\":\"x\","
                + "\"musicSources\":["
                + "{\"id\":\"itunes\",\"name\":\"iTunes\","
                + "\"baseUrl\":\"https://itunes.apple.com\","
                + "\"search\":\"/search?term={query}\",\"enabled\":true,"
                + "\"mapping\":{\"itemsPath\":\"results\",\"id\":\"trackId\","
                + "\"title\":\"trackName\",\"artist\":\"artistName\","
                + "\"playUrl\":\"previewUrl\"}},"
                + "{\"id\":\"audius\",\"name\":\"Audius\","
                + "\"baseUrl\":\"https://api.audius.co\","
                + "\"search\":\"/v1/tracks/search?query={query}\","
                + "\"mediaHosts\":[\"*\"],\"enabled\":true,"
                + "\"mapping\":{\"itemsPath\":\"data\",\"id\":\"id\","
                + "\"title\":\"title\",\"artist\":\"user.name\","
                + "\"playUrl\":\"stream.url\"}}]}";
        AggregateImporter.Preview preview = AggregateImporter.preview(aggregate);
        check("preview filters preview source", preview.musicSources.size() == 1
                && "audius".equals(preview.musicSources.get(0).id));
        check("preview message exception",
                preview.message().contains("不删除已有源")
                        && preview.message().contains("试听源会被清理"));

        if (failed > 0) {
            System.out.println("NightPolishV242Test failed=" + failed);
            System.exit(1);
        }
        System.out.println("NightPolishV242Test OK");
    }
}
