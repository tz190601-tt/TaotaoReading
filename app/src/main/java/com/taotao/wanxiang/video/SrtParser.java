package com.taotao.wanxiang.video;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SrtParser {

    public static final class Cue {
        public final long startMs;
        public final long endMs;
        public final String text;

        public Cue(long startMs, long endMs, String text) {
            this.startMs = startMs;
            this.endMs = endMs;
            this.text = text;
        }
    }

    private static final Pattern TIME_LINE = Pattern.compile(
            "(\\d{1,3}):(\\d{1,2})(?::(\\d{1,2}))?[,.](\\d{1,3})\\s*-->\\s*"
                    + "(\\d{1,3}):(\\d{1,2})(?::(\\d{1,2}))?[,.](\\d{1,3})");
    private static final Pattern TAG = Pattern.compile("<[^>]*>|\\{\\\\[^}]*\\}");

    private SrtParser() {
    }

    public static List<Cue> parse(String content) {
        List<Cue> cues = new ArrayList<>();
        if (content == null || content.isEmpty()) {
            return cues;
        }
        String text = content;
        if (text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        int i = 0;
        while (i < lines.length && cues.size() < 10000) {
            Matcher matcher = TIME_LINE.matcher(lines[i].trim());
            if (!matcher.find()) {
                i++;
                continue;
            }
            long start = toMs(matcher.group(1), matcher.group(2), matcher.group(3),
                    matcher.group(4));
            long end = toMs(matcher.group(5), matcher.group(6), matcher.group(7),
                    matcher.group(8));
            i++;
            StringBuilder body = new StringBuilder();
            while (i < lines.length && !lines[i].trim().isEmpty()
                    && !TIME_LINE.matcher(lines[i].trim()).find()) {
                String cleaned = TAG.matcher(lines[i].trim()).replaceAll("").trim();
                if (!cleaned.isEmpty() && body.length() < 1000) {
                    if (body.length() > 0) {
                        body.append('\n');
                    }
                    int room = 1000 - body.length();
                    body.append(cleaned.length() > room
                            ? cleaned.substring(0, room) : cleaned);
                }
                i++;
            }
            if (start >= 0 && body.length() > 0) {
                if (end <= start) {
                    end = start + 2000L;
                }
                cues.add(new Cue(start, end, body.toString()));
            }
        }
        Collections.sort(cues, (a, b) -> Long.compare(a.startMs, b.startMs));
        return cues;
    }

    private static long toMs(String first, String second, String third, String fraction) {
        try {
            long a = Long.parseLong(first);
            long b = Long.parseLong(second);
            long seconds;
            long minutes;
            long hours;
            if (third == null) {
                hours = 0;
                minutes = a;
                seconds = b;
            } else {
                hours = a;
                minutes = b;
                seconds = Long.parseLong(third);
            }
            if (minutes > 599 || seconds > 59
                    || (third != null && minutes > 59)) {
                return -1L;
            }
            String frac = fraction;
            while (frac.length() < 3) {
                frac += "0";
            }
            long ms = Long.parseLong(frac.substring(0, 3));
            return ((hours * 60 + minutes) * 60 + seconds) * 1000L + ms;
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    public static String cueTextAt(List<Cue> cues, long positionMs, long offsetMs) {
        if (cues == null || cues.isEmpty()) {
            return "";
        }
        long target = positionMs + offsetMs;
        if (target < 0) {
            return "";
        }
        int lo = 0;
        int hi = cues.size() - 1;
        int candidate = -1;
        while (lo <= hi) {
            int mid = (lo + hi) / 2;
            if (cues.get(mid).startMs <= target) {
                candidate = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        if (candidate < 0) {
            return "";
        }
        for (int i = candidate; i >= 0 && i >= candidate - 64; i--) {
            Cue cue = cues.get(i);
            if (target >= cue.startMs && target < cue.endMs) {
                return cue.text;
            }
        }
        return "";
    }
}
