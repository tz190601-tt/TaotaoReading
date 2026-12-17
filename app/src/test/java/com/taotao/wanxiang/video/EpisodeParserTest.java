package com.taotao.wanxiang.video;

import java.util.List;

public class EpisodeParserTest {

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

    public static void main(String[] args) {
        List<EpisodeParser.PlayLine> lines = EpisodeParser.parse(
                "m3u8线$$$解析线",
                "第01集$https://cdn.example.com/1.m3u8#第02集$https://cdn.example.com/2.m3u8"
                        + "$$$第01集$https://page.example.com/1.html");
        check("two lines", lines.size() == 2);
        check("direct line first", lines.get(0).name.equals("m3u8线"));
        check("direct episodes", lines.get(0).episodes.size() == 2
                && lines.get(0).episodes.get(0).direct
                && lines.get(0).episodes.get(0).name.equals("第01集"));
        check("page line second", lines.get(1).name.equals("解析线")
                && !lines.get(1).episodes.get(0).direct);

        List<EpisodeParser.PlayLine> comma = EpisodeParser.parse(
                "lineA,lineB",
                "第01集$https://a.example.com/1.m3u8$$$第01集$https://b.example.com/1.m3u8");
        check("comma names split", comma.size() == 2
                && comma.get(0).name.equals("lineA")
                && comma.get(1).name.equals("lineB"));

        List<EpisodeParser.PlayLine> commaInName = EpisodeParser.parse(
                "a,b线",
                "第01集$https://a.example.com/1.m3u8");
        check("comma in single name kept", commaInName.size() == 1
                && commaInName.get(0).name.equals("a,b线"));

        List<EpisodeParser.PlayLine> ads = EpisodeParser.parse(
                "线",
                "广告勿点$https://ad.example.com/x#第01集$https://a.example.com/1.m3u8"
                        + "#加群观看$https://ad.example.com/y#微信公众号$https://ad.example.com/z");
        check("ad episodes filtered", ads.size() == 1 && ads.get(0).episodes.size() == 1
                && ads.get(0).episodes.get(0).name.equals("第01集"));

        List<EpisodeParser.PlayLine> noDollar = EpisodeParser.parse(
                "", "https://a.example.com/movie.mp4");
        check("bare url episode", noDollar.size() == 1
                && noDollar.get(0).episodes.size() == 1
                && noDollar.get(0).episodes.get(0).direct
                && noDollar.get(0).name.equals("线路1"));

        List<EpisodeParser.PlayLine> multiDollar = EpisodeParser.parse(
                "线", "第01集$https://a.example.com/1.m3u8?token=a$b");
        check("first dollar splits", multiDollar.get(0).episodes.get(0).url
                .equals("https://a.example.com/1.m3u8?token=a$b"));

        check("empty url no lines", EpisodeParser.parse("x", "").isEmpty());
        check("null safe", EpisodeParser.parse(null, null).isEmpty());
        check("trailing hash ok", EpisodeParser.parse("线",
                "第01集$https://a.example.com/1.m3u8#").get(0).episodes.size() == 1);
        check("hls detect", EpisodeParser.isHlsUrl("https://a.com/x.M3U8?k=1")
                && !EpisodeParser.isHlsUrl("https://a.com/x.mp4"));
        check("direct mp4", EpisodeParser.isDirectUrl("https://a.com/x.mp4#frag"));
        check("page not direct", !EpisodeParser.isDirectUrl("https://a.com/play/1.html"));

        EpisodeParser.PlayLine line = lines.get(0);
        check("indexOfEpisode", line.indexOfEpisode("第02集") == 1
                && line.indexOfEpisode("不存在") == -1);

        System.out.println("EpisodeParserTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
