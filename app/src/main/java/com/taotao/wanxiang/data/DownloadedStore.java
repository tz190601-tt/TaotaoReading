package com.taotao.wanxiang.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public class DownloadedStore {

    public static final int STATUS_DOWNLOADING = 1;
    public static final int STATUS_COMPLETE = 2;
    public static final int STATUS_PARTIAL = 3;

    public static final class Meta {
        public int total;
        public int done;
        public int status;
        public List<Integer> failed = new java.util.ArrayList<Integer>();
    }

    public DownloadedStore(Context ctx) {

        new BookDao(ctx);
    }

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

    public boolean put(long bookId, int idx, String url, String content) {
        if (content == null) return false;
        synchronized (BookDao.lock()) {
            try {
                ContentValues v = new ContentValues();
                v.put("book_id", bookId);
                v.put("idx", idx);
                v.put("url", url);
                v.put("content", content);

                return BookDao.db().insertWithOnConflict("downloaded_chapters", null, v,
                        SQLiteDatabase.CONFLICT_REPLACE) != -1;
            } catch (Exception ignored) {
                return false;
            }
        }
    }

    public boolean putForSource(long bookId, int idx, String url, String content,
                                String expectedSourceUrl, String expectedBookUrl) {
        if (content == null) return false;
        synchronized (BookDao.lock()) {
            if (!sourceMatchesLocked(bookId, expectedSourceUrl, expectedBookUrl)) {
                return false;
            }
            return put(bookId, idx, url, content);
        }
    }

    public boolean isSourceCurrent(long bookId, String expectedSourceUrl,
                                   String expectedBookUrl) {
        synchronized (BookDao.lock()) {
            return sourceMatchesLocked(bookId, expectedSourceUrl, expectedBookUrl);
        }
    }

    private boolean sourceMatchesLocked(long bookId, String expectedSourceUrl,
                                        String expectedBookUrl) {
        Cursor c = null;
        try {
            c = BookDao.db().query("books", new String[]{"source_url", "book_url"},
                    "id=?", new String[]{String.valueOf(bookId)}, null, null, null);
            if (!c.moveToFirst()) {
                return false;
            }
            return Objects.equals(BookDao.getString(c, "source_url"), expectedSourceUrl)
                    && Objects.equals(BookDao.getString(c, "book_url"), expectedBookUrl);
        } catch (Exception e) {
            return false;
        } finally {
            BookDao.closeQuietly(c);
        }
    }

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

            } finally {
                BookDao.closeQuietly(c);
            }
        }
        return out;
    }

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
                    m.done = DownloadLogic.clampDone(m.total, c.getInt(1));

                    m.status = DownloadLogic.reconcileStatus(c.getInt(2), m.total, m.done,
                            BookDownloader.get().isDownloading(bookId));
                    m.failed = DownloadLogic.validFailed(m.total,
                            DownloadLogic.parseFailed(BookDao.getString(c, "failed_csv")));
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

    public void saveMeta(long bookId, int total, int done, int status, List<Integer> failed) {
        done = DownloadLogic.clampDone(total, done);
        failed = DownloadLogic.validFailed(total, failed);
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

            }
        }
    }

    public void saveMetaForSource(long bookId, int total, int done, int status,
                                  List<Integer> failed, String expectedSourceUrl,
                                  String expectedBookUrl) {
        synchronized (BookDao.lock()) {
            if (sourceMatchesLocked(bookId, expectedSourceUrl, expectedBookUrl)) {
                saveMeta(bookId, total, done, status, failed);
            }
        }
    }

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
                    m.done = DownloadLogic.clampDone(m.total, c.getInt(2));
                    long bid = c.getLong(0);
                    m.status = DownloadLogic.reconcileStatus(c.getInt(3), m.total, m.done,
                            BookDownloader.get().isDownloading(bid));
                    m.failed = DownloadLogic.validFailed(m.total,
                            DownloadLogic.parseFailed(BookDao.getString(c, "failed_csv")));
                    out.put(bid, m);
                }
            } catch (Exception ignored) {

            } finally {
                BookDao.closeQuietly(c);
            }
        }
        return out;
    }

    public boolean deleteBook(long bookId) {
        synchronized (BookDao.lock()) {
            SQLiteDatabase db = null;
            try {
                db = BookDao.db();
                db.beginTransaction();
                db.delete("downloaded_chapters", "book_id=?",
                        new String[]{String.valueOf(bookId)});
                db.delete("downloads", "book_id=?",
                        new String[]{String.valueOf(bookId)});
                db.setTransactionSuccessful();
                return true;
            } catch (Exception ignored) {
                return false;
            } finally {
                if (db != null && db.inTransaction()) {
                    db.endTransaction();
                }
            }
        }
    }

}
