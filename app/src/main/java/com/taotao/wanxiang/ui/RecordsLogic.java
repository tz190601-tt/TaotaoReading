package com.taotao.wanxiang.ui;

import com.taotao.wanxiang.data.Book;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

public final class RecordsLogic {

    private RecordsLogic() {
    }

    public static List<Book> readRecords(List<Book> all) {
        List<Book> out = new ArrayList<>();
        if (all != null) {
            for (Book b : all) {
                if (b != null && b.lastReadTime > 0) {
                    out.add(b);
                }
            }
        }
        out.sort((a, b) -> Long.compare(b.lastReadTime, a.lastReadTime));
        return out;
    }

    public static String readStatusLine(boolean comic, int lastChapterIndex,
                                        int totalChapters, long lastReadTime, long nowMs) {
        String progress = ComicLabels.shelfProgress(comic, lastChapterIndex, totalChapters);
        String when = relativeDay(lastReadTime, nowMs);
        if (progress.isEmpty()) {
            return when;
        }
        return progress + " · " + when;
    }

    public static String relativeDay(long timeMs, long nowMs) {
        if (timeMs <= 0) return "";
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(nowMs);
        int nowYear = c.get(Calendar.YEAR);
        int nowDay = c.get(Calendar.DAY_OF_YEAR);
        c.setTimeInMillis(timeMs);
        int year = c.get(Calendar.YEAR);
        int day = c.get(Calendar.DAY_OF_YEAR);
        if (year == nowYear && day == nowDay) return "今天";
        c.setTimeInMillis(nowMs);
        c.add(Calendar.DAY_OF_YEAR, -1);
        if (year == c.get(Calendar.YEAR) && day == c.get(Calendar.DAY_OF_YEAR)) return "昨天";
        if (year == nowYear) {
            return new SimpleDateFormat("M月d日", Locale.getDefault())
                    .format(new java.util.Date(timeMs));
        }
        return new SimpleDateFormat("yyyy年M月d日", Locale.getDefault())
                .format(new java.util.Date(timeMs));
    }

    public static String watchStatusLine(String episodeName, int progressPercent,
                                         long updateTime, long nowMs) {
        StringBuilder sb = new StringBuilder();
        if (episodeName != null && !episodeName.trim().isEmpty()) {
            sb.append(episodeName.trim());
        }
        if (progressPercent > 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append("已看 ").append(progressPercent).append("%");
        }
        String when = relativeDay(updateTime, nowMs);
        if (!when.isEmpty()) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(when);
        }
        return sb.toString();
    }
}
