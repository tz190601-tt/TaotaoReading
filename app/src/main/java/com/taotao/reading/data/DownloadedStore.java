package com.taotao.reading.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 整本下载的持久层（downloads + downloaded_chapters 表，DbHelper v3）。
 * 与 {@link ContentCache} 的区别：这里存的是用户明确下载的整本正文，
 * 永久有效（无 TTL、无条数淘汰），删书架记录与删下载互不影响。
 * 与 BookDao 共用 DbHelper 单例与静态锁；异常一律兜底，不向上抛。
 */
public class DownloadedStore {

    public static final int STATUS_DOWNLOADING = 1;
    public static final int STATUS_COMPLETE = 2;
    public static final int STATUS_PARTIAL = 3;

    /** 一本书的下载元数据快照。 */
    public static final class Meta {
        public int total;
        public int done;
        public int status;
        public List<Integer> failed = new java.util.ArrayList<Integer>();
    }

    public DownloadedStore(Context ctx) {
        // 确保 DbHelper 单例已初始化（与 BookDao 共用）
        new BookDao(ctx);
    }

    /** 取已下载正文，无则 null。 */
    public String get(long bookId, int idx) {
        synchronized (BookDao.lock()) {
            Cursor c = null;
            try {
                c = BookDao.db().query("downloaded_chapters", new String[]{"content"},
                        "book_id=? AND idx=?",
                        new String[]{String.valueOf(bookId), String.valueOf(idx)},
                        null, null, null);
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

    /** 写入/覆盖一章已下载正文（存原文，展示时与在线阅读一样走净化）。 */
    public void put(long bookId, int idx, String url, String content) {
        if (content == null) return;
        synchronized (BookDao.lock()) {
            try {
                ContentValues v = new ContentValues();
                v.put("book_id", bookId);
                v.put("idx", idx);
                v.put("url", url);
                v.put("content", content);
                BookDao.db().insertWithOnConflict("downloaded_chapters", null, v,
                        SQLiteDatabase.CONFLICT_REPLACE);
            } catch (Exception ignored) {
                // 兜底不崩溃
            }
        }
    }

    /** 已下载的章下标集合。 */
    public Set<Integer> downloadedIndexes(long bookId) {
        Set<Integer> out = new HashSet<Integer>();
        synchronized (BookDao.lock()) {
            Cursor c = null;
            try {
                c = BookDao.db().query("downloaded_chapters", new String[]{"idx"},
                        "book_id=?", new String[]{String.valueOf(bookId)},
                        null, null, null);
                while (c.moveToNext()) {
                    out.add(c.getInt(0));
                }
            } catch (Exception ignored) {
                // 兜底返回已读到的部分
            } finally {
                BookDao.closeQuietly(c);
            }
        }
        return out;
    }

    /** 已下载章数。 */
    public int count(long bookId) {
        synchronized (BookDao.lock()) {
            Cursor c = null;
            try {
                c = BookDao.db().rawQuery(
                        "SELECT COUNT(*) FROM downloaded_chapters WHERE book_id=?",
                        new String[]{String.valueOf(bookId)});
                if (c.moveToFirst()) return c.getInt(0);
                return 0;
            } catch (Exception e) {
                return 0;
            } finally {
                BookDao.closeQuietly(c);
            }
        }
    }

    /** 读下载元数据；从未下载过返回 null。 */
    public Meta meta(long bookId) {
        synchronized (BookDao.lock()) {
            Cursor c = null;
            try {
                c = BookDao.db().query("downloads",
                        new String[]{"total", "done", "status", "failed_csv"},
                        "book_id=?", new String[]{String.valueOf(bookId)},
                        null, null, null);
                if (c.moveToFirst()) {
                    Meta m = new Meta();
                    m.total = c.getInt(0);
                    m.done = c.getInt(1);
                    m.status = c.getInt(2);
                    m.failed = DownloadLogic.parseFailed(BookDao.getString(c, "failed_csv"));
                    return m;
                }
                return null;
            } catch (Exception e) {
                return null;
            } finally {
                BookDao.closeQuietly(c);
            }
        }
    }

    /** 写下载元数据（一书一行，覆盖）。 */
    public void saveMeta(long bookId, int total, int done, int status, List<Integer> failed) {
        synchronized (BookDao.lock()) {
            try {
                ContentValues v = new ContentValues();
                v.put("book_id", bookId);
                v.put("total", total);
                v.put("done", done);
                v.put("status", status);
                v.put("failed_csv", DownloadLogic.joinFailed(failed));
                v.put("update_time", System.currentTimeMillis());
                BookDao.db().insertWithOnConflict("downloads", null, v,
                        SQLiteDatabase.CONFLICT_REPLACE);
            } catch (Exception ignored) {
                // 兜底不崩溃
            }
        }
    }

    /** 全部书的下载元数据（书架角标用）：book_id → Meta。 */
    public Map<Long, Meta> allMeta() {
        Map<Long, Meta> out = new HashMap<Long, Meta>();
        synchronized (BookDao.lock()) {
            Cursor c = null;
            try {
                c = BookDao.db().query("downloads",
                        new String[]{"book_id", "total", "done", "status", "failed_csv"},
                        null, null, null, null, null);
                while (c.moveToNext()) {
                    Meta m = new Meta();
                    m.total = c.getInt(1);
                    m.done = c.getInt(2);
                    m.status = c.getInt(3);
                    m.failed = DownloadLogic.parseFailed(BookDao.getString(c, "failed_csv"));
                    out.put(c.getLong(0), m);
                }
            } catch (Exception ignored) {
                // 兜底返回已读到的部分
            } finally {
                BookDao.closeQuietly(c);
            }
        }
        return out;
    }

    /** 删除一本书的全部下载（正文 + 元数据）；不触碰书架记录与阅读进度。 */
    public void deleteBook(long bookId) {
        synchronized (BookDao.lock()) {
            try {
                BookDao.db().delete("downloaded_chapters", "book_id=?",
                        new String[]{String.valueOf(bookId)});
                BookDao.db().delete("downloads", "book_id=?",
                        new String[]{String.valueOf(bookId)});
            } catch (Exception ignored) {
                // 兜底不崩溃
            }
        }
    }

    /** 全部已下载正文的总字节数估算（按字符数近似），异常返回 0。 */
    public long approxSizeBytes() {
        synchronized (BookDao.lock()) {
            Cursor c = null;
            try {
                c = BookDao.db().rawQuery(
                        "SELECT SUM(LENGTH(content)) FROM downloaded_chapters", null);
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
