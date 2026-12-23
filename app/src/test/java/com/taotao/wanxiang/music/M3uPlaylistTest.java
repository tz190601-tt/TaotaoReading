package com.taotao.wanxiang.music;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class M3uPlaylistTest {
    private static int failed;

    private static void check(String name, boolean ok) {
        if (!ok) {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    private static MusicTrack local(long id, String documentId, String title,
                                    String artist, long durationMs) {
        MusicTrack t = new MusicTrack();
        t.id = id;
        t.kind = MusicTrack.KIND_LOCAL;
        t.sourceKey = "local:com.android.externalstorage.documents:" + documentId;
        t.uri = "content://com.android.externalstorage.documents/document/"
                + documentId.replace(":", "%3A").replace("/", "%2F");
        t.title = title;
        t.artist = artist;
        t.durationMs = durationMs;
        return t;
    }

    public static void main(String[] args) {
        List<MusicTrack> tracks = new ArrayList<>();
        tracks.add(local(1, "primary:Music/周杰伦/晴天.mp3", "晴天", "周杰伦", 269000));
        tracks.add(local(2, "primary:Music/林俊杰/江南.flac", "江南", "林俊杰", 0));
        MusicTrack online = new MusicTrack();
        online.id = 3;
        online.kind = MusicTrack.KIND_ONLINE;
        online.title = "在线歌";
        online.artist = "歌手";
        online.playUrl = "https://cdn.example.org/a.mp3";
        tracks.add(online);
        MusicTrack onlineNoUrl = new MusicTrack();
        onlineNoUrl.id = 4;
        onlineNoUrl.kind = MusicTrack.KIND_ONLINE;
        onlineNoUrl.title = "无地址";
        tracks.add(onlineNoUrl);

        M3uPlaylist.RenderResult rendered =
                M3uPlaylist.render("我的歌单", tracks, null);
        check("render exported", rendered.exported == 3 && rendered.skipped == 1);
        check("render header", rendered.text.startsWith(
                "#EXTM3U\n#PLAYLIST:我的歌单\n"));
        check("render extinf", rendered.text.contains(
                "#EXTINF:269,周杰伦 - 晴天\nMusic/周杰伦/晴天.mp3\n"));
        check("render unknown duration", rendered.text.contains(
                "#EXTINF:-1,林俊杰 - 江南\nMusic/林俊杰/江南.flac\n"));
        check("render online url", rendered.text.contains(
                "https://cdn.example.org/a.mp3\n"));

        List<M3uPlaylist.Entry> roundTrip = M3uPlaylist.parse(rendered.text);
        check("round trip size", roundTrip.size() == 3);
        check("round trip fields", roundTrip.get(0).durationSec == 269
                && "周杰伦".equals(roundTrip.get(0).artist)
                && "晴天".equals(roundTrip.get(0).title)
                && "Music/周杰伦/晴天.mp3".equals(roundTrip.get(0).location));
        check("playlist name", "我的歌单".equals(
                M3uPlaylist.playlistName(rendered.text)));

        M3uPlaylist.RenderResult relative = M3uPlaylist.render("x",
                Arrays.asList(tracks.get(0), tracks.get(1)), "Music");
        check("relative same dir", relative.text.contains("周杰伦/晴天.mp3\n")
                && relative.text.contains("林俊杰/江南.flac\n"));
        check("relative parent", "../林俊杰/江南.flac".equals(
                M3uPlaylist.relativePath("Music/林俊杰/江南.flac", "Music/周杰伦")));

        String messy = "\uFEFF#EXTM3U\r\n"
                + "#EXTINF:200,周杰伦 - 晴天\r\n"
                + "/storage/emulated/0/Music/周杰伦/晴天.mp3\r\n"
                + "\r\n"
                + "Music\\林俊杰\\江南.flac\r\n"
                + "#EXTGRP:忽略\n"
                + "#EXTINF:-1 tvg-id=\"x\",只有歌名\n"
                + "./Music/周杰伦/晴天.mp3\n"
                + "#EXTINF:abc,\n"
                + "不存在的歌.mp3\n";
        List<M3uPlaylist.Entry> parsed = M3uPlaylist.parse(messy);
        check("parse messy size", parsed.size() == 4);
        check("parse absolute", parsed.get(0).durationSec == 200
                && parsed.get(0).location.startsWith("/storage/"));
        check("parse no extinf", "江南".equals(parsed.get(1).title)
                && parsed.get(1).durationSec == -1);
        check("parse extinf attrs", "只有歌名".equals(parsed.get(2).title)
                && parsed.get(2).artist.isEmpty());
        check("parse bad duration", parsed.get(3).durationSec == -1);

        M3uPlaylist.MatchResult matched = M3uPlaylist.match(parsed, tracks);
        check("match suffix and duplicate", matched.matchedIds.equals(
                Arrays.asList(1L, 2L)) && matched.duplicates == 1);
        check("match unmatched kept", matched.unmatched.size() == 1
                && "不存在的歌.mp3".equals(matched.unmatched.get(0).location));

        List<MusicTrack> dupNames = new ArrayList<>();
        dupNames.add(local(10, "primary:A/同名.mp3", "同名", "甲", 1000));
        dupNames.add(local(11, "primary:B/同名.mp3", "同名", "乙", 1000));
        M3uPlaylist.MatchResult ambiguous = M3uPlaylist.match(
                M3uPlaylist.parse("#EXTM3U\n同名.mp3\n"), dupNames);
        check("ambiguous basename unmatched", ambiguous.matchedIds.isEmpty()
                && ambiguous.unmatched.size() == 1);
        M3uPlaylist.MatchResult byFolder = M3uPlaylist.match(
                M3uPlaylist.parse("#EXTM3U\nB/同名.mp3\n"), dupNames);
        check("folder disambiguates", byFolder.matchedIds.equals(Arrays.asList(11L)));

        M3uPlaylist.MatchResult byUrl = M3uPlaylist.match(M3uPlaylist.parse(
                "#EXTM3U\nhttps://cdn.example.org/a.mp3\n"
                        + "https://other.example.org/b.mp3\n"), tracks);
        check("match online url", byUrl.matchedIds.equals(Arrays.asList(3L))
                && byUrl.unmatched.size() == 1);

        M3uPlaylist.MatchResult encoded = M3uPlaylist.match(M3uPlaylist.parse(
                "#EXTM3U\nMusic/%E5%91%A8%E6%9D%B0%E4%BC%A6/%E6%99%B4%E5%A4%A9.mp3\n"),
                tracks);
        check("match percent encoded chinese",
                encoded.matchedIds.equals(Arrays.asList(1L)));

        check("moved up", M3uPlaylist.moved(Arrays.asList(1L, 2L, 3L), 1, -1)
                .equals(Arrays.asList(2L, 1L, 3L)));
        check("moved down", M3uPlaylist.moved(Arrays.asList(1L, 2L, 3L), 1, 1)
                .equals(Arrays.asList(1L, 3L, 2L)));
        check("moved boundary", M3uPlaylist.moved(Arrays.asList(1L, 2L), 0, -1) == null
                && M3uPlaylist.moved(Arrays.asList(1L, 2L), 1, 1) == null);

        check("empty parse", M3uPlaylist.parse("").isEmpty()
                && M3uPlaylist.parse(null).isEmpty());
        check("normalize dotdot", "Music/晴天.mp3".equals(
                M3uPlaylist.normalizePath("Music/周杰伦/../晴天.mp3")));

        System.out.println("M3uPlaylistTest failed=" + failed);
        if (failed > 0) System.exit(1);
    }
}
