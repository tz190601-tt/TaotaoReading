package com.taotao.wanxiang.music;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

public class MusicLogicTest {
    private static int failed;
    private static void check(String name, boolean ok) {
        if (!ok) { failed++; System.out.println("FAIL " + name); }
    }
    public static void main(String[] args) {
        MusicLogic.QueueState q = new MusicLogic.QueueState();
        q.setQueue(null, Arrays.asList(1L, 2L, 3L), 0);
        check("sequence next", q.moveNext(true) && q.currentTrackId() == 2L);
        check("previous history", q.movePrevious() && q.currentTrackId() == 1L);
        q.jumpTo(2);
        check("sequence end auto", !q.moveNext(true));
        q.setMode(MusicLogic.MODE_LOOP_ALL, new Random(1));
        check("loop all wraps", q.moveNext(true) && q.currentTrackId() == 1L);
        q.setMode(MusicLogic.MODE_LOOP_ONE, new Random(1));
        check("loop one stays", q.moveNext(true) && q.currentTrackId() == 1L);
        q.setMode(MusicLogic.MODE_SEQUENCE, new Random(1));
        int at = q.insertNext(9L);
        check("insert next", at == 1 && q.trackIds.get(1) == 9L
                && q.currentTrackId() == 1L);
        int tail = q.append(10L);
        check("append", tail == q.size() - 1 && q.trackIds.get(tail) == 10L);
        MusicLogic.QueueState shuffle = new MusicLogic.QueueState();
        shuffle.setQueue(null, Arrays.asList(1L, 2L, 3L, 4L), 0);
        shuffle.setMode(MusicLogic.MODE_SHUFFLE, new Random(42));
        check("shuffle anchored", shuffle.shuffleOrder.get(0) == 0);
        check("shuffle next", shuffle.moveNext(true)
                && shuffle.currentIndex != 0);
        check("host allowed base", MusicLogic.hostAllowed(
                "https://music.example.org/a.mp3", "https://music.example.org",
                Arrays.asList("cdn.example.org")));
        check("host allowed cdn", MusicLogic.hostAllowed(
                "https://cdn.example.org/a.mp3", "https://music.example.org",
                Arrays.asList("cdn.example.org")));
        check("host denied", !MusicLogic.hostAllowed(
                "https://evil.example.net/a.mp3", "https://music.example.org",
                Arrays.asList("cdn.example.org")));
        check("http denied", !MusicLogic.hostAllowed(
                "http://music.example.org/a.mp3", "https://music.example.org", null));
        MusicSource source = new MusicSource();
        source.baseUrl = "https://music.example.org";
        source.search = "/tracks?q={query}&page={page}";
        source.play = "/tracks/{id}/stream";
        String url = MusicLogic.buildSearchUrl(source, "林 俊杰", 2);
        check("search url encoded", url.startsWith(
                "https://music.example.org/tracks?q=") && url.contains("page=2")
                && !url.contains(" "));
        check("play url", "https://music.example.org/tracks/a%2Fb/stream".equals(
                MusicLogic.buildPlayUrl(source, "a/b")));
        List<MusicLogic.LrcLine> lrc = MusicLogic.parseLrc(
                "\uFEFF[offset:500]\n[00:10.00][00:20.00]两遍\n[00:05.50]先\n");
        check("lrc parse", lrc.size() == 3 && lrc.get(0).timeMs == 6000
                && "先".equals(lrc.get(0).text));
        check("lrc index", MusicLogic.lrcIndexAt(lrc, 11000) == 1
                && MusicLogic.lrcIndexAt(lrc, 100) == -1);
        check("format time", "3:05".equals(MusicLogic.formatTime(185000))
                && "0:00".equals(MusicLogic.formatTime(0)));
        List<MusicTrack> tracks = new ArrayList<>();
        MusicTrack a = new MusicTrack(); a.sourceKey = "x"; a.title = "A";
        MusicTrack b = new MusicTrack(); b.sourceKey = "x"; b.title = "B";
        tracks.add(a); tracks.add(b);
        check("dedupe key", MusicLogic.dedupeBySourceKey(tracks).size() == 1);
        check("average color", MusicLogic.averageColor(
                new int[]{0xFF000000, 0xFFFFFFFF, 0x00FF0000}) == 0xFF7F7F7F);
        check("average empty", MusicLogic.averageColor(new int[0]) == 0
                && MusicLogic.averageColor(null) == 0);
        check("blend color", MusicLogic.blendColor(0xFF000000, 0xFFFFFFFF, 0.5f)
                == 0xFF808080);
        check("backdrop fallback", MusicLogic.backdropColor(0xFF101010, 0, true)
                == 0xFF101010);
        int backdrop = MusicLogic.backdropColor(0xFF000000, 0xFFFF0000, true);
        check("backdrop tinted", ((backdrop >> 16) & 0xFF) > (backdrop & 0xFF));
        System.out.println("MusicLogicTest failed=" + failed);
        if (failed > 0) System.exit(1);
    }
}
