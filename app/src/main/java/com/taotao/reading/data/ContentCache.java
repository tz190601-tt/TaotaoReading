package com.taotao.reading.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

/**
 * 在线章节正文缓存（content_cache 表，以章节 URL 为主键）。
 * 与 BookDao 共用 DbHelper 单例与静态锁；异常一律兜底，不向上抛。
 *
 * <p>失效策略：条目有效期 {@link #TTL_MS}（7 天），过期视为未命中（源站改正文后
 * 不会永远读旧缓存）；总条数上限 {@link #MAX_ENTRIES}，put 后超限按 update_time
 * 最旧淘汰，防止缓存表无限增长。</p>
 */
public class ContentCache {

    static final long TTL_MS = 7L * 24 * 3600 * 1000;
    static final int MAX_ENTRIES = 2000;

    public ContentCache(Context ctx) {
        // 确保 DbHelper 单例已初始化（与 BookDao 共用）
        new BookDao(ctx);
    }

    /** 取缓存正文，无则 null；超过有效期的条目视为未命中并顺手删除。 */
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
                    // v2.0.1：ts<=0（旧版本遗留的无时间戳条目）也判过期，
                    // 原口径 ts==0 永远放行、绕过 7 天 TTL
                    if (ts <= 0 || System.currentTimeMillis() - ts > TTL_MS) {
                        BookDao.db().delete("content_cache", "url=?", new String[]{url});
                        return null;
                    }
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
                trimToCap();
            } catch (Exception ignored) {
                // 兜底不崩溃
            }
        }
    }

    /** 超过条数上限时按 update_time 从最旧开始淘汰。调用方须持有 BookDao.lock()。 */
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
            // 淘汰失败不影响写入结果
        } finally {
            BookDao.closeQuietly(c);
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
