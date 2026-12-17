package com.taotao.wanxiang.source;

public final class OnlineChapterFallback {

    public enum Outcome {
        KEEP_MAIN,
        USE_BACKUP
    }

    private OnlineChapterFallback() {
    }

    public static boolean shouldAttempt(boolean enabled, String mainRaw) {
        return enabled && ChapterQuality.isHeavilyPolluted(mainRaw);
    }

    public static Outcome decide(boolean enabled, String mainRaw, String backupRaw) {
        if (!shouldAttempt(enabled, mainRaw)) {
            return Outcome.KEEP_MAIN;
        }
        if (backupRaw == null || backupRaw.isEmpty()) {
            return Outcome.KEEP_MAIN;
        }
        return ChapterQuality.score(backupRaw) < ChapterQuality.score(mainRaw)
                ? Outcome.USE_BACKUP
                : Outcome.KEEP_MAIN;
    }
}
