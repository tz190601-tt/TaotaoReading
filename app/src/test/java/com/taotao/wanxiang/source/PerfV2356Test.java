package com.taotao.wanxiang.source;

import com.taotao.wanxiang.music.MusicLogic;
import com.taotao.wanxiang.music.MusicTrack;
import com.taotao.wanxiang.video.LineProber;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class PerfV2356Test {

    private static int failures = 0;

    private PerfV2356Test() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(new File(path).toPath()),
                    StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    public static void main(String[] args) {
        check("tick playing 1s", MusicLogic.tickDelayMs(true, false, false) == 1000L);
        check("tick buffering 1s", MusicLogic.tickDelayMs(false, true, false) == 1000L);
        check("tick sleep 1s", MusicLogic.tickDelayMs(false, false, true) == 1000L);
        check("tick paused idle 5s", MusicLogic.tickDelayMs(false, false, false) == 5000L);
        check("mini signature no queue",
                MusicLogic.miniPlayerSignature("k", true, false).isEmpty());
        check("mini signature stable",
                MusicLogic.miniPlayerSignature("k", true, true)
                        .equals(MusicLogic.miniPlayerSignature("k", true, true)));
        check("mini signature playing differs",
                !MusicLogic.miniPlayerSignature("k", true, true)
                        .equals(MusicLogic.miniPlayerSignature("k", false, true)));

        List<Long> pids = new ArrayList<>();
        List<MusicTrack> tracks = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            pids.add(7L);
            MusicTrack t = new MusicTrack();
            t.id = i;
            tracks.add(t);
        }
        pids.add(8L);
        MusicTrack other = new MusicTrack();
        other.id = 99;
        tracks.add(other);
        Map<Long, List<MusicTrack>> grouped =
                MusicLogic.groupPlaylistCovers(pids, tracks, 12);
        check("covers grouped cap 12", grouped.get(7L).size() == 12
                && grouped.get(7L).get(0).id == 0
                && grouped.get(7L).get(11).id == 11);
        check("covers grouped other playlist",
                grouped.get(8L).size() == 1 && grouped.get(8L).get(0).id == 99);
        check("covers grouped null safe",
                MusicLogic.groupPlaylistCovers(null, null, 12).isEmpty());
        check("covers grouped limit clamp",
                MusicLogic.groupPlaylistCovers(pids, tracks, 1000).get(7L).size() == 24);

        BookSource.clearComicCacheForTest();
        String comicJson = "{\"bookSourceUrl\":\"https://a.example\","
                + "\"bookSourceName\":\"A\",\"bookSourceType\":2}";
        String novelJson = "{\"bookSourceUrl\":\"https://a.example\","
                + "\"bookSourceName\":\"A\",\"bookSourceType\":0}";
        check("comic cached true",
                BookSource.isComicCached("https://a.example", comicJson));
        int afterFirst = BookSource.comicParseCount();
        check("comic cache hit no reparse",
                BookSource.isComicCached("https://a.example", comicJson)
                        && BookSource.comicParseCount() == afterFirst);
        check("comic cache changed json reparses",
                !BookSource.isComicCached("https://a.example", novelJson)
                        && BookSource.comicParseCount() == afterFirst + 1);
        check("comic cache empty safe",
                !BookSource.isComicCached("https://a.example", "")
                        && !BookSource.isComicCached(null, null));
        for (int i = 0; i < 300; i++) {
            BookSource.isComicCached("https://s" + i + ".example",
                    "{\"bookSourceUrl\":\"https://s" + i + ".example\","
                            + "\"bookSourceType\":2}");
        }
        check("comic cache capped 256", BookSource.comicCacheSize() <= 256);

        SourceRuleState.clearAll();
        BookSource src = new BookSource();
        src.bookSourceUrl = "https://vars.example";
        for (int i = 0; i < 200; i++) {
            SourceRuleState.setSourceVariable(src, "v" + i, "x" + i);
        }
        check("source vars capped 128",
                SourceRuleState.sourceVariableCount(src) == 128);
        check("source vars newest kept",
                "x199".equals(SourceRuleState.getSourceVariable(src, "v199")));
        check("source vars oldest evicted",
                SourceRuleState.getSourceVariable(src, "v0") == null);
        SourceRuleState.setSourceVariable(src, "v199", "y");
        check("source vars overwrite no grow",
                SourceRuleState.sourceVariableCount(src) == 128
                        && "y".equals(SourceRuleState.getSourceVariable(src, "v199")));
        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 300; i++) longName.append('n');
        SourceRuleState.setSourceVariable(src, longName.toString(), "z");
        check("source vars long name rejected",
                SourceRuleState.sourceVariableCount(src) == 128);
        SourceRuleState.clearAll();

        long now = 1_000_000L;
        for (int i = 0; i < 300; i++) {
            LineProber.markOk("k" + i, now + i, "https://v.example/" + i, "", "");
        }
        check("line prober newest cached", LineProber.cachedOk("k299", now + 300));
        check("line prober oldest evicted by cap",
                !LineProber.cachedOk("k0", now + 300));
        check("line prober null key safe",
                !LineProber.cachedOk(null, now)
                        && LineProber.cachedValue(null, now) == null);
        LineProber.markOk(null, now, "https://v.example", "", "");
        check("line prober null mark safe", true);

        String main = read("app/src/main/java/com/taotao/wanxiang/MainActivity.java");
        check("cold start shown dedupe wired",
                main.contains("shownBeforeResume")
                        && main.contains("if (!resumed) shownBeforeResume = true"));
        check("fog cache wired", main.contains("fogCache[index]")
                && main.contains("fogView.getBackground() != fogCache[index]"));
        check("badge and bottom guards wired",
                main.contains("lastBadgeLayoutKey")
                        && main.contains("lastBadgeSignature")
                        && main.contains("lastBottomSignature")
                        && main.contains("appliedTopInset"));
        String service = read("app/src/main/java/com/taotao/wanxiang/music/"
                + "MusicPlaybackService.java");
        check("service tick and sync gating wired",
                service.contains("MusicLogic.tickDelayMs")
                        && service.contains("lastStateQueueSignature")
                        && service.contains("lastMetadataSignature")
                        && service.contains("lastPlaybackSignature"));
        String mini = read("app/src/main/java/com/taotao/wanxiang/music/"
                + "MiniPlayerBar.java");
        check("mini player signature wired",
                mini.contains("miniPlayerSignature")
                        && mini.contains("lastSignature"));
        String musicPage = read("app/src/main/java/com/taotao/wanxiang/music/"
                + "MusicPage.java");
        check("music reload coalesced single covers query",
                musicPage.contains("reloadPending")
                        && musicPage.contains("playlistCoverTracksAll(12)")
                        && !musicPage.contains("dao.playlistCoverTracks(playlist.id"));
        String dao = read("app/src/main/java/com/taotao/wanxiang/music/"
                + "MusicDao.java");
        check("covers query bounded per playlist",
                dao.contains("playlistCoverTracksAll")
                        && dao.contains("SELECT COUNT(*) FROM music_playlist_items i2"));
        String cover = read("app/src/main/java/com/taotao/wanxiang/ui/"
                + "CoverLoader.java");
        check("cover waiting and failed caps wired",
                cover.contains("MAX_WAITING_CALLBACKS = 64")
                        && cover.contains("MAX_FAILED_ENTRIES = 512")
                        && !cover.contains("FAILED_AT.clear()"));
        String comic = read("app/src/main/java/com/taotao/wanxiang/data/"
                + "ComicImageLoader.java");
        check("comic waiters cap and null cb guard",
                comic.contains("MAX_WAITERS = 128")
                        && comic.contains("if (cb == null) return;"));
        String shelf = read("app/src/main/java/com/taotao/wanxiang/ui/"
                + "BookshelfPage.java");
        check("shelf comic cache wired", shelf.contains("isComicCached"));

        String gradle = read("app/build.gradle");
        check("versionCode 122", gradle.contains("versionCode = 122"));
        check("versionName 2.3.66",
                gradle.contains("versionName = \"2.3.66\""));
        String manifest = read("app/src/main/AndroidManifest.xml");
        check("manifest 122 2.3.66", manifest.contains("android:versionCode=\"122\"")
                && manifest.contains("android:versionName=\"2.3.66\""));

        if (failures > 0) {
            System.out.println(failures + " FAILURES");
            System.exit(1);
        }
        System.out.println("ALL PASS");
    }
}
