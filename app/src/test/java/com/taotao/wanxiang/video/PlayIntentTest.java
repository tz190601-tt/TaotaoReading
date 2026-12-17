package com.taotao.wanxiang.video;

public class PlayIntentTest {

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
        check("default plays", s.shouldPlay());

        s.setPagePlayable(false);
        check("background blocks play", !s.shouldPlay());
        check("intent kept in background", s.userIntent());
        s.setPagePlayable(true);
        check("foreground resumes intent", s.shouldPlay());

        s.setUserIntent(false);
        check("manual pause blocks", !s.shouldPlay());
        s.setPagePlayable(false);
        s.setPagePlayable(true);
        check("pause survives background roundtrip", !s.shouldPlay());

        s.setUserIntent(true);
        s.setPagePlayable(false);
        check("probe finishing in background stays silent", !s.shouldPlay());
        s.setPagePlayable(true);
        check("return foreground plays", s.shouldPlay());

        PlaybackSession pip = new PlaybackSession();
        pip.setPagePlayable(true);
        check("pip playing continues", pip.shouldPlay());
        pip.setUserIntent(false);
        check("pip paused stays paused", !pip.shouldPlay());
        pip.setPagePlayable(true);
        check("pip exit keeps pause", !pip.shouldPlay());

        PlaybackSession retry = new PlaybackSession();
        retry.setUserIntent(false);
        check("retry after pause no autoplay", !retry.shouldPlay());
        retry.setUserIntent(true);
        check("explicit play resumes", retry.shouldPlay());

        System.out.println("PlayIntentTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
