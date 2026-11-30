package com.taotao.reading.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

/**
 * 在线章节正文缓存（content_cache 表，以章节 URL 为主键）。
 * 与 BookDao 共用 DbHelper 单例与静态锁；异常一律兜底，不向上抛。
 */
public class ContentCache {

    public ContentCache(Context ctx) {
        // 确保 DbHelper 单例已初始化（与 BookDao 共用）
        new BookDao(ctx);
    }

    /** 取缓存正文，无则 null。 */
    public String get(String url) {
        if (url == null) {
            return null;
        }
        synchronized (BookDao.lock()) {
            Cursor c = null;
            try {
                c = BookDao.db().query("content_cache", new String[]{"content"},
                        "url=?", new String[]{url}, null, null, null);
                if (c.moveToFirst()) {
                    return BookDao.getString(c, "content");
                }
                return null;
            } catch (Exception e) {
                return null;
            } finally {
                BookDao.closeQuietly(c);
            }
        }
    }

    /** 写入/覆盖缓存正文，并刷新 update_time。 */
    public void put(String url, String content) {
        if (url == null) {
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
            } catch (Exception ignored) {
                // 兜底不崩溃
            }
        }
    }

    /** 清空全部正文缓存。 */
    public void clear() {
        synchronized (BookDao.lock()) {
            try {
                BookDao.db().delete("content_cache", null, null);
            } catch (Exception ignored) {
                // 兜底不崩溃
            }
        }
    }

    /** 缓存正文总字节数估算（按字符数近似），异常返回 0。 */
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
