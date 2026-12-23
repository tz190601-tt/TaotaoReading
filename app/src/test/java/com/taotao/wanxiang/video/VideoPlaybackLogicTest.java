package com.taotao.wanxiang.video;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class VideoPlaybackLogicTest {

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

    private static EpisodeProgress record(String line, String ep, long pos,
                                          boolean watched) {
        EpisodeProgress p = new EpisodeProgress();
        p.lineName = line;
        p.episodeName = ep;
        p.positionMs = pos;
        p.watched = watched;
        return p;
    }

    public static void main(String[] args) {
        VideoPlaybackLogic.Countdown countdown = new VideoPlaybackLogic.Countdown();
        check("countdown starts", countdown.start(true, true, 5)
                && countdown.counting() && countdown.remainingSeconds() == 5);
        check("countdown ticks", countdown.tick()
                == VideoPlaybackLogic.Countdown.State.COUNTING
                && countdown.remainingSeconds() == 4);
        countdown.tick();
        countdown.tick();
        countdown.tick();
        check("countdown fires at zero", countdown.tick()
                == VideoPlaybackLogic.Countdown.State.FIRED
                && countdown.remainingSeconds() == 0);
        check("countdown fired stays", countdown.tick()
                == VideoPlaybackLogic.Countdown.State.FIRED);

        VideoPlaybackLogic.Countdown cancelled = new VideoPlaybackLogic.Countdown();
        cancelled.start(true, true, 5);
        cancelled.tick();
        cancelled.cancel();
        check("countdown cancel", cancelled.state()
                == VideoPlaybackLogic.Countdown.State.CANCELLED
                && cancelled.tick() == VideoPlaybackLogic.Countdown.State.CANCELLED);

        VideoPlaybackLogic.Countdown lastEpisode = new VideoPlaybackLogic.Countdown();
        check("last episode no countdown", !lastEpisode.start(true, false, 5)
                && !lastEpisode.counting());
        VideoPlaybackLogic.Countdown disabled = new VideoPlaybackLogic.Countdown();
        check("disabled no countdown", !disabled.start(false, true, 5)
                && !disabled.counting());
        check("zero seconds no countdown", !disabled.start(true, true, 0));

        Map<String, VideoPlaybackLogic.SkipMemory> map = new LinkedHashMap<>();
        map.put(VideoPlaybackLogic.showKey("siteA", "vod1"),
                new VideoPlaybackLogic.SkipMemory(90000, 60000));
        map.put(VideoPlaybackLogic.showKey("siteA", "vod2"),
                new VideoPlaybackLogic.SkipMemory(45000, 0));
        map.put(VideoPlaybackLogic.showKey("siteB", "vod1"),
                new VideoPlaybackLogic.SkipMemory(120000, 30000));
        String encoded = VideoPlaybackLogic.encodeSkipMemory(map);
        Map<String, VideoPlaybackLogic.SkipMemory> decoded =
                VideoPlaybackLogic.decodeSkipMemory(encoded);
        check("skip memory roundtrip", decoded.size() == 3
                && VideoPlaybackLogic.memoryFor(decoded, "siteA", "vod1").introMs == 90000
                && VideoPlaybackLogic.memoryFor(decoded, "siteA", "vod1").outroMs == 60000);
        check("skip memory per show isolation",
                VideoPlaybackLogic.memoryFor(decoded, "siteA", "vod2").introMs == 45000
                        && VideoPlaybackLogic.memoryFor(decoded, "siteB", "vod1").introMs == 120000
                        && VideoPlaybackLogic.memoryFor(decoded, "siteA", "vod3").introMs == 0
                        && VideoPlaybackLogic.memoryFor(decoded, "siteC", "vod1").introMs == 0);
        check("skip memory bad data tolerated",
                VideoPlaybackLogic.decodeSkipMemory("bad\n,,,\n@@,x,y").isEmpty()
                        && VideoPlaybackLogic.decodeSkipMemory(null).isEmpty()
                        && VideoPlaybackLogic.decodeSkipMemory("").isEmpty());
        check("skip memory clamps", new VideoPlaybackLogic.SkipMemory(9999999, -5).introMs
                == VideoPlaybackLogic.MAX_SKIP_MS
                && new VideoPlaybackLogic.SkipMemory(9999999, -5).outroMs == 0);

        long dur = 42 * 60000L;
        check("manual intro default", VideoPlaybackLogic.manualIntroTarget(0, dur, 0) == 90000);
        check("manual intro remembered",
                VideoPlaybackLogic.manualIntroTarget(10000, dur, 75000) == 75000);
        check("manual intro past remembered adds",
                VideoPlaybackLogic.manualIntroTarget(200000, dur, 75000) == 290000);
        check("learn intro from start", VideoPlaybackLogic.learnIntro(0, 90000) == 90000);
        check("learn intro rejects mid episode",
                VideoPlaybackLogic.learnIntro(600000, 690000) == 0);
        check("learn intro rejects backwards", VideoPlaybackLogic.learnIntro(90000, 90000) == 0);
        check("manual outro default",
                VideoPlaybackLogic.manualOutroTarget(dur, 0) == dur - 60000);
        check("manual outro remembered",
                VideoPlaybackLogic.manualOutroTarget(dur, 45000) == dur - 45000);
        check("manual outro short video",
                VideoPlaybackLogic.manualOutroTarget(90000, 60000) == 85000);
        check("manual outro unknown duration",
                VideoPlaybackLogic.manualOutroTarget(0, 60000) == -1);
        check("learn outro", VideoPlaybackLogic.learnOutro(dur, dur - 60000) == 60000
                && VideoPlaybackLogic.learnOutro(dur, dur) == 0);

        check("auto intro fires", VideoPlaybackLogic.autoIntroTarget(0, dur, 90000, false)
                == 90000);
        check("auto intro resume inside intro",
                VideoPlaybackLogic.autoIntroTarget(30000, dur, 90000, false) == 90000);
        check("auto intro resume past intro",
                VideoPlaybackLogic.autoIntroTarget(120000, dur, 90000, false) == -1);
        check("auto intro once only",
                VideoPlaybackLogic.autoIntroTarget(0, dur, 90000, true) == -1);
        check("auto intro no memory",
                VideoPlaybackLogic.autoIntroTarget(0, dur, 0, false) == -1);
        check("auto intro short video guarded",
                VideoPlaybackLogic.autoIntroTarget(0, 120000, 90000, false) == -1);

        long threshold = dur - 60000;
        check("auto outro crossing fires", VideoPlaybackLogic.autoOutroTarget(
                threshold - 1000, threshold, dur, 90000, 60000, false) == dur - 800);
        check("auto outro before threshold", VideoPlaybackLogic.autoOutroTarget(
                threshold - 2000, threshold - 1000, dur, 90000, 60000, false) == -1);
        check("auto outro resume inside outro no fire",
                VideoPlaybackLogic.autoOutroTarget(threshold + 5000, threshold + 6000,
                        dur, 90000, 60000, false) == -1);
        check("auto outro once only", VideoPlaybackLogic.autoOutroTarget(
                threshold - 1000, threshold, dur, 90000, 60000, true) == -1);
        check("auto outro no memory", VideoPlaybackLogic.autoOutroTarget(
                threshold - 1000, threshold, dur, 90000, 0, false) == -1);
        check("auto outro overlaps intro guarded", VideoPlaybackLogic.autoOutroTarget(
                100000, 200000, 300000, 90000, 180000, false) == -1);

        List<EpisodeProgress> records = new ArrayList<>();
        records.add(record("A线", "第8集", 25 * 60000L, false));
        records.add(record("B线", "第9集", 42 * 60000L, true));
        check("watch state in progress cross line",
                VideoPlaybackLogic.watchState(records, "第8集")
                        == VideoPlaybackLogic.WATCH_IN_PROGRESS);
        check("watch state watched cross line",
                VideoPlaybackLogic.watchState(records, "第9集")
                        == VideoPlaybackLogic.WATCH_WATCHED);
        check("watch state none",
                VideoPlaybackLogic.watchState(records, "第10集")
                        == VideoPlaybackLogic.WATCH_NONE
                        && VideoPlaybackLogic.watchState(null, "第8集")
                        == VideoPlaybackLogic.WATCH_NONE);
        records.add(record("C线", "第8集", 42 * 60000L, true));
        check("watch state watched wins",
                VideoPlaybackLogic.watchState(records, "第8集")
                        == VideoPlaybackLogic.WATCH_WATCHED);

        check("seek target rounding",
                VideoPlaybackLogic.seekTargetMs(2520000, 500) == 1260000
                        && VideoPlaybackLogic.seekTargetMs(1001, 500) == 501
                        && VideoPlaybackLogic.seekTargetMs(0, 500) == 0
                        && VideoPlaybackLogic.seekTargetMs(100000, 2000) == 100000);
        check("progress permille rounding",
                VideoPlaybackLogic.progressPermille(1260000, 2520000) == 500
                        && VideoPlaybackLogic.progressPermille(2520000, 2520000) == 1000
                        && VideoPlaybackLogic.progressPermille(0, 2520000) == 0
                        && VideoPlaybackLogic.progressPermille(100, 0) == 0);
        check("subtitle offset clamp",
                VideoPlaybackLogic.clampSubtitleOffset(999999) == 30000
                        && VideoPlaybackLogic.clampSubtitleOffset(-999999) == -30000
                        && VideoPlaybackLogic.clampSubtitleOffset(1500) == 1500);

        System.out.println("VideoPlaybackLogicTest passed=" + passed + " failed=" + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }
}
