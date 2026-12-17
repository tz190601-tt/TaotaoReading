package com.taotao.wanxiang.video;

public class MediaSessionGuardTest {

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

    public static void main(String[] args) {
        PlaybackSession s = new PlaybackSession();
        check("no media save blocked", !s.canSaveProgress());
        check("no media ended dropped",
                s.onEnded() == PlaybackSession.EndedDecision.DROP);
        check("no media error dropped",
                s.onError() == PlaybackSession.ErrorDecision.DROP);
        check("no media ready ignored", !s.onReady());

        int gen1 = s.requestSwitch();
        check("generation current", s.isCurrent(gen1));
        s.beginLoad(0, 0, "A线", "第1集");
        check("loaded before ready no save", !s.canSaveProgress());
        check("error before ready handled",
                s.onError() == PlaybackSession.ErrorDecision.HANDLE);
        check("ended before ready dropped",
                s.onEnded() == PlaybackSession.EndedDecision.DROP);
        check("ready accepted", s.onReady());
        check("ready allows save", s.canSaveProgress());
        check("loaded identity", s.loadedLine() == 0 && s.loadedEpisode() == 0
                && s.loadedLineName().equals("A线")
                && s.loadedEpisodeName().equals("第1集"));

        s.setResume(25000);
        check("resume consumed once", s.consumeResume() == 25000);
        check("resume cleared", s.consumeResume() == 0);

        int gen2 = s.requestSwitch();
        check("stale generation rejected", !s.isCurrent(gen1) && s.isCurrent(gen2));
        check("old ended dropped after switch",
                s.onEnded() == PlaybackSession.EndedDecision.DROP);
        check("old error dropped after switch",
                s.onError() == PlaybackSession.ErrorDecision.DROP);
        check("old ready ignored after switch", !s.onReady());
        check("no save during switch gap", !s.canSaveProgress());

        s.setResume(30000);
        s.requestSwitch();
        s.beginLoad(0, 2, "A线", "第3集");
        check("new ready accepted", s.onReady());
        check("stale resume not applied", s.consumeResume() == 0);

        check("ended advances once",
                s.onEnded() == PlaybackSession.EndedDecision.SAVE_AND_ADVANCE);
        check("second ended dropped",
                s.onEnded() == PlaybackSession.EndedDecision.DROP);

        PlaybackSession rapid = new PlaybackSession();
        rapid.requestSwitch();
        rapid.beginLoad(0, 1, "A线", "第2集");
        rapid.onReady();
        rapid.requestSwitch();
        rapid.requestSwitch();
        int lastGen = rapid.requestSwitch();
        check("rapid only last current", rapid.isCurrent(lastGen));
        check("rapid stale ended dropped",
                rapid.onEnded() == PlaybackSession.EndedDecision.DROP);
        rapid.beginLoad(0, 3, "A线", "第4集");
        check("rapid last loads", rapid.onReady() && rapid.loadedEpisode() == 3);
        check("rapid last ended advances",
                rapid.onEnded() == PlaybackSession.EndedDecision.SAVE_AND_ADVANCE);

        System.out.println("MediaSessionGuardTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
