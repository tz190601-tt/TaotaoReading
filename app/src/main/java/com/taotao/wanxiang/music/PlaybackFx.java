package com.taotao.wanxiang.music;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

public final class PlaybackFx {

    public static final String PREF_CROSSFADE_SEC = "music_fx_crossfade_sec";
    public static final String PREF_SPEED_X100 = "music_fx_speed_x100";
    public static final String PREF_PITCH_X100 = "music_fx_pitch_x100";
    public static final String PREF_RG_ENABLED = "music_fx_replaygain";
    public static final String PREF_EQ_ENABLED = "music_fx_eq_enabled";
    public static final String PREF_EQ_PRESET = "music_fx_eq_preset";
    public static final String PREF_EQ_BANDS = "music_fx_eq_bands";

    public static final int CROSSFADE_MAX_SEC = 8;
    public static final float RATE_MIN = 0.5f;
    public static final float RATE_MAX = 2.0f;

    private PlaybackFx() {}

    public static int clampCrossfadeSec(int sec) {
        return Math.max(0, Math.min(CROSSFADE_MAX_SEC, sec));
    }

    public static float clampRate(float rate) {
        if (Float.isNaN(rate) || rate <= 0f) return 1f;
        return Math.max(RATE_MIN, Math.min(RATE_MAX, rate));
    }

    public static float rateFromX100(int x100) {
        return clampRate(x100 / 100f);
    }

    public static final class ReplayGain {
        public boolean present;
        public double gainDb;
        public double peak;
    }

    public static float gainLinear(boolean enabled, boolean present,
                                   double gainDb, double peak) {
        if (!enabled || !present || Double.isNaN(gainDb)) return 1f;
        double db = Math.max(-24.0, Math.min(24.0, gainDb));
        double linear = Math.pow(10.0, db / 20.0);
        if (peak > 0.0 && !Double.isNaN(peak)) {
            linear = Math.min(linear, 0.98 / peak);
        } else {
            linear = Math.min(linear, 1.4142);
        }
        return (float) Math.max(0.05, Math.min(2.0, linear));
    }

    public static ReplayGain parseReplayGain(byte[] head) {
        ReplayGain out = new ReplayGain();
        if (head == null || head.length < 16) return out;
        parseId3(head, out);
        if (!out.present) parseFlac(head, out);
        if (!out.present) scanAscii(head, out);
        if (out.present && (Double.isNaN(out.gainDb)
                || out.gainDb < -60.0 || out.gainDb > 60.0)) {
            out.present = false;
            out.gainDb = 0;
            out.peak = 0;
        }
        if (out.peak < 0.0 || out.peak > 4.0 || Double.isNaN(out.peak)) {
            out.peak = 0;
        }
        return out;
    }

    private static void accept(ReplayGain out, String key, String value) {
        if (key == null || value == null) return;
        String k = key.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        String v = value.trim();
        try {
            if (k.equals("REPLAYGAIN_TRACK_GAIN")) {
                out.gainDb = parseDb(v);
                out.present = true;
            } else if (k.equals("REPLAYGAIN_ALBUM_GAIN") && !out.present) {
                out.gainDb = parseDb(v);
                out.present = true;
            } else if (k.equals("REPLAYGAIN_TRACK_PEAK")) {
                out.peak = Double.parseDouble(v);
            } else if (k.equals("REPLAYGAIN_ALBUM_PEAK") && out.peak == 0) {
                out.peak = Double.parseDouble(v);
            }
        } catch (Exception ignored) {
        }
    }

    private static double parseDb(String v) {
        String s = v.trim().toLowerCase(Locale.ROOT);
        if (s.endsWith("db")) s = s.substring(0, s.length() - 2).trim();
        return Double.parseDouble(s);
    }

    private static void parseId3(byte[] b, ReplayGain out) {
        if (b.length < 10 || b[0] != 'I' || b[1] != 'D' || b[2] != '3') return;
        int major = b[3] & 0xFF;
        int tagSize = ((b[6] & 0x7F) << 21) | ((b[7] & 0x7F) << 14)
                | ((b[8] & 0x7F) << 7) | (b[9] & 0x7F);
        int end = Math.min(b.length, 10 + tagSize);
        int pos = 10;
        if ((b[5] & 0x40) != 0 && major >= 3 && pos + 4 <= end) {
            int ext = major == 4
                    ? ((b[pos] & 0x7F) << 21) | ((b[pos + 1] & 0x7F) << 14)
                            | ((b[pos + 2] & 0x7F) << 7) | (b[pos + 3] & 0x7F)
                    : ((b[pos] & 0xFF) << 24) | ((b[pos + 1] & 0xFF) << 16)
                            | ((b[pos + 2] & 0xFF) << 8) | (b[pos + 3] & 0xFF);
            long extEnd = (long) pos + (major == 4 ? ext : (long) ext + 4);
            if (ext < 0 || extEnd > end) return;
            pos = (int) extEnd;
        }
        while (pos + 10 <= end) {
            String id = new String(b, pos, 4, StandardCharsets.ISO_8859_1);
            if (id.charAt(0) == 0) break;
            long frameSize;
            if (major == 4) {
                frameSize = ((long) (b[pos + 4] & 0x7F) << 21)
                        | ((b[pos + 5] & 0x7F) << 14)
                        | ((b[pos + 6] & 0x7F) << 7) | (b[pos + 7] & 0x7F);
            } else if (major == 3) {
                frameSize = ((long) (b[pos + 4] & 0xFF) << 24)
                        | ((b[pos + 5] & 0xFF) << 16)
                        | ((b[pos + 6] & 0xFF) << 8) | (b[pos + 7] & 0xFF);
            } else {
                return;
            }
            int bodyStart = pos + 10;
            int bodyEnd = (int) Math.min(end, bodyStart + frameSize);
            if (frameSize < 0 || bodyEnd < bodyStart) break;
            if (id.equals("TXXX") && bodyEnd > bodyStart + 1) {
                parseTxxx(b, bodyStart, bodyEnd, out);
            }
            if (frameSize == 0) break;
            long nextPos = (long) bodyStart + frameSize;
            if (nextPos > end) break;
            pos = (int) nextPos;
        }
    }

    private static void parseTxxx(byte[] b, int start, int end, ReplayGain out) {
        int encoding = b[start] & 0xFF;
        int textStart = start + 1;
        int sep = -1;
        int sepLen = 1;
        if (encoding == 1 || encoding == 2) {
            sepLen = 2;
            for (int i = textStart; i + 1 < end; i += 2) {
                if (b[i] == 0 && b[i + 1] == 0) {
                    sep = i;
                    break;
                }
            }
        } else {
            for (int i = textStart; i < end; i++) {
                if (b[i] == 0) {
                    sep = i;
                    break;
                }
            }
        }
        if (sep < 0) return;
        String key = decodeId3Text(b, textStart, sep - textStart, encoding);
        int valueStart = sep + sepLen;
        String value = decodeId3Text(b, valueStart, end - valueStart, encoding);
        accept(out, key, value);
    }

    private static String decodeId3Text(byte[] b, int off, int len, int encoding) {
        if (len <= 0) return "";
        try {
            if (encoding == 1) {
                return new String(b, off, len, "UTF-16").replace("\u0000", "").trim();
            }
            if (encoding == 2) {
                return new String(b, off, len, "UTF-16BE").replace("\u0000", "").trim();
            }
            if (encoding == 3) {
                return new String(b, off, len, StandardCharsets.UTF_8)
                        .replace("\u0000", "").trim();
            }
            return new String(b, off, len, StandardCharsets.ISO_8859_1)
                    .replace("\u0000", "").trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static void parseFlac(byte[] b, ReplayGain out) {
        if (b.length < 8 || b[0] != 'f' || b[1] != 'L' || b[2] != 'a' || b[3] != 'C') {
            return;
        }
        int pos = 4;
        while (pos + 4 <= b.length) {
            int type = b[pos] & 0x7F;
            boolean last = (b[pos] & 0x80) != 0;
            int len = ((b[pos + 1] & 0xFF) << 16) | ((b[pos + 2] & 0xFF) << 8)
                    | (b[pos + 3] & 0xFF);
            int body = pos + 4;
            int bodyEnd = Math.min(b.length, body + len);
            if (type == 4) {
                parseVorbisComment(b, body, bodyEnd, out);
                return;
            }
            if (last || len < 0) return;
            pos = body + len;
        }
    }

    private static void parseVorbisComment(byte[] b, int start, int end,
                                           ReplayGain out) {
        int pos = start;
        if (pos + 4 > end) return;
        long vendorLen = le32(b, pos);
        long afterVendor = (long) pos + 4 + vendorLen;
        if (afterVendor < 0 || afterVendor + 4 > end) return;
        pos = (int) afterVendor;
        long count = le32(b, pos);
        pos += 4;
        for (long i = 0; i < count && i < 10000; i++) {
            if (pos + 4 > end) return;
            long len = le32(b, pos);
            pos += 4;
            if (len < 0 || len > 65536 || (long) pos + len > end) return;
            String entry = new String(b, pos, (int) len, StandardCharsets.UTF_8);
            int eq = entry.indexOf('=');
            if (eq > 0) accept(out, entry.substring(0, eq), entry.substring(eq + 1));
            pos += (int) len;
        }
    }

    private static long le32(byte[] b, int pos) {
        return (b[pos] & 0xFFL) | ((b[pos + 1] & 0xFFL) << 8)
                | ((b[pos + 2] & 0xFFL) << 16) | ((b[pos + 3] & 0xFFL) << 24);
    }

    private static void scanAscii(byte[] b, ReplayGain out) {
        String text = new String(b, StandardCharsets.ISO_8859_1)
                .toUpperCase(Locale.ROOT);
        scanKey(text, "REPLAYGAIN_TRACK_GAIN", out);
        scanKey(text, "REPLAYGAIN_TRACK_PEAK", out);
        if (!out.present) {
            scanKey(text, "REPLAYGAIN_ALBUM_GAIN", out);
            if (out.peak == 0) scanKey(text, "REPLAYGAIN_ALBUM_PEAK", out);
        }
    }

    private static void scanKey(String upperText, String key, ReplayGain out) {
        int at = upperText.indexOf(key);
        if (at < 0) return;
        int pos = at + key.length();
        int limit = Math.min(upperText.length(), pos + 40);
        while (pos < limit) {
            char c = upperText.charAt(pos);
            if (c == '=' || c == ':' || c == ' ' || c == '\t'
                    || c == '\u0000' || c == '"' || c == '\'') {
                pos++;
            } else {
                break;
            }
        }
        int start = pos;
        if (pos < limit && (upperText.charAt(pos) == '-'
                || upperText.charAt(pos) == '+')) pos++;
        boolean digit = false;
        boolean dot = false;
        while (pos < limit) {
            char c = upperText.charAt(pos);
            if (Character.isDigit(c)) {
                digit = true;
                pos++;
            } else if (c == '.' && !dot) {
                dot = true;
                pos++;
            } else {
                break;
            }
        }
        if (!digit) return;
        String value = upperText.substring(start, pos);
        accept(out, key, value);
    }

    public static boolean canCrossfade(int mode, int crossfadeSec,
                                       boolean sleepAtTrackEnd,
                                       int nextIndex, int currentIndex) {
        if (clampCrossfadeSec(crossfadeSec) <= 0) return false;
        if (sleepAtTrackEnd) return false;
        if (mode == MusicLogic.MODE_SHUFFLE
                || mode == MusicLogic.MODE_LOOP_ONE) return false;
        return nextIndex >= 0 && nextIndex != currentIndex;
    }

    public static boolean shouldPreload(long remainingMs, int crossfadeSec,
                                        boolean playing, boolean userPaused) {
        if (!playing || userPaused) return false;
        int sec = clampCrossfadeSec(crossfadeSec);
        if (sec <= 0 || remainingMs < 0) return false;
        return remainingMs <= (sec + 25L) * 1000L;
    }

    public static boolean shouldStartFade(long remainingMs, int crossfadeSec,
                                          boolean playing, boolean userPaused,
                                          boolean nextReady) {
        if (!playing || userPaused || !nextReady) return false;
        int sec = clampCrossfadeSec(crossfadeSec);
        if (sec <= 0 || remainingMs < 0) return false;
        return remainingMs <= sec * 1000L;
    }

    public static float fadeOutFactor(long elapsedMs, long durationMs) {
        if (durationMs <= 0) return 0f;
        double t = Math.max(0.0, Math.min(1.0, (double) elapsedMs / durationMs));
        return (float) Math.cos(t * Math.PI / 2.0);
    }

    public static float fadeInFactor(long elapsedMs, long durationMs) {
        if (durationMs <= 0) return 1f;
        double t = Math.max(0.0, Math.min(1.0, (double) elapsedMs / durationMs));
        return (float) Math.sin(t * Math.PI / 2.0);
    }

    public static final class CrossfadeMachine {
        public static final int IDLE = 0;
        public static final int PRELOADING = 1;
        public static final int READY = 2;
        public static final int FADING = 3;
        public static final int FADING_PAUSED = 4;
        public static final int FAILED = 5;

        public int state = IDLE;
        public int targetIndex = -1;
        public long targetTrackId = -1;
        public int resolveRetries;
        public long fadeDurationMs;
        public long fadeElapsedMs;

        public boolean beginPreload(int index, long trackId) {
            if (state != IDLE) return false;
            state = PRELOADING;
            targetIndex = index;
            targetTrackId = trackId;
            resolveRetries = 0;
            fadeElapsedMs = 0;
            fadeDurationMs = 0;
            return true;
        }

        public boolean onPreloadReady(int index, long trackId) {
            if (state != PRELOADING || index != targetIndex
                    || trackId != targetTrackId) return false;
            state = READY;
            return true;
        }

        public boolean onPreloadFailed() {
            if (state != PRELOADING && state != READY) return false;
            if (resolveRetries < 1) {
                resolveRetries++;
                state = PRELOADING;
                return true;
            }
            state = FAILED;
            return false;
        }

        public boolean beginFade(long durationMs) {
            if (state != READY || durationMs <= 0) return false;
            state = FADING;
            fadeDurationMs = durationMs;
            fadeElapsedMs = 0;
            return true;
        }

        public boolean advanceFade(long deltaMs) {
            if (state != FADING) return false;
            fadeElapsedMs += Math.max(0, deltaMs);
            if (fadeElapsedMs >= fadeDurationMs) {
                reset();
                return true;
            }
            return false;
        }

        public void onPause() {
            if (state == FADING) {
                state = FADING_PAUSED;
            } else if (state == PRELOADING || state == READY) {
                reset();
            }
        }

        public boolean onResume() {
            if (state != FADING_PAUSED) return false;
            state = FADING;
            return true;
        }

        public void onManualAction() {
            reset();
        }

        public void onIncomingError() {
            reset();
        }

        public boolean onOutgoingEnded() {
            if (state == FADING || state == FADING_PAUSED) {
                reset();
                return true;
            }
            return false;
        }

        public boolean isFading() {
            return state == FADING || state == FADING_PAUSED;
        }

        public boolean isBusy() {
            return state == PRELOADING || state == READY || isFading();
        }

        public void reset() {
            state = IDLE;
            targetIndex = -1;
            targetTrackId = -1;
            resolveRetries = 0;
            fadeDurationMs = 0;
            fadeElapsedMs = 0;
        }
    }
}
