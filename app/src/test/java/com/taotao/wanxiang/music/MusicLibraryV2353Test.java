package com.taotao.wanxiang.music;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class MusicLibraryV2353Test {
    private static int failed;

    private static void check(String name, boolean ok) {
        if (!ok) {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    private static MusicTrack track(long id, String title, String artist,
                                    String album) {
        MusicTrack t = new MusicTrack();
        t.id = id;
        t.title = title;
        t.artist = artist;
        t.album = album;
        t.sourceKey = "local:test:" + id;
        t.uri = "content://test/" + id;
        return t;
    }

    public static void main(String[] args) {
        List<MusicTrack> tracks = Arrays.asList(
                track(1, "A", "周杰伦", "叶惠美"),
                track(2, "B", "周杰伦 ", " 叶惠美"),
                track(3, "C", "蔡依林", "叶惠美"),
                track(4, "D", "", ""),
                track(5, "E", "林俊杰 feat. 蔡依林", "重拾_快乐"),
                track(6, "F", "AC/DC", "Back In Black"),
                track(7, "G", "五月天、陈绮贞", "自传"));
        List<MusicLogic.TrackGroup> albums =
                MusicLogic.groupTracks(tracks, true);
        check("album trim merge", albums.size() == 6);
        MusicLogic.TrackGroup ye = null;
        for (MusicLogic.TrackGroup g : albums) {
            if (g.title.equals("叶惠美") && g.subtitle.equals("周杰伦")) {
                ye = g;
            }
        }
        check("album same name split by artist",
                ye != null && ye.tracks.size() == 2);
        check("unknown album last", albums.get(albums.size() - 1).unknown);

        List<MusicLogic.TrackGroup> artists =
                MusicLogic.groupTracks(tracks, false);
        boolean hasJolin = false;
        boolean hasAcdc = false;
        boolean hasMayday = false;
        boolean hasChen = false;
        for (MusicLogic.TrackGroup g : artists) {
            if (g.title.equals("蔡依林")) {
                hasJolin = g.tracks.size() == 2;
            }
            if (g.title.equals("AC/DC")) hasAcdc = true;
            if (g.title.equals("五月天")) hasMayday = true;
            if (g.title.equals("陈绮贞")) hasChen = true;
        }
        check("feat split", hasJolin);
        check("slash no space kept", hasAcdc);
        check("dunhao split", hasMayday && hasChen);
        check("unknown artist last",
                artists.get(artists.size() - 1).unknown);
        check("split dedupe",
                MusicLogic.splitArtists("A & a").size() == 1);
        check("tag key collapse",
                MusicLogic.tagKey("  Hello   World ").equals("hello world"));

        MusicTrack old = track(9, "旧名", "旧歌手", "旧专辑");
        old.likedAt = 123;
        old.lastPlayedAt = 456;
        old.addTime = 789;
        old.lyricsUri = "content://lrc/9";
        old.durationMs = 1000;
        MusicTrack fresh = track(0, " 新名 ", "新歌手", "");
        fresh.durationMs = 0;
        fresh.rgPresent = true;
        fresh.rgGainDb = -6.5;
        fresh.rgPeak = 0.9;
        MusicTrack merged = MusicLogic.mergeRescan(old, fresh);
        check("merge keeps identity", merged.id == 9
                && merged.sourceKey.equals(old.sourceKey)
                && merged.uri.equals(old.uri));
        check("merge keeps user state", merged.likedAt == 123
                && merged.lastPlayedAt == 456 && merged.addTime == 789
                && merged.lyricsUri.equals("content://lrc/9"));
        check("merge updates tags", merged.title.equals("新名")
                && merged.artist.equals("新歌手")
                && merged.album.equals("旧专辑")
                && merged.durationMs == 1000);
        check("merge updates rg", merged.rgPresent
                && merged.rgGainDb == -6.5 && merged.rgPeak == 0.9);
        MusicTrack cleared = MusicLogic.mergeRescan(merged,
                track(0, "", "", ""));
        check("merge clears rg when tag gone", !cleared.rgPresent);
        check("needs rescan", MusicLogic.needsRescan(
                Arrays.asList(old)));
        MusicTrack online = track(10, "O", "X", "Y");
        online.kind = MusicTrack.KIND_ONLINE;
        check("online no rescan", !MusicLogic.needsRescan(
                Arrays.asList(online)));
        check("empty no rescan", !MusicLogic.needsRescan(
                new ArrayList<MusicTrack>()));

        long[] lib = MusicLogic.parseMediaId(
                MusicLogic.mediaIdForTrack(MusicLogic.MEDIA_LIBRARY, 42));
        check("media id library", lib != null && lib[0] == 0
                && lib[2] == 42);
        long[] liked = MusicLogic.parseMediaId(
                MusicLogic.mediaIdForTrack(MusicLogic.MEDIA_LIKED, 7));
        check("media id liked", liked != null && liked[0] == 1
                && liked[2] == 7);
        long[] playlist = MusicLogic.parseMediaId(
                MusicLogic.mediaIdForPlaylistTrack(3, 9));
        check("media id playlist", playlist != null && playlist[0] == 2
                && playlist[1] == 3 && playlist[2] == 9);
        check("media id rejects junk",
                MusicLogic.parseMediaId("library:abc") == null
                        && MusicLogic.parseMediaId("library:-1") == null
                        && MusicLogic.parseMediaId("root") == null
                        && MusicLogic.parseMediaId(null) == null
                        && MusicLogic.parseMediaId("playlist:3") == null);
        check("browse whitelist", MusicLogic.browseClientAllowed(
                "com.google.android.projection.gearhead", "com.taotao.wanxiang")
                && MusicLogic.browseClientAllowed("com.taotao.wanxiang",
                        "com.taotao.wanxiang")
                && !MusicLogic.browseClientAllowed("com.evil.app",
                        "com.taotao.wanxiang")
                && !MusicLogic.browseClientAllowed(null,
                        "com.taotao.wanxiang"));

        check("cache clamp", MusicLogic.clampCacheMb(10) == 128
                && MusicLogic.clampCacheMb(256) == 256
                && MusicLogic.clampCacheMb(300) == 512
                && MusicLogic.clampCacheMb(99999) == 2048);
        check("format bytes", MusicLogic.formatBytes(512).equals("512 B")
                && MusicLogic.formatBytes(5 * 1024 * 1024).equals("5 MB")
                && MusicLogic.formatBytes(1536L * 1024 * 1024)
                        .equals("1.5 GB"));

        if (failed > 0) {
            System.out.println("MusicLibraryV2353Test: " + failed
                    + " failed");
            System.exit(1);
        }
        System.out.println("MusicLibraryV2353Test: all passed");
    }
}
