package com.taotao.wanxiang.video;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

public final class VideoPlaybackLogic {

    public static final int COUNTDOWN_SECONDS = 5;
    public static final long MAX_SKIP_MS = 600000L;
    public static final long MIN_REMAINING_AFTER_SKIP_MS = 60000L;
    public static final long DEFAULT_INTRO_MS = 90000L;
    public static final long DEFAULT_OUTRO_MS = 60000L;
    public static final long MAX_SUBTITLE_OFFSET_MS = 30000L;

    private VideoPlaybackLogic() {
    }

    public static final class Countdown {
        public enum State {
            IDLE, COUNTING, CANCELLED, FIRED
        }

        private State state = State.IDLE;
        private int remainingSeconds;

        public boolean start(boolean enabled, boolean hasNext, int seconds) {
            if (!enabled || !hasNext || seconds <= 0) {
                state = State.IDLE;
                remainingSeconds = 0;
                return false;
            }
            state = State.COUNTING;
            remainingSeconds = seconds;
            return true;
        }

        public State tick() {
            if (state != State.COUNTING) {
                return state;
            }
            remainingSeconds--;
            if (remainingSeconds <= 0) {
                remainingSeconds = 0;
                state = State.FIRED;
            }
            return state;
        }

        public void cancel() {
            if (state == State.COUNTING) {
                state = State.CANCELLED;
            }
            remainingSeconds = 0;
        }

        public void reset() {
            state = State.IDLE;
            remainingSeconds = 0;
        }

        public State state() {
            return state;
        }

        public int remainingSeconds() {
            return remainingSeconds;
        }

        public boolean counting() {
            return state == State.COUNTING;
        }
    }

    public static final class SkipMemory {
        public long introMs;
        public long outroMs;

        public SkipMemory(long introMs, long outroMs) {
            this.introMs = clampSkip(introMs);
            this.outroMs = clampSkip(outroMs);
        }
    }

    public static long clampSkip(long ms) {
        return Math.max(0L, Math.min(MAX_SKIP_MS, ms));
    }

    public static String showKey(String siteKey, String vodId) {
        return (siteKey == null ? "" : siteKey) + "\u0001"
                + (vodId == null ? "" : vodId);
    }

    public static final int MAX_SKIP_MEMORY_ENTRIES = 200;

    public static String encodeSkipMemory(Map<String, SkipMemory> map) {
        StringBuilder out = new StringBuilder();
        if (map == null) {
            return "";
        }
        int skip = Math.max(0, map.size() - MAX_SKIP_MEMORY_ENTRIES);
        int seen = 0;
        for (Map.Entry<String, SkipMemory> e : map.entrySet()) {
            if (seen++ < skip) {
                continue;
            }
            if (e.getKey() == null || e.getValue() == null) {
                continue;
            }
            long intro = clampSkip(e.getValue().introMs);
            long outro = clampSkip(e.getValue().outroMs);
            if (intro <= 0 && outro <= 0) {
                continue;
            }
            if (out.length() > 0) {
                out.append('\n');
            }
            out.append(Base64.getUrlEncoder().withoutPadding().encodeToString(
                    e.getKey().getBytes(StandardCharsets.UTF_8)));
            out.append(',').append(intro).append(',').append(outro);
        }
        return out.toString();
    }

    public static Map<String, SkipMemory> decodeSkipMemory(String encoded) {
        Map<String, SkipMemory> out = new LinkedHashMap<>();
        if (encoded == null || encoded.isEmpty()) {
            return out;
        }
        for (String line : encoded.split("\n")) {
            if (out.size() >= MAX_SKIP_MEMORY_ENTRIES) {
                break;
            }
            String[] parts = line.trim().split(",");
            if (parts.length != 3) {
                continue;
            }
            try {
                String key = new String(Base64.getUrlDecoder().decode(parts[0]),
                        StandardCharsets.UTF_8);
                long intro = clampSkip(Long.parseLong(parts[1].trim()));
                long outro = clampSkip(Long.parseLong(parts[2].trim()));
                if (!key.isEmpty() && (intro > 0 || outro > 0)) {
                    out.put(key, new SkipMemory(intro, outro));
                }
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    public static SkipMemory memoryFor(Map<String, SkipMemory> map, String siteKey,
                                       String vodId) {
        if (map == null) {
            return new SkipMemory(0, 0);
        }
        SkipMemory found = map.get(showKey(siteKey, vodId));
        return found == null ? new SkipMemory(0, 0) : found;
    }

    public static long manualIntroTarget(long positionMs, long durationMs,
                                         long rememberedIntroMs) {
        long pos = Math.max(0L, positionMs);
        long target;
        if (rememberedIntroMs > pos && rememberedIntroMs <= MAX_SKIP_MS) {
            target = rememberedIntroMs;
        } else {
            target = pos < 120000L ? DEFAULT_INTRO_MS : pos + DEFAULT_INTRO_MS;
        }
        if (durationMs > 0) {
            target = Math.min(target, Math.max(0L, durationMs - 3000L));
        }
        return Math.max(pos, target);
    }

    public static long learnIntro(long positionMs, long targetMs) {
        if (positionMs < 0 || positionMs > 180000L) {
            return 0L;
        }
        if (targetMs <= positionMs || targetMs > MAX_SKIP_MS) {
            return 0L;
        }
        return targetMs;
    }

    public static long manualOutroTarget(long durationMs, long rememberedOutroMs) {
        if (durationMs <= 0) {
            return -1L;
        }
        long outro = rememberedOutroMs > 0 && rememberedOutroMs <= MAX_SKIP_MS
                ? rememberedOutroMs : DEFAULT_OUTRO_MS;
        if (durationMs <= outro + MIN_REMAINING_AFTER_SKIP_MS) {
            return Math.max(0L, durationMs - 5000L);
        }
        return durationMs - outro;
    }

    public static long learnOutro(long durationMs, long targetMs) {
        if (durationMs <= 0 || targetMs < 0 || targetMs >= durationMs) {
            return 0L;
        }
        long outro = durationMs - targetMs;
        return outro > MAX_SKIP_MS ? 0L : outro;
    }

    public static long autoIntroTarget(long positionMs, long durationMs,
                                       long rememberedIntroMs, boolean alreadyDone) {
        if (alreadyDone || rememberedIntroMs <= 0 || rememberedIntroMs > MAX_SKIP_MS) {
            return -1L;
        }
        if (positionMs < 0 || positionMs >= rememberedIntroMs) {
            return -1L;
        }
        if (durationMs > 0
                && durationMs < rememberedIntroMs + MIN_REMAINING_AFTER_SKIP_MS) {
            return -1L;
        }
        return rememberedIntroMs;
    }

    public static long autoOutroTarget(long previousPositionMs, long positionMs,
                                       long durationMs, long rememberedIntroMs,
                                       long rememberedOutroMs, boolean alreadyDone) {
        if (alreadyDone || rememberedOutroMs <= 0 || rememberedOutroMs > MAX_SKIP_MS) {
            return -1L;
        }
        if (durationMs <= 0 || positionMs < 0) {
            return -1L;
        }
        long threshold = durationMs - rememberedOutroMs;
        if (threshold <= Math.max(0L, rememberedIntroMs)
                + MIN_REMAINING_AFTER_SKIP_MS) {
            return -1L;
        }
        if (previousPositionMs < 0 || previousPositionMs >= threshold
                || positionMs < threshold) {
            return -1L;
        }
        return Math.max(0L, durationMs - 800L);
    }

    public static final int WATCH_NONE = 0;
    public static final int WATCH_IN_PROGRESS = 1;
    public static final int WATCH_WATCHED = 2;

    public static int watchState(Collection<EpisodeProgress> records,
                                 String episodeName) {
        int state = WATCH_NONE;
        if (records == null) {
            return state;
        }
        for (EpisodeProgress p : records) {
            if (p == null || !EpisodeMatcher.sameIdentity(p.episodeName, episodeName)) {
                continue;
            }
            if (p.watched) {
                return WATCH_WATCHED;
            }
            if (p.positionMs > 0) {
                state = WATCH_IN_PROGRESS;
            }
        }
        return state;
    }

    public static long seekTargetMs(long durationMs, int permille) {
        if (durationMs <= 0) {
            return 0L;
        }
        int clamped = Math.max(0, Math.min(1000, permille));
        return Math.round(durationMs * (clamped / 1000.0));
    }

    public static int progressPermille(long positionMs, long durationMs) {
        if (durationMs <= 0 || positionMs <= 0) {
            return 0;
        }
        long value = Math.round(1000.0 * Math.min(positionMs, durationMs)
                / durationMs);
        return (int) Math.max(0L, Math.min(1000L, value));
    }

    public static final int[] QUALITY_HEIGHTS = {0, 1080, 720, 480, 360};

    public static int sanitizeSpeedIndex(int index, int count) {
        if (count <= 0) return 0;
        return index < 0 || index >= count ? Math.min(2, count - 1) : index;
    }

    public static int sanitizeQualityHeight(int height) {
        for (int h : QUALITY_HEIGHTS) {
            if (h == height) return h;
        }
        return 0;
    }

    public static int nextQualityHeight(int height) {
        int cur = sanitizeQualityHeight(height);
        for (int i = 0; i < QUALITY_HEIGHTS.length; i++) {
            if (QUALITY_HEIGHTS[i] == cur) {
                return QUALITY_HEIGHTS[(i + 1) % QUALITY_HEIGHTS.length];
            }
        }
        return 0;
    }

    public static String qualityLabel(int height) {
        return height <= 0 ? "自动" : height + "p";
    }

    public static long clampSubtitleOffset(long offsetMs) {
        return Math.max(-MAX_SUBTITLE_OFFSET_MS,
                Math.min(MAX_SUBTITLE_OFFSET_MS, offsetMs));
    }

    public static final int MAX_SUBTITLE_OFFSET_ENTRIES = 200;

    public static String encodeSubtitleOffsets(Map<String, Long> map) {
        StringBuilder out = new StringBuilder();
        if (map == null) {
            return "";
        }
        int skip = Math.max(0, map.size() - MAX_SUBTITLE_OFFSET_ENTRIES);
        int seen = 0;
        for (Map.Entry<String, Long> e : map.entrySet()) {
            if (seen++ < skip) {
                continue;
            }
            if (e.getKey() == null || e.getKey().isEmpty()
                    || e.getValue() == null) {
                continue;
            }
            if (out.length() > 0) {
                out.append('\n');
            }
            out.append(Base64.getUrlEncoder().withoutPadding().encodeToString(
                    e.getKey().getBytes(StandardCharsets.UTF_8)));
            out.append(',').append(clampSubtitleOffset(e.getValue()));
        }
        return out.toString();
    }

    public static Map<String, Long> decodeSubtitleOffsets(String encoded) {
        Map<String, Long> out = new LinkedHashMap<>();
        if (encoded == null || encoded.isEmpty()) {
            return out;
        }
        for (String line : encoded.split("\n")) {
            if (out.size() >= MAX_SUBTITLE_OFFSET_ENTRIES) {
                break;
            }
            String[] parts = line.trim().split(",");
            if (parts.length != 2) {
                continue;
            }
            try {
                String key = new String(Base64.getUrlDecoder().decode(parts[0]),
                        StandardCharsets.UTF_8);
                if (!key.isEmpty()) {
                    out.put(key, clampSubtitleOffset(
                            Long.parseLong(parts[1].trim())));
                }
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    public static long subtitleOffsetFor(Map<String, Long> map, String siteKey,
                                         String vodId, long fallbackMs) {
        if (map != null) {
            Long found = map.get(showKey(siteKey, vodId));
            if (found != null) {
                return clampSubtitleOffset(found);
            }
        }
        return clampSubtitleOffset(fallbackMs);
    }

    public static boolean outroDoneAfterUserSeek(long targetMs, long durationMs,
                                                 long rememberedOutroMs,
                                                 boolean alreadyDone) {
        if (rememberedOutroMs <= 0 || rememberedOutroMs > MAX_SKIP_MS
                || durationMs <= 0 || targetMs < 0) {
            return alreadyDone;
        }
        long threshold = durationMs - rememberedOutroMs;
        if (threshold <= 0) {
            return alreadyDone;
        }
        return targetMs >= threshold;
    }
}
