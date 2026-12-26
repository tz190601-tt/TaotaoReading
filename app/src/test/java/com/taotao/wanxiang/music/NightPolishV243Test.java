package com.taotao.wanxiang.music;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;

public final class NightPolishV243Test {
    private static int failed;

    private NightPolishV243Test() {
    }

    private static void check(String name, boolean ok) {
        if (!ok) {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    public static void main(String[] args) {
        MusicLogic.QueueState q = new MusicLogic.QueueState();
        q.setQueue(null, Arrays.asList(1L, 2L, 3L), 2);
        q.mode = MusicLogic.MODE_SEQUENCE;
        check("sequence tail manual next", q.nextIndex(false) == -1);
        check("sequence tail auto next", q.nextIndex(true) == -1);
        q.mode = MusicLogic.MODE_LOOP_ALL;
        check("loop all wraps", q.nextIndex(false) == 0);
        q.mode = MusicLogic.MODE_LOOP_ONE;
        check("loop one auto repeats", q.nextIndex(true) == 2);
        check("loop one manual tail", q.nextIndex(false) == -1);

        check("host trailing dot", MusicLogic.hostAllowed(
                "https://cdn.example.com./a.mp3", "https://example.com",
                Collections.singletonList("*.example.com")));
        check("host double dot rejected", !MusicLogic.hostAllowed(
                "https://cdn.example.com../a.mp3", "https://example.com",
                Collections.singletonList("*.example.com")));
        check("host wildcard empty suffix", !MusicLogic.hostAllowed(
                "https://evil.test/a.mp3", "https://example.com",
                Collections.singletonList("*.")));

        byte[] ebml = {0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 0, 0, 0, 0};
        check("ebml audio", MusicV3.looksLikeAudio(ebml));
        byte[] riffWave = "RIFFxxxxWAVEfmt ".getBytes(StandardCharsets.US_ASCII);
        byte[] riffAvi = "RIFFxxxxAVI LIST".getBytes(StandardCharsets.US_ASCII);
        check("riff wave audio", MusicV3.looksLikeAudio(riffWave));
        check("riff avi not audio", !MusicV3.looksLikeAudio(riffAvi));
        byte[] bomHtml = "\uFEFF<html>blocked</html>".getBytes(StandardCharsets.UTF_8);
        check("bom html invalid", MusicV3.classifyMedia(200,
                "application/octet-stream", bomHtml, null) == MusicV3.MEDIA_INVALID);
        byte[] bomManifest = "\uFEFF#EXTM3U\n#EXT-X-VERSION:3"
                .getBytes(StandardCharsets.UTF_8);
        check("bom manifest", MusicV3.classifyMedia(200,
                "application/octet-stream", bomManifest, null) == MusicV3.MEDIA_MANIFEST);
        byte[] id3 = "ID3\u0003\u0000\u0000\u0000\u0000\u0000\u0000"
                .getBytes(StandardCharsets.ISO_8859_1);
        check("octet-stream audius sentinel", MusicV3.classifyMedia(200,
                "application/octet-stream", id3, null) == MusicV3.MEDIA_AUDIO);

        if (failed > 0) {
            System.out.println("NightPolishV243Test failed=" + failed);
            System.exit(1);
        }
        System.out.println("NightPolishV243Test OK");
    }
}
