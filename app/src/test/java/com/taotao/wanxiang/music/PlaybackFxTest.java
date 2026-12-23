package com.taotao.wanxiang.music;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

public class PlaybackFxTest {
    private static int failed;
    private static void check(String name, boolean ok) {
        if (!ok) { failed++; System.out.println("FAIL " + name); }
    }
    private static boolean near(double a, double b, double eps) {
        return Math.abs(a - b) <= eps;
    }

    private static byte[] id3Txxx(String key, String value, int encoding)
            throws Exception {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(encoding);
        if (encoding == 3) {
            body.write(key.getBytes(StandardCharsets.UTF_8));
            body.write(0);
            body.write(value.getBytes(StandardCharsets.UTF_8));
        } else {
            body.write(key.getBytes("UTF-16BE"));
            body.write(0);
            body.write(0);
            body.write(value.getBytes("UTF-16BE"));
        }
        byte[] frameBody = body.toByteArray();
        ByteArrayOutputStream tag = new ByteArrayOutputStream();
        tag.write("TXXX".getBytes(StandardCharsets.ISO_8859_1));
        tag.write((frameBody.length >>> 24) & 0xFF);
        tag.write((frameBody.length >>> 16) & 0xFF);
        tag.write((frameBody.length >>> 8) & 0xFF);
        tag.write(frameBody.length & 0xFF);
        tag.write(0);
        tag.write(0);
        tag.write(frameBody);
        byte[] frames = tag.toByteArray();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write("ID3".getBytes(StandardCharsets.ISO_8859_1));
        out.write(3);
        out.write(0);
        out.write(0);
        out.write((frames.length >>> 21) & 0x7F);
        out.write((frames.length >>> 14) & 0x7F);
        out.write((frames.length >>> 7) & 0x7F);
        out.write(frames.length & 0x7F);
        out.write(frames);
        out.write(new byte[64]);
        return out.toByteArray();
    }

    private static byte[] flac(String... entries) throws Exception {
        ByteArrayOutputStream comment = new ByteArrayOutputStream();
        writeLe32(comment, 4);
        comment.write("test".getBytes(StandardCharsets.UTF_8));
        writeLe32(comment, entries.length);
        for (String e : entries) {
            byte[] b = e.getBytes(StandardCharsets.UTF_8);
            writeLe32(comment, b.length);
            comment.write(b);
        }
        byte[] body = comment.toByteArray();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write("fLaC".getBytes(StandardCharsets.ISO_8859_1));
        out.write(0x84);
        out.write((body.length >>> 16) & 0xFF);
        out.write((body.length >>> 8) & 0xFF);
        out.write(body.length & 0xFF);
        out.write(body);
        out.write(new byte[64]);
        return out.toByteArray();
    }

    private static void writeLe32(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
        out.write((v >>> 16) & 0xFF);
        out.write((v >>> 24) & 0xFF);
    }

    public static void main(String[] args) throws Exception {
        check("crossfade clamp", PlaybackFx.clampCrossfadeSec(-1) == 0
                && PlaybackFx.clampCrossfadeSec(99) == 8
                && PlaybackFx.clampCrossfadeSec(4) == 4);
        check("rate clamp", PlaybackFx.clampRate(0.1f) == 0.5f
                && PlaybackFx.clampRate(3f) == 2.0f
                && PlaybackFx.rateFromX100(125) == 1.25f
                && PlaybackFx.clampRate(Float.NaN) == 1f);
        check("can fade sequence", PlaybackFx.canCrossfade(
                MusicLogic.MODE_SEQUENCE, 4, false, 1, 0));
        check("can fade loop all wrap", PlaybackFx.canCrossfade(
                MusicLogic.MODE_LOOP_ALL, 4, false, 0, 2));
        check("no fade shuffle", !PlaybackFx.canCrossfade(
                MusicLogic.MODE_SHUFFLE, 4, false, 1, 0));
        check("no fade loop one", !PlaybackFx.canCrossfade(
                MusicLogic.MODE_LOOP_ONE, 4, false, 0, 0));
        check("no fade off", !PlaybackFx.canCrossfade(
                MusicLogic.MODE_SEQUENCE, 0, false, 1, 0));
        check("no fade sleep end", !PlaybackFx.canCrossfade(
                MusicLogic.MODE_SEQUENCE, 4, true, 1, 0));
        check("no fade no next", !PlaybackFx.canCrossfade(
                MusicLogic.MODE_SEQUENCE, 4, false, -1, 0));
        check("preload window", PlaybackFx.shouldPreload(29000, 4, true, false)
                && !PlaybackFx.shouldPreload(30000, 4, true, false));
        check("no preload paused", !PlaybackFx.shouldPreload(10000, 4, false, true)
                && !PlaybackFx.shouldPreload(10000, 4, true, true));
        check("fade start window", PlaybackFx.shouldStartFade(4000, 4, true, false, true)
                && !PlaybackFx.shouldStartFade(4001, 4, true, false, true)
                && !PlaybackFx.shouldStartFade(3000, 4, true, false, false));
        check("equal power", near(PlaybackFx.fadeOutFactor(0, 4000), 1, 0.001)
                && near(PlaybackFx.fadeInFactor(0, 4000), 0, 0.001)
                && near(PlaybackFx.fadeOutFactor(2000, 4000), 0.7071, 0.001)
                && near(PlaybackFx.fadeInFactor(4000, 4000), 1, 0.001));

        PlaybackFx.CrossfadeMachine m = new PlaybackFx.CrossfadeMachine();
        check("machine preload", m.beginPreload(1, 22L)
                && !m.beginPreload(2, 33L));
        check("machine ready guard", !m.onPreloadReady(2, 22L)
                && m.onPreloadReady(1, 22L));
        check("machine fade", m.beginFade(4000) && m.isFading());
        check("machine advance partial", !m.advanceFade(1000)
                && m.fadeElapsedMs == 1000);
        m.onPause();
        check("machine fade paused", m.state
                == PlaybackFx.CrossfadeMachine.FADING_PAUSED
                && !m.advanceFade(1000) && m.fadeElapsedMs == 1000);
        check("machine resume", m.onResume() && m.advanceFade(3000)
                && m.state == PlaybackFx.CrossfadeMachine.IDLE);

        PlaybackFx.CrossfadeMachine manual = new PlaybackFx.CrossfadeMachine();
        manual.beginPreload(1, 22L);
        manual.onPreloadReady(1, 22L);
        manual.onManualAction();
        check("machine manual cancel", manual.state
                == PlaybackFx.CrossfadeMachine.IDLE && !manual.beginFade(1000));

        PlaybackFx.CrossfadeMachine paused = new PlaybackFx.CrossfadeMachine();
        paused.beginPreload(1, 22L);
        paused.onPause();
        check("machine pause cancels preload", paused.state
                == PlaybackFx.CrossfadeMachine.IDLE);

        PlaybackFx.CrossfadeMachine online = new PlaybackFx.CrossfadeMachine();
        online.beginPreload(1, 22L);
        check("machine online retry once", online.onPreloadFailed()
                && online.state == PlaybackFx.CrossfadeMachine.PRELOADING
                && !online.onPreloadFailed()
                && online.state == PlaybackFx.CrossfadeMachine.FAILED
                && !online.beginPreload(1, 22L));
        online.reset();
        check("machine reset after fail", online.beginPreload(1, 22L));

        PlaybackFx.CrossfadeMachine ended = new PlaybackFx.CrossfadeMachine();
        ended.beginPreload(1, 22L);
        ended.onPreloadReady(1, 22L);
        ended.beginFade(8000);
        check("machine outgoing ended finishes", ended.onOutgoingEnded()
                && ended.state == PlaybackFx.CrossfadeMachine.IDLE);

        PlaybackFx.ReplayGain id3 = PlaybackFx.parseReplayGain(
                id3Txxx("REPLAYGAIN_TRACK_GAIN", "-6.50 dB", 3));
        check("rg id3 utf8", id3.present && near(id3.gainDb, -6.5, 0.001));
        PlaybackFx.ReplayGain id3u16 = PlaybackFx.parseReplayGain(
                id3Txxx("REPLAYGAIN_TRACK_GAIN", "+3.25 dB", 2));
        check("rg id3 utf16", id3u16.present && near(id3u16.gainDb, 3.25, 0.001));
        PlaybackFx.ReplayGain flac = PlaybackFx.parseReplayGain(flac(
                "TITLE=X", "REPLAYGAIN_TRACK_GAIN=-9.10 dB",
                "REPLAYGAIN_TRACK_PEAK=0.891250"));
        check("rg flac", flac.present && near(flac.gainDb, -9.1, 0.001)
                && near(flac.peak, 0.89125, 0.0001));
        PlaybackFx.ReplayGain ogg = PlaybackFx.parseReplayGain(
                ("OggS....REPLAYGAIN_TRACK_GAIN=-4.20 dB...."
                        + "REPLAYGAIN_TRACK_PEAK=0.500000....")
                        .getBytes(StandardCharsets.ISO_8859_1));
        check("rg ascii scan", ogg.present && near(ogg.gainDb, -4.2, 0.001)
                && near(ogg.peak, 0.5, 0.001));
        PlaybackFx.ReplayGain none = PlaybackFx.parseReplayGain(
                "plain audio bytes without tags at all......"
                        .getBytes(StandardCharsets.ISO_8859_1));
        check("rg absent", !none.present);
        check("rg gain down", near(
                PlaybackFx.gainLinear(true, true, -6.0206, 0), 0.5, 0.01));
        check("rg gain peak limited", near(
                PlaybackFx.gainLinear(true, true, 12, 0.9), 0.98 / 0.9, 0.01));
        check("rg gain no peak cap", near(
                PlaybackFx.gainLinear(true, true, 12, 0), 1.4142, 0.01));
        check("rg gain absent unity",
                PlaybackFx.gainLinear(true, false, -9, 0.5) == 1f
                        && PlaybackFx.gainLinear(false, true, -9, 0.5) == 1f);
        System.out.println("PlaybackFxTest failed=" + failed);
        if (failed > 0) System.exit(1);
    }
}
