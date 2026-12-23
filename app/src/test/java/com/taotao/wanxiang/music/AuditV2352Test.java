package com.taotao.wanxiang.music;

import com.taotao.wanxiang.ui.HomeLogic;
import com.taotao.wanxiang.video.SrtParser;
import com.taotao.wanxiang.video.VideoPlaybackLogic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class AuditV2352Test {
    private static int failed;

    private static void check(String name, boolean ok) {
        if (!ok) {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    public static void main(String[] args) throws Exception {
        byte[] flac = new byte[64];
        flac[0] = 'f';
        flac[1] = 'L';
        flac[2] = 'a';
        flac[3] = 'C';
        flac[4] = (byte) 0x84;
        flac[7] = 40;
        flac[8] = 0;
        flac[9] = 0;
        flac[10] = 0;
        flac[11] = (byte) 0x80;
        check("rg vorbis vendor overflow no crash",
                !PlaybackFx.parseReplayGain(flac).present);

        byte[] id3 = new byte[64];
        id3[0] = 'I';
        id3[1] = 'D';
        id3[2] = '3';
        id3[3] = 3;
        id3[5] = 0x40;
        id3[9] = 40;
        id3[10] = 0x7F;
        id3[11] = (byte) 0xFF;
        id3[12] = (byte) 0xFF;
        id3[13] = (byte) 0xFF;
        check("rg id3 ext overflow no crash",
                !PlaybackFx.parseReplayGain(id3).present);

        StringBuilder manyStamps = new StringBuilder();
        for (int i = 0; i < 20000; i++) manyStamps.append("[00:01.00]");
        manyStamps.append("词");
        check("lrc stamps capped",
                MusicLogic.parseLrc(manyStamps.toString()).size() <= 16);
        check("lrc nan stamp rejected",
                MusicLogic.parseLrc("[00:NaN]词").isEmpty());
        check("lrc huge minute rejected",
                MusicLogic.parseLrc("[999999999:00.00]词").isEmpty());

        check("host userinfo rejected", !MusicLogic.hostAllowed(
                "https://cdn.example.org@evil.example.net/a.mp3",
                "https://api.example.org",
                java.util.Collections.singletonList("*.example.org")));
        check("host newline rejected", !MusicLogic.hostAllowed(
                "https://cdn.example.org/a.mp3\nhttps://evil.example.net/x",
                "https://api.example.org",
                java.util.Collections.singletonList("*")));
        check("host wildcard still allowed", MusicLogic.hostAllowed(
                "https://node1.example.net/a.mp3",
                "https://api.audius.co",
                java.util.Collections.singletonList("*")));
        check("mapping hasMore string", MusicMapping.asBool("true")
                && MusicMapping.asBool("1") && !MusicMapping.asBool("false"));

        MusicTrack online = new MusicTrack();
        online.kind = MusicTrack.KIND_ONLINE;
        online.title = "歌";
        online.artist = "手";
        online.playUrl = "https://cdn.example.org/a.mp3\n#EXTINF:-1,注入\nhttps://evil.example.net/x";
        List<MusicTrack> one = new ArrayList<>();
        one.add(online);
        String rendered = M3uPlaylist.render("单", one, null).text;
        check("m3u location newline cleaned",
                M3uPlaylist.parse(rendered).size() == 1);
        check("m3u extinf nan duration",
                M3uPlaylist.parse("#EXTM3U\n#EXTINF:NaN,手 - 歌\nMusic/a.mp3\n")
                        .get(0).durationSec == -1);
        check("m3u percent emoji filename", "Music/🎵.mp3".equals(
                M3uPlaylist.normalizePath("Music/%F0%9F%8E%B5.mp3"))
                && "🎵.mp3".equals(M3uPlaylist.fileNameOf("Music/%F0%9F%8E%B5.mp3")));

        List<SrtParser.Cue> badMinutes = SrtParser.parse(
                "1\n00:99:01,000 --> 00:99:03,000\n坏\n");
        check("srt minutes over 59 with hours rejected", badMinutes.isEmpty());
        StringBuilder overlap = new StringBuilder();
        overlap.append("1\n00:00:00,000 --> 00:01:00,000\n长句\n\n");
        for (int i = 0; i < 10; i++) {
            overlap.append(i + 2).append("\n00:00:0").append(i)
                    .append(",000 --> 00:00:0").append(i)
                    .append(",500\n短\n\n");
        }
        check("srt overlapping long cue found",
                "长句".equals(SrtParser.cueTextAt(
                        SrtParser.parse(overlap.toString()), 30000, 0)));

        Map<String, VideoPlaybackLogic.SkipMemory> skip = new LinkedHashMap<>();
        for (int i = 0; i < 250; i++) {
            skip.put(VideoPlaybackLogic.showKey("site", "vod" + i),
                    new VideoPlaybackLogic.SkipMemory(90000, 60000));
        }
        check("skip memory capped", VideoPlaybackLogic.decodeSkipMemory(
                VideoPlaybackLogic.encodeSkipMemory(skip)).size() == 200);
        check("seek overflow safe",
                VideoPlaybackLogic.seekTargetMs(Long.MAX_VALUE / 2, 500) > 0
                        && VideoPlaybackLogic.progressPermille(
                                Long.MAX_VALUE / 2, Long.MAX_VALUE / 2) == 1000);

        Map<String, Long> hidden = new HashMap<>();
        hidden.put("video:site,with|pipe:vod,1", 123L);
        check("hidden key with comma pipe roundtrip",
                HomeLogic.parseHiddenItems(HomeLogic.joinHiddenItems(hidden))
                        .get("video:site,with|pipe:vod,1") == 123L);
        check("hidden legacy still parses",
                HomeLogic.parseHiddenItems("book:10|350").get("book:10") == 350L);

        if (failed > 0) {
            System.out.println("AuditV2352Test failed=" + failed);
            System.exit(1);
        }
        System.out.println("AuditV2352Test ok");
    }
}
