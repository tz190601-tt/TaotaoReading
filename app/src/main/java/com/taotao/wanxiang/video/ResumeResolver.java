package com.taotao.wanxiang.video;

import java.util.List;

public final class ResumeResolver {

    public static final long NEAR_END_MS = 30000L;
    public static final double DURATION_RATIO_MIN = 0.8;
    public static final double DURATION_RATIO_MAX = 1.25;

    public static final class Snapshot {
        public final long positionMs;
        public final long durationMs;

        public Snapshot(long positionMs, long durationMs) {
            this.positionMs = positionMs;
            this.durationMs = durationMs;
        }
    }

    public static final class Decision {
        public final long positionMs;
        public final long referenceDurationMs;

        Decision(long positionMs, long referenceDurationMs) {
            this.positionMs = positionMs;
            this.referenceDurationMs = referenceDurationMs;
        }
    }

    private ResumeResolver() {
    }

    public static Decision resolve(List<EpisodeProgress> records, String siteKey,
                                   String vodId, String episodeName, String lineName,
                                   Snapshot faultSnapshot) {
        if (faultSnapshot != null && faultSnapshot.positionMs > 0) {
            return new Decision(faultSnapshot.positionMs,
                    Math.max(0, faultSnapshot.durationMs));
        }
        if (records == null || records.isEmpty()) {
            return new Decision(0, 0);
        }
        EpisodeProgress best = null;
        for (EpisodeProgress p : records) {
            if (p == null || !qualifies(p, siteKey, vodId, episodeName)) {
                continue;
            }
            if (best == null || newer(p, best, lineName)) {
                best = p;
            }
        }
        if (best == null) {
            return new Decision(0, 0);
        }
        return new Decision(best.positionMs, Math.max(0, best.durationMs));
    }

    private static boolean qualifies(EpisodeProgress p, String siteKey, String vodId,
                                     String episodeName) {
        if (!equals(p.siteKey, siteKey) || !equals(p.vodId, vodId)) {
            return false;
        }
        if (p.watched || p.positionMs <= 0) {
            return false;
        }
        if (p.durationMs > 0 && p.positionMs >= p.durationMs - NEAR_END_MS) {
            return false;
        }
        return EpisodeMatcher.sameIdentity(p.episodeName, episodeName);
    }

    private static boolean newer(EpisodeProgress candidate, EpisodeProgress best,
                                 String lineName) {
        if (candidate.updateTime != best.updateTime) {
            return candidate.updateTime > best.updateTime;
        }
        boolean candidateSameLine = equals(candidate.lineName, lineName);
        boolean bestSameLine = equals(best.lineName, lineName);
        if (candidateSameLine != bestSameLine) {
            return candidateSameLine;
        }
        return candidate.positionMs > best.positionMs;
    }

    public static boolean acceptsDuration(Decision decision, long actualDurationMs) {
        if (decision == null || decision.positionMs <= 0) {
            return false;
        }
        if (actualDurationMs <= 0) {
            return true;
        }
        if (decision.positionMs >= actualDurationMs - 3000) {
            return false;
        }
        if (decision.referenceDurationMs <= 0) {
            return true;
        }
        double ratio = (double) actualDurationMs / decision.referenceDurationMs;
        return ratio >= DURATION_RATIO_MIN && ratio <= DURATION_RATIO_MAX;
    }

    private static boolean equals(String a, String b) {
        return (a == null ? "" : a).equals(b == null ? "" : b);
    }
}
