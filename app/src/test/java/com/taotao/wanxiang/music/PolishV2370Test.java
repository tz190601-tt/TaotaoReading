package com.taotao.wanxiang.music;

import com.taotao.wanxiang.data.AggregateImporter;
import com.taotao.wanxiang.video.BuiltinRemovalLogic;
import com.taotao.wanxiang.video.VideoSite;
import com.taotao.wanxiang.video.VideoSourcesActivity;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Collections;

public class PolishV2370Test {
    private static int failed;

    private static void check(String name, boolean ok) {
        if (!ok) {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    private static MusicTrack track(String title, String artist, String version) {
        MusicTrack t = new MusicTrack();
        t.kind = MusicTrack.KIND_ONLINE;
        t.title = title;
        t.artist = artist;
        t.version = version;
        t.durationMs = 200000;
        return t;
    }

    public static void main(String[] args) throws Exception {
        check("alive not live tag",
                !MusicV3.versionTags("Alive", "").contains("live"));
        check("alive live is live tag",
                MusicV3.versionTags("Alive (Live)", "").contains("live"));
        check("discovery not cover tag",
                !MusicV3.versionTags("Discovery", "").contains("cover"));
        check("feather not duet tag",
                !MusicV3.versionTags("Feather", "").contains("duet"));
        check("coreTitle keeps alive",
                MusicV3.coreTitle("Alive", "").contains("alive"));
        check("live version not auto replace",
                !MusicV3.mayAutoReplace(track("Alive", "Singer", ""),
                        track("Alive Live", "Singer", "Live")));
        check("hls suffix", MusicPlaybackService.isHlsUri(
                "https://cdn.example.com/a/b.m3u8?token=x"));
        check("mp3 not hls", !MusicPlaybackService.isHlsUri(
                "https://cdn.example.com/a/b.mp3?next=.m3u8"));
        check("null not hls", !MusicPlaybackService.isHlsUri(null));

        AggregateImporter.Preview preview = AggregateImporter.preview(
                "{\"taotaoAggregate\":1,\"bookSources\":[{}]}");
        check("invalid-only aggregate has no valid", !preview.hasValid());

        VideoSite site = new VideoSite();
        site.key = "k1";
        site.name = "站一";
        site.api = "https://a.example.com/api";
        site.enabled = true;
        String sig1 = BuiltinRemovalLogic.siteSignature(
                Collections.singletonList(site));
        site.api = "https://b.example.com/api";
        String sig2 = BuiltinRemovalLogic.siteSignature(
                Collections.singletonList(site));
        check("site signature tracks api change", !sig1.equals(sig2));

        check("aggregate label",
                "聚合源".equals(VideoSourcesActivity.sourceLabel("aggregate")));
        check("unknown label not raw",
                !"weird".equals(VideoSourcesActivity.sourceLabel("weird")));

        String service = new String(Files.readAllBytes(Paths.get(
                "app/src/main/java/com/taotao/wanxiang/music/"
                        + "MusicPlaybackService.java")), StandardCharsets.UTF_8);
        check("toggle uses playWhenReady",
                service.contains("player.getPlayWhenReady()"));
        check("error skip respects userPaused",
                service.contains("if (!userPaused\n                && skipStreak"));
        String repo = new String(Files.readAllBytes(Paths.get(
                "app/src/main/java/com/taotao/wanxiang/video/"
                        + "VideoRepository.java")), StandardCharsets.UTF_8);
        check("aggregate upserts sites", repo.contains("upsertConfigSites")
                && !repo.contains("replaceConfigSites"));

        if (failed > 0) {
            System.out.println("PolishV2370Test FAILED " + failed);
            System.exit(1);
        }
        System.out.println("PolishV2370Test OK");
    }
}
