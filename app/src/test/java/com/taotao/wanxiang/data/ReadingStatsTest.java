package com.taotao.wanxiang.data;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

public final class ReadingStatsTest {

    private static int failures = 0;

    private ReadingStatsTest() {
    }

    private static void check(String name, long expected, long actual) {
        if (expected == actual) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name + " expected=" + expected + " actual=" + actual);
        }
    }

    private static void checkText(String name, String expected, String actual) {
        if (expected.equals(actual)) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name + " expected=" + expected + " actual=" + actual);
        }
    }

    private static void checkRatio(String name, float expected, float actual) {
        if (Math.abs(expected - actual) < 0.0001f) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name + " expected=" + expected + " actual=" + actual);
        }
    }

    private static ReadingStats.Segment seg(String key, String name, int type, long day, long sec) {
        return new ReadingStats.Segment(key, name, type, day, sec);
    }

    public static void main(String[] args) {
        long friday = ReadingStats.epochDayFromCivil(2026, 12, 11);
        check("epochDay 1970-01-01", 0, ReadingStats.epochDayFromCivil(1970, 1, 1));
        check("mondayOf friday", friday - 4, ReadingStats.mondayOf(friday));
        check("mondayOf monday", friday - 4, ReadingStats.mondayOf(friday - 4));
        check("mondayOf sunday", friday - 4, ReadingStats.mondayOf(friday + 2));

        List<ReadingStats.Segment> segments = new ArrayList<>();
        segments.add(seg("id:1", "活着", ReadingStats.TYPE_TEXT, friday, 18 * 60));
        segments.add(seg("id:2", "三体", ReadingStats.TYPE_TEXT, friday, 12 * 60));
        segments.add(seg("id:1", "活着", ReadingStats.TYPE_TTS, friday, 90 * 60));
        segments.add(seg("id:3", "漫画甲", ReadingStats.TYPE_COMIC, friday - 1, 20 * 60));
        segments.add(seg("id:1", "活着", ReadingStats.TYPE_TEXT, friday - 4, 30 * 60));
        segments.add(seg("id:1", "活着", ReadingStats.TYPE_TEXT, friday - 5, 45 * 60));
        check("today excludes tts", 30 * 60, ReadingStats.todaySeconds(segments, friday));
        check("week monday to sunday", 80 * 60, ReadingStats.weekSeconds(segments, friday));
        check("total excludes tts", 125 * 60, ReadingStats.totalSeconds(segments));
        check("book seconds excludes tts", 93 * 60,
                ReadingStats.bookSeconds(segments, "id:1"));

        List<ReadingStats.BookTotal> top = ReadingStats.weekTopBooks(segments, friday, 5);
        check("week top size", 3, top.size());
        checkText("week top first", "活着", top.get(0).bookName);
        check("week top first seconds", 48 * 60, top.get(0).seconds);
        checkText("week top second", "漫画甲", top.get(1).bookName);

        List<ReadingStats.Segment> streakSegs = new ArrayList<>();
        streakSegs.add(seg("id:1", "活着", 0, friday - 1, 600));
        streakSegs.add(seg("id:1", "活着", 0, friday - 2, 600));
        streakSegs.add(seg("id:1", "活着", 0, friday - 3, 30));
        streakSegs.add(seg("id:1", "活着", 0, friday - 4, 600));
        check("streak today unread keeps chain", 2, ReadingStats.streakDays(streakSegs, friday));
        streakSegs.add(seg("id:1", "活着", 0, friday, 59));
        check("streak today under one minute", 2, ReadingStats.streakDays(streakSegs, friday));
        streakSegs.add(seg("id:1", "活着", 0, friday, 1));
        check("streak today reaches one minute", 3, ReadingStats.streakDays(streakSegs, friday));
        check("streak empty", 0, ReadingStats.streakDays(new ArrayList<>(), friday));

        long[] cells = ReadingStats.heatmapSeconds(segments, friday);
        check("heatmap cells", 105, cells.length);
        long start = ReadingStats.heatmapStartDay(friday);
        check("heatmap start monday", 0, Math.floorMod(start + 3, 7));
        check("heatmap today cell", 30 * 60, cells[(int) (friday - start)]);
        check("heatmap last sunday empty", 0, cells[104]);

        check("heat level zero", 0, ReadingStats.heatLevel(0));
        check("heat level under 15", 1, ReadingStats.heatLevel(15 * 60 - 1));
        check("heat level exactly 15", 2, ReadingStats.heatLevel(15 * 60));
        check("heat level exactly 30", 3, ReadingStats.heatLevel(30 * 60));
        check("heat level exactly 60", 3, ReadingStats.heatLevel(60 * 60));
        check("heat level over 60", 4, ReadingStats.heatLevel(60 * 60 + 1));

        checkRatio("goal ratio half", 0.5f, ReadingStats.goalRatio(15 * 60, 30));
        checkRatio("goal ratio clamped", 1f, ReadingStats.goalRatio(90 * 60, 30));
        checkRatio("goal ratio zero goal", 0f, ReadingStats.goalRatio(90 * 60, 0));

        checkText("format zero", "0 分钟", ReadingStats.formatDuration(0));
        checkText("format 59 seconds", "0 分钟", ReadingStats.formatDuration(59));
        checkText("format minutes", "18 分钟", ReadingStats.formatDuration(18 * 60 + 30));
        checkText("format exact hour", "1 小时", ReadingStats.formatDuration(3600));
        checkText("format hour minute", "2 小时 36 分",
                ReadingStats.formatDuration(2 * 3600 + 36 * 60));
        checkText("format 48 hours", "48 小时", ReadingStats.formatDuration(48 * 3600));

        TimeZone shanghai = TimeZone.getTimeZone("Asia/Shanghai");
        Calendar cal = Calendar.getInstance(shanghai);
        cal.set(2026, Calendar.DECEMBER, 11, 23, 58, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long startMs = cal.getTimeInMillis();
        List<long[]> split = ReadingStats.splitByDayMillis(startMs, startMs + 5 * 60 * 1000L,
                shanghai);
        check("split midnight parts", 2, split.size());
        check("split first day", friday, split.get(0)[0]);
        check("split first millis", 2 * 60 * 1000L, split.get(0)[1]);
        check("split second day", friday + 1, split.get(1)[0]);
        check("split second millis", 3 * 60 * 1000L, split.get(1)[1]);
        check("epochDayOfMillis", friday, ReadingStats.epochDayOfMillis(startMs, shanghai));

        ReadingStats.Remainder remainder = new ReadingStats.Remainder();
        check("remainder first chunk", 0, remainder.credit(600));
        check("remainder carries", 1, remainder.credit(600));
        check("remainder whole seconds", 20, remainder.credit(20_000));

        if (failures > 0) {
            throw new AssertionError(failures + " checks failed");
        }
        System.out.println("ReadingStatsTest OK");
    }
}
