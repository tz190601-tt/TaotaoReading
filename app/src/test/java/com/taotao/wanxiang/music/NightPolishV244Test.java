package com.taotao.wanxiang.music;

import com.taotao.wanxiang.data.AggregateImporter;
import com.taotao.wanxiang.source.BookSource;
import com.taotao.wanxiang.source.ExploreAggregate;
import com.taotao.wanxiang.source.SearchBook;
import com.taotao.wanxiang.video.BuiltinRemovalLogic;
import com.taotao.wanxiang.video.FavoriteGroups;
import com.taotao.wanxiang.video.ParseService;
import com.taotao.wanxiang.video.VideoRepository;
import com.taotao.wanxiang.video.VideoSite;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

public final class NightPolishV244Test {
    private static int failed;

    private NightPolishV244Test() {
    }

    private static void check(String name, boolean ok) {
        if (!ok) {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    public static void main(String[] args) {
        List<String> star = Collections.singletonList("*");
        check("star 443", MusicLogic.hostAllowed(
                "https://cdn.example.org/a.mp3", "https://api.example.org", star));
        check("star explicit 443", MusicLogic.hostAllowed(
                "https://cdn.example.org:443/a.mp3", "https://api.example.org", star));
        check("star 8443 rejected", !MusicLogic.hostAllowed(
                "https://cdn.example.org:8443/a.mp3", "https://api.example.org", star));
        check("base declared port", MusicLogic.hostAllowed(
                "https://example.org:8443/a.mp3", "https://example.org:8443", null));
        check("base other port rejected", !MusicLogic.hostAllowed(
                "https://example.org:9443/a.mp3", "https://example.org:8443", null));
        check("media host port declared", MusicLogic.hostAllowed(
                "https://cdn.example.org:8443/a.mp3", "https://api.example.org",
                Collections.singletonList("cdn.example.org:8443")));
        check("media wildcard port declared", MusicLogic.hostAllowed(
                "https://cdn.example.org:8443/a.mp3", "https://api.example.org",
                Collections.singletonList("*.example.org:8443")));
        check("media wildcard no port rejects 8443", !MusicLogic.hostAllowed(
                "https://cdn.example.org:8443/a.mp3", "https://api.example.org",
                Collections.singletonList("*.example.org")));
        check("valid media host port", MusicLogic.validMediaHost("cdn.example.org:8443"));
        check("valid media host bad port", !MusicLogic.validMediaHost("cdn.example.org:99999"));
        check("valid media host zero port", !MusicLogic.validMediaHost("cdn.example.org:0"));

        check("lyric half speed", MusicLogic.lyricExtrapolate(10000, 1000, 0.5f) == 10500);
        check("lyric double speed", MusicLogic.lyricExtrapolate(10000, 1000, 2f) == 12000);
        check("lyric bad speed", MusicLogic.lyricExtrapolate(10000, 1000, 0f) == 11000);

        VideoSite site = new VideoSite();
        site.key = "k";
        site.api = "https://api.example.org";
        site.name = "站";
        String sig1 = BuiltinRemovalLogic.siteSignature(
                Collections.singletonList(site));
        site.searchable = false;
        String sig2 = BuiltinRemovalLogic.siteSignature(
                Collections.singletonList(site));
        check("signature searchable", !sig1.equals(sig2));
        site.header.put("User-Agent", "x");
        String sig3 = BuiltinRemovalLogic.siteSignature(
                Collections.singletonList(site));
        check("signature header", !sig2.equals(sig3));
        site.categories = Arrays.asList("电影");
        String sig4 = BuiltinRemovalLogic.siteSignature(
                Collections.singletonList(site));
        check("signature categories", !sig3.equals(sig4));

        ParseService oldParse = new ParseService();
        oldParse.name = "旧";
        oldParse.url = "https://parse.example.org/?url=";
        check("parses preserved when incoming empty",
                VideoRepository.mergeParses(Collections.singletonList(oldParse),
                        Collections.emptyList()).size() == 1);
        ParseService newParse = new ParseService();
        newParse.name = "新";
        newParse.url = oldParse.url;
        List<ParseService> merged = VideoRepository.mergeParses(
                Collections.singletonList(oldParse),
                Collections.singletonList(newParse));
        check("parses incoming overrides same url",
                merged.size() == 1 && "新".equals(merged.get(0).name));

        Map<String, String> groups = FavoriteGroups.parse(
                "s1\tv1\t组A\ns1\tv2\t组B");
        Map<String, String> pruned = FavoriteGroups.prune(groups,
                new HashSet<>(Collections.singletonList(
                        FavoriteGroups.keyOf("s1", "v1"))));
        check("favorite groups prune", pruned.size() == 1
                && FavoriteGroups.groupNames(pruned).equals(
                        Collections.singletonList("组A")));

        BookSource noExplore = BookSource.parse(
                "{\"bookSourceUrl\":\"https://a.example.org\","
                        + "\"enabledExplore\":false,\"exploreUrl\":\"https://a.example.org/x\"}");
        check("enabledExplore false parsed", !noExplore.enabledExplore);
        BookSource defaultExplore = BookSource.parse(
                "{\"bookSourceUrl\":\"https://b.example.org\"}");
        check("enabledExplore default true", defaultExplore.enabledExplore);

        SearchBook b1 = new SearchBook();
        b1.name = "书一";
        b1.author = "作者";
        b1.bookUrl = "https://a.example.org/1";
        SearchBook b1again = new SearchBook();
        b1again.name = "书一";
        b1again.author = "作者";
        b1again.bookUrl = "https://a.example.org/1";
        SearchBook b2 = new SearchBook();
        b2.name = "书二";
        b2.author = "作者";
        b2.bookUrl = "https://a.example.org/2";
        check("page fingerprint repeat", ExploreAggregate.pageFingerprint(
                Collections.singletonList(b1)).equals(
                ExploreAggregate.pageFingerprint(
                        Collections.singletonList(b1again))));
        check("page fingerprint differs", !ExploreAggregate.pageFingerprint(
                Collections.singletonList(b1)).equals(
                ExploreAggregate.pageFingerprint(
                        Collections.singletonList(b2))));

        AggregateImporter.Report report = new AggregateImporter.Report();
        report.videoAccepted = 3;
        report.failedSections = 1;
        check("aggregate partial title",
                report.summary().startsWith("聚合源部分导入完成"));
        AggregateImporter.Preview preview = AggregateImporter.preview(
                "{\"taotaoAggregate\":1,\"name\":\"x\",\"musicSources\":["
                        + "{\"id\":\"bad\",\"name\":\"Bad\","
                        + "\"baseUrl\":\"http://insecure.example.org\"}]}");
        check("aggregate music errors counted", preview.musicErrors > 0);

        if (failed > 0) {
            System.out.println("NightPolishV244Test failed=" + failed);
            System.exit(1);
        }
        System.out.println("NightPolishV244Test OK");
    }
}
