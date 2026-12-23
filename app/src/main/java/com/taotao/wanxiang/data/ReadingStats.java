package com.taotao.wanxiang.data;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

public final class ReadingStats {

    public static final int TYPE_TEXT = 0;
    public static final int TYPE_COMIC = 1;
    public static final int TYPE_TTS = 2;

    public static final String PREF_GOAL_MINUTES = "reading_goal_minutes";
    public static final String PREF_RECORD_ENABLED = "reading_record_enabled";
    public static final int DEFAULT_GOAL_MINUTES = 30;
    public static final int[] GOAL_OPTIONS = {15, 30, 45, 60};

    public static final long STREAK_MIN_SECONDS = 60;
    public static final int HEATMAP_WEEKS = 15;

    private ReadingStats() {
    }

    public static final class Segment {
        public final String bookKey;
        public final String bookName;
        public final int type;
        public final long day;
        public final long seconds;

        public Segment(String bookKey, String bookName, int type, long day, long seconds) {
            this.bookKey = bookKey;
            this.bookName = bookName;
            this.type = type;
            this.day = day;
            this.seconds = seconds;
        }
    }

    public static final class BookTotal {
        public final String bookKey;
        public final String bookName;
        public final long seconds;

        public BookTotal(String bookKey, String bookName, long seconds) {
            this.bookKey = bookKey;
            this.bookName = bookName;
            this.seconds = seconds;
        }
    }

    public static final class Remainder {
        private long carryMs;

        public long credit(long chunkMs) {
            if (chunkMs <= 0) {
                return 0;
            }
            long total = carryMs + chunkMs;
            long seconds = total / 1000;
            carryMs = total - seconds * 1000;
            return seconds;
        }
    }

    public static boolean isReadingType(int type) {
        return type == TYPE_TEXT || type == TYPE_COMIC;
    }

    public static String bookKeyOf(long bookId) {
        return "id:" + bookId;
    }

    public static String formatDuration(long seconds) {
        long minutes = Math.max(0, seconds) / 60;
        if (minutes < 60) {
            return minutes + " 分钟";
        }
        long hours = minutes / 60;
        long rest = minutes % 60;
        if (rest == 0) {
            return hours + " 小时";
        }
        return hours + " 小时 " + rest + " 分";
    }

    public static long todayMinutes(long todaySeconds) {
        return Math.max(0, todaySeconds) / 60;
    }

    public static float goalRatio(long todaySeconds, int goalMinutes) {
        if (goalMinutes <= 0) {
            return 0f;
        }
        float ratio = (float) Math.max(0, todaySeconds) / (goalMinutes * 60f);
        if (ratio < 0f) {
            return 0f;
        }
        return Math.min(1f, ratio);
    }

    public static int heatLevel(long seconds) {
        if (seconds <= 0) {
            return 0;
        }
        if (seconds < 15 * 60) {
            return 1;
        }
        if (seconds < 30 * 60) {
            return 2;
        }
        if (seconds <= 60 * 60) {
            return 3;
        }
        return 4;
    }

    public static long epochDayFromCivil(int year, int month, int day) {
        int y = month <= 2 ? year - 1 : year;
        int era = Math.floorDiv(y, 400);
        int yoe = y - era * 400;
        int mp = Math.floorMod(month - 3, 12);
        int doy = (153 * mp + 2) / 5 + day - 1;
        int doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
        return era * 146097L + doe - 719468L;
    }

    public static long epochDayOfMillis(long millis, TimeZone tz) {
        Calendar cal = Calendar.getInstance(tz);
        cal.setTimeInMillis(millis);
        return epochDayFromCivil(cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH));
    }

    public static List<long[]> splitByDayMillis(long startMs, long endMs, TimeZone tz) {
        List<long[]> out = new ArrayList<>();
        if (endMs <= startMs) {
            return out;
        }
        long cursor = startMs;
        Calendar cal = Calendar.getInstance(tz);
        while (cursor < endMs) {
            cal.setTimeInMillis(cursor);
            long day = epochDayFromCivil(cal.get(Calendar.YEAR),
                    cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH));
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            cal.add(Calendar.DAY_OF_MONTH, 1);
            long segEnd = Math.min(endMs, cal.getTimeInMillis());
            if (segEnd > cursor) {
                out.add(new long[]{day, segEnd - cursor});
            }
            cursor = segEnd;
        }
        return out;
    }

    public static long mondayOf(long epochDay) {
        return epochDay - Math.floorMod(epochDay + 3, 7);
    }

    private static Map<Long, Long> readingSecondsByDay(List<Segment> segments) {
        Map<Long, Long> byDay = new HashMap<>();
        if (segments == null) {
            return byDay;
        }
        for (Segment s : segments) {
            if (s == null || !isReadingType(s.type) || s.seconds <= 0) {
                continue;
            }
            Long cur = byDay.get(s.day);
            byDay.put(s.day, (cur == null ? 0 : cur) + s.seconds);
        }
        return byDay;
    }

    public static long todaySeconds(List<Segment> segments, long today) {
        Long v = readingSecondsByDay(segments).get(today);
        return v == null ? 0 : v;
    }

    public static long weekSeconds(List<Segment> segments, long today) {
        long monday = mondayOf(today);
        long sum = 0;
        for (Map.Entry<Long, Long> e : readingSecondsByDay(segments).entrySet()) {
            if (e.getKey() >= monday && e.getKey() <= monday + 6) {
                sum += e.getValue();
            }
        }
        return sum;
    }

    public static long totalSeconds(List<Segment> segments) {
        long sum = 0;
        for (long v : readingSecondsByDay(segments).values()) {
            sum += v;
        }
        return sum;
    }

    public static int streakDays(List<Segment> segments, long today) {
        Map<Long, Long> byDay = readingSecondsByDay(segments);
        long cursor = today;
        Long todaySec = byDay.get(today);
        if (todaySec == null || todaySec < STREAK_MIN_SECONDS) {
            cursor = today - 1;
        }
        int streak = 0;
        while (true) {
            Long v = byDay.get(cursor);
            if (v == null || v < STREAK_MIN_SECONDS) {
                break;
            }
            streak++;
            cursor--;
        }
        return streak;
    }

    public static long heatmapStartDay(long today) {
        return mondayOf(today) - (HEATMAP_WEEKS - 1) * 7L;
    }

    public static long[] heatmapSeconds(List<Segment> segments, long today) {
        long[] cells = new long[HEATMAP_WEEKS * 7];
        long start = heatmapStartDay(today);
        Map<Long, Long> byDay = readingSecondsByDay(segments);
        for (int i = 0; i < cells.length; i++) {
            Long v = byDay.get(start + i);
            cells[i] = v == null ? 0 : v;
        }
        return cells;
    }

    public static List<BookTotal> weekTopBooks(List<Segment> segments, long today, int limit) {
        long monday = mondayOf(today);
        Map<String, Long> sums = new HashMap<>();
        Map<String, String> names = new HashMap<>();
        if (segments != null) {
            for (Segment s : segments) {
                if (s == null || !isReadingType(s.type) || s.seconds <= 0) {
                    continue;
                }
                if (s.day < monday || s.day > monday + 6) {
                    continue;
                }
                String key = s.bookKey == null ? "" : s.bookKey;
                Long cur = sums.get(key);
                sums.put(key, (cur == null ? 0 : cur) + s.seconds);
                if (s.bookName != null && !s.bookName.isEmpty()) {
                    names.put(key, s.bookName);
                }
            }
        }
        List<BookTotal> out = new ArrayList<>();
        for (Map.Entry<String, Long> e : sums.entrySet()) {
            String name = names.get(e.getKey());
            out.add(new BookTotal(e.getKey(), name == null ? "" : name, e.getValue()));
        }
        Collections.sort(out, (a, b) -> {
            int bySeconds = Long.compare(b.seconds, a.seconds);
            if (bySeconds != 0) {
                return bySeconds;
            }
            return a.bookName.compareTo(b.bookName);
        });
        if (limit > 0 && out.size() > limit) {
            return new ArrayList<>(out.subList(0, limit));
        }
        return out;
    }

    public static long lastWeekSeconds(List<Segment> segments, long today) {
        long monday = mondayOf(today) - 7;
        long sum = 0;
        for (Map.Entry<Long, Long> e : readingSecondsByDay(segments).entrySet()) {
            if (e.getKey() >= monday && e.getKey() <= monday + 6) {
                sum += e.getValue();
            }
        }
        return sum;
    }

    public static int weekDeltaPercent(long weekSeconds, long lastWeekSeconds) {
        if (lastWeekSeconds <= 0) {
            return weekSeconds > 0 ? Integer.MAX_VALUE : 0;
        }
        return (int) Math.round((weekSeconds - lastWeekSeconds) * 100.0 / lastWeekSeconds);
    }

    public static int activeDaysInWeek(List<Segment> segments, long today) {
        long monday = mondayOf(today);
        int days = 0;
        for (Map.Entry<Long, Long> e : readingSecondsByDay(segments).entrySet()) {
            if (e.getKey() >= monday && e.getKey() <= monday + 6
                    && e.getValue() >= STREAK_MIN_SECONDS) {
                days++;
            }
        }
        return days;
    }

    public static long dailyAverageSeconds(List<Segment> segments, long today, int windowDays) {
        int window = Math.max(1, Math.min(90, windowDays));
        long sum = 0;
        for (Map.Entry<Long, Long> e : readingSecondsByDay(segments).entrySet()) {
            if (e.getKey() > today - window && e.getKey() <= today) {
                sum += e.getValue();
            }
        }
        return sum / window;
    }

    public static long etaSeconds(long bookSeconds, int chaptersRead, int chaptersTotal) {
        if (bookSeconds < 600 || chaptersRead <= 0 || chaptersTotal <= chaptersRead) {
            return -1;
        }
        double perChapter = (double) bookSeconds / chaptersRead;
        return Math.round(perChapter * (chaptersTotal - chaptersRead));
    }

    public static int etaDays(long etaSeconds, long dailyAverageSeconds) {
        if (etaSeconds <= 0 || dailyAverageSeconds < 60) {
            return -1;
        }
        return Math.max(1, (int) Math.ceil((double) etaSeconds / dailyAverageSeconds));
    }

    public static long bookSeconds(List<Segment> segments, String bookKey) {
        long sum = 0;
        if (segments == null || bookKey == null) {
            return 0;
        }
        for (Segment s : segments) {
            if (s != null && isReadingType(s.type) && bookKey.equals(s.bookKey)) {
                sum += Math.max(0, s.seconds);
            }
        }
        return sum;
    }
}
