package com.taotao.wanxiang.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

public class ContentCache {

    static final long TTL_MS = 7L * 24 * 3600 * 1000;
    static final int MAX_ENTRIES = 2000;

    public static String key(String scope, String url) {
        String s = scope == null ? "" : scope;
        String u = url == null ? "" : url;
        return "v2|" + s.length() + ":" + s + "|" + u;
    }

    public static String scope(String kind, long bookId, String sourceUrl) {
        return (kind == null ? "text" : kind) + "|" + bookId + "|"
                + (sourceUrl == null ? "" : sourceUrl);
    }

    public ContentCache(Context ctx) {

        new BookDao(ctx);
    }

    public String get(String url) {
        if (url == null) {
            return null;
        }
        synchronized (BookDao.lock()) {
            Cursor c = null;
            try {
                c = BookDao.db().query("content_cache", new String[]{"content", "update_time"},
                        "url=?", new String[]{url}, null, null, null);
                if (c.moveToFirst()) {
                    long ts = c.isNull(1) ? 0 : c.getLong(1);

                    if (ts <= 0 || System.currentTimeMillis() - ts > TTL_MS) {
                        BookDao.db().delete("content_cache", "url=?", new String[]{url});
                        return null;
                    }
                    String v = BookDao.getString(c, "content");
                    if (v == null || v.isEmpty()) {

                        BookDao.db().delete("content_cache", "url=?", new String[]{url});
                        return null;
                    }
                    return v;
                }
                return null;
            } catch (Exception e) {
                return null;
            } finally {
                BookDao.closeQuietly(c);
            }
        }
    }

    public void put(String url, String content) {
        if (url == null || content == null || content.isEmpty()) {
            return;
        }
        synchronized (BookDao.lock()) {
            try {
                ContentValues v = new ContentValues();
                v.put("url", url);
                v.put("content", content);
                v.put("update_time", System.currentTimeMillis());
                BookDao.db().insertWithOnConflict("content_cache", null, v,
                        SQLiteDatabase.CONFLICT_REPLACE);
                trimToCap();
            } catch (Exception ignored) {

            }
        }
    }

    private void trimToCap() {
        Cursor c = null;
        try {
            c = BookDao.db().rawQuery("SELECT COUNT(*) FROM content_cache", null);
            if (c.moveToFirst()) {
                long count = c.getLong(0);
                if (count > MAX_ENTRIES) {
                    BookDao.db().execSQL(
                            "DELETE FROM content_cache WHERE url IN ("
                                    + "SELECT url FROM content_cache ORDER BY update_time ASC LIMIT "
                                    + (count - MAX_ENTRIES) + ")");
                }
            }
        } catch (Exception ignored) {

        } finally {
            BookDao.closeQuietly(c);
        }
    }

    public void clear() {
        synchronized (BookDao.lock()) {
            try {
                BookDao.db().delete("content_cache", null, null);
            } catch (Exception ignored) {

            }
        }
    }

    public long approxSizeBytes() {
        synchronized (BookDao.lock()) {
            Cursor c = null;
            try {
                c = BookDao.db().rawQuery(
                        "SELECT SUM(LENGTH(content)) FROM content_cache", null);
                if (c.moveToFirst() && !c.isNull(0)) {
                    return c.getLong(0);
                }
                return 0;
            } catch (Exception e) {
                return 0;
            } finally {
                BookDao.closeQuietly(c);
            }
        }
    }
}
