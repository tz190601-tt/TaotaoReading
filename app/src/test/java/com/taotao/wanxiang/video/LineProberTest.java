package com.taotao.wanxiang.video;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class LineProberTest {

    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    private static EpisodeParser.PlayLine line(String name, boolean direct, String... eps) {
        EpisodeParser.PlayLine line = new EpisodeParser.PlayLine();
        line.name = name;
        for (String ep : eps) {
            line.episodes.add(new EpisodeParser.Episode(ep,
                    direct ? "https://cdn.example.com/" + ep + ".m3u8"
                            : "https://parse.example.com/" + ep, direct));
            if (direct) line.directCount++;
        }
        return line;
    }

    public static void main(String[] args) {
        check("hls manifest ok", LineProber.looksPlayable(
                "https://cdn.example.com/a.m3u8",
                "#EXTM3U\n#EXT-X-VERSION:3\n".getBytes(StandardCharsets.UTF_8)));
        check("hls bom ok", LineProber.looksPlayable(
                "https://cdn.example.com/a.m3u8?token=1",
                "\uFEFF#EXTM3U\n".getBytes(StandardCharsets.UTF_8)));
        check("hls html rejected", !LineProber.looksPlayable(
                "https://cdn.example.com/a.m3u8",
                "<html>403</html>".getBytes(StandardCharsets.UTF_8)));
        check("hls empty rejected", !LineProber.looksPlayable(
                "https://cdn.example.com/a.m3u8", new byte[0]));
        check("progressive ok", LineProber.looksPlayable(
                "https://cdn.example.com/a.mp4",
                new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p'}));
        check("progressive html rejected", !LineProber.looksPlayable(
                "https://cdn.example.com/a.mp4",
                "<html>error</html>".getBytes(StandardCharsets.UTF_8)));
        check("progressive json rejected", !LineProber.looksPlayable(
                "https://cdn.example.com/a.mp4",
                "{\"code\":403}".getBytes(StandardCharsets.UTF_8)));
        check("progressive ts ok", LineProber.looksPlayable(
                "https://cdn.example.com/a.ts", new byte[]{0x47, 0x40, 0x11, 0x10}));

        List<EpisodeParser.PlayLine> lines = new ArrayList<>();
        lines.add(line("解析线", false, "第1集", "第2集"));
        lines.add(line("直链线", true, "第1集", "第2集"));
        lines.add(line("备用线", true, "第1集"));
        List<Integer> order = LineProber.orderCandidates(lines, 0, "第2集", null);
        check("direct group first", order.size() == 2 && order.get(0) == 1);
        check("parse group after direct", order.get(1) == 0);
        check("missing episode excluded", !order.contains(2));
        Set<Integer> tried = new HashSet<>();
        tried.add(0);
        List<Integer> order2 = LineProber.orderCandidates(lines, 0, "第2集", tried);
        check("tried excluded", order2.size() == 1 && order2.get(0) == 1);
        List<EpisodeParser.PlayLine> variantLines = new ArrayList<>();
        variantLines.add(line("直链线", true, "01", "02"));
        variantLines.add(line("缺集线", true, "第1集", "第3集"));
        List<Integer> order3 = LineProber.orderCandidates(variantLines, 1, "第2集", null);
        check("normalized name candidate", order3.size() == 1 && order3.get(0) == 0);

        String key = LineProber.cacheKey("site", "vod", "第1集", "直链线");
        long now = 1_000_000L;
        check("cache miss", !LineProber.cachedOk(key, now));
        LineProber.markOk(key, now);
        check("cache hit", LineProber.cachedOk(key, now + 1000));
        check("cache expiry", !LineProber.cachedOk(key, now + LineProber.CACHE_TTL_MS + 1));

        final String[] probedUrl = new String[1];
        check("probe https enforced", LineProber.probe("http://cdn.example.com/a.m3u8",
                null, (url, headers) -> {
                    if (probedUrl[0] == null) {
                        probedUrl[0] = url;
                    }
                    return url.endsWith(".ts")
                            ? new byte[]{0x47, 0x40, 0x11, 0x10}
                            : "#EXTM3U\n#EXTINF:5,\nseg.ts\n"
                                    .getBytes(StandardCharsets.UTF_8);
                }) && probedUrl[0] != null && probedUrl[0].startsWith("https://"));
        check("probe ok via fetcher", LineProber.probe("https://cdn.example.com/a.m3u8",
                null, (url, headers) -> url.endsWith(".ts")
                        ? new byte[]{0x47, 0x40, 0x11, 0x10}
                        : "#EXTM3U\n#EXTINF:5,\nseg.ts\n"
                                .getBytes(StandardCharsets.UTF_8)));
        check("probe fetch failure", !LineProber.probe("https://cdn.example.com/a.m3u8",
                null, (url, headers) -> null));

        Map<String, byte[]> media = new HashMap<>();
        media.put("https://cdn.example.com/master.m3u8",
                "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n"
                        .getBytes(StandardCharsets.UTF_8));
        media.put("https://cdn.example.com/media.m3u8",
                ("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\n"
                        + "#EXTINF:5,\nseg1.ts\n").getBytes(StandardCharsets.UTF_8));
        media.put("https://cdn.example.com/key.bin", new byte[16]);
        media.put("https://cdn.example.com/seg1.ts", new byte[]{0x47, 0x40, 0x11, 0x10});
        LineProber.Fetcher mediaFetcher = (url, headers) -> media.get(url);
        check("hls double probe ok", LineProber.probe(
                "https://cdn.example.com/master.m3u8", null, mediaFetcher));
        media.remove("https://cdn.example.com/seg1.ts");
        check("hls segment failure", !LineProber.probe(
                "https://cdn.example.com/master.m3u8", null, mediaFetcher));
        media.put("https://cdn.example.com/seg1.ts", new byte[]{0x47, 0x40, 0x11, 0x10});
        media.put("https://cdn.example.com/key.bin", new byte[8]);
        check("hls key failure", !LineProber.probe(
                "https://cdn.example.com/master.m3u8", null, mediaFetcher));
        media.put("https://cdn.example.com/media.m3u8",
                "#EXTM3U\n".getBytes(StandardCharsets.UTF_8));
        check("hls no segment failure", !LineProber.probe(
                "https://cdn.example.com/master.m3u8", null, mediaFetcher));

        String valueKey = LineProber.cacheKey("site", "vod", "第1集", "解析线");
        LineProber.markOk(valueKey, now, "https://cdn.example.com/a.m3u8", "ref", "ua");
        String[] cached = LineProber.cachedValue(valueKey, now + 1000);
        check("cache value", cached != null
                && cached[0].equals("https://cdn.example.com/a.m3u8")
                && cached[1].equals("ref") && cached[2].equals("ua"));

        System.out.println("LineProberTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
