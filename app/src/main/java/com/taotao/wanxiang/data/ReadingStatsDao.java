package com.taotao.wanxiang.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.List;

public class ReadingStatsDao {

    public ReadingStatsDao(Context ctx) {
        new BookDao(ctx);
    }

    public void addSeconds(String bookKey, String bookName, int type, long day, long seconds) {
        if (bookKey == null || seconds <= 0) {
            return;
        }
        synchronized (ReadingStatsDao.class) {
            SQLiteDatabase db = BookDao.db();
            db.beginTransaction();
            try {
                ContentValues values = new ContentValues();
                values.put("book_key", bookKey);
                values.put("book_name", bookName == null ? "" : bookName);
                values.put("type", type);
                values.put("day", day);
                values.put("seconds", 0);
                db.insertWithOnConflict("reading_time", null, values,
                        SQLiteDatabase.CONFLICT_IGNORE);
                db.execSQL("UPDATE reading_time SET seconds = seconds + ?, book_name = ?"
                                + " WHERE book_key = ? AND type = ? AND day = ?",
                        new Object[]{seconds, bookName == null ? "" : bookName,
                                bookKey, type, day});
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
    }

    public long todaySeconds() {
        long day = ReadingStats.epochDayOfMillis(System.currentTimeMillis(),
                java.util.TimeZone.getDefault());
        try (Cursor c = BookDao.db().rawQuery(
                "SELECT SUM(seconds) FROM reading_time WHERE day = ?",
                new String[]{String.valueOf(day)})) {
            return c.moveToFirst() ? c.getLong(0) : 0;
        }
    }

    public List<ReadingStats.Segment> loadAll() {
        List<ReadingStats.Segment> out = new ArrayList<>();
        synchronized (ReadingStatsDao.class) {
            SQLiteDatabase db = BookDao.db();
            Cursor c = db.query("reading_time",
                    new String[]{"book_key", "book_name", "type", "day", "seconds"},
                    null, null, null, null, "day ASC");
            try {
                while (c.moveToNext()) {
                    out.add(new ReadingStats.Segment(
                            c.getString(0), c.getString(1), c.getInt(2),
                            c.getLong(3), c.getLong(4)));
                }
            } finally {
                c.close();
            }
        }
        return out;
    }

    public void clearAll() {
        synchronized (ReadingStatsDao.class) {
            BookDao.db().delete("reading_time", null, null);
        }
    }
}
