package com.taotao.wanxiang.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class BookDao {

    private static DbHelper helper;
    private static Context appContext;
    private static final Object LOCK = new Object();
    private static final Map<Long, BackupStore.Snapshot> pendingDeletes = new HashMap<>();

    public BookDao(Context ctx) {
        synchronized (LOCK) {
            if (appContext == null && ctx != null) {
                appContext = ctx.getApplicationContext();
            }
            if (helper == null) {
                helper = DbHelper.shared(ctx);
            }
        }
    }

    static boolean isUnderAppFiles(String path, String subdir) {
        if (path == null || appContext == null) return false;
        try {
            File root = new File(appContext.getFilesDir(), subdir).getCanonicalFile();
            File f = new File(path).getCanonicalFile();
            return f.getPath().startsWith(root.getPath() + File.separator);
        } catch (Exception e) {
            return false;
        }
    }

    static SQLiteDatabase db() {
        synchronized (LOCK) {
            if (helper == null && appContext != null) {
                helper = DbHelper.shared(appContext);
            }
        }
        return helper.getWritableDatabase();
    }

    static final String[] ORPHAN_CLEANUP_SQL = {
            "DELETE FROM chapters WHERE book_id IS NULL OR book_id NOT IN (SELECT id FROM books)",
            "DELETE FROM downloaded_chapters WHERE book_id IS NULL OR book_id NOT IN (SELECT id FROM books)",
            "DELETE FROM downloads WHERE book_id IS NULL OR book_id NOT IN (SELECT id FROM books)",
    };

    public int cleanupOrphans() {
        synchronized (LOCK) {
            if (!pendingDeletes.isEmpty()) return 0;
            SQLiteDatabase d = null;
            Cursor probe = null;
            try {
                d = db();

                probe = d.rawQuery("SELECT COUNT(*) FROM books", null);
                if (!probe.moveToFirst()) {
                    return -1;
                }
                probe.close();
                probe = null;
                int removed = 0;
                d.beginTransaction();
                try {
                    for (String sql : ORPHAN_CLEANUP_SQL) {
                        android.database.sqlite.SQLiteStatement st =
                                d.compileStatement(sql);
                        try {
                            removed += st.executeUpdateDelete();
                        } finally {
                            st.close();
                        }
                    }
                    d.setTransactionSuccessful();
                } finally {
                    if (d.inTransaction()) {
                        d.endTransaction();
                    }
                }
                return removed;
            } catch (Exception e) {
                return -1;
            } finally {
                closeQuietly(probe);
            }
        }
    }

    static Object lock() {
        return LOCK;
    }

    public long insert(Book book) {
        synchronized (LOCK) {
            try {
                long id = db().insert("books", null, toValues(book));
                if (id > 0) {
                    book.id = id;
                }
                return id;
            } catch (Exception e) {
                return -1;
            }
        }
    }

    public boolean update(Book book) {
        synchronized (LOCK) {
            try {
                return db().update("books", toValues(book), "id=?",
                        new String[]{String.valueOf(book.id)}) > 0;
            } catch (Exception ignored) {

                return false;
            }
        }
    }

    private static boolean removeRows(SQLiteDatabase d, String[] args, boolean keepBody) {
        d.delete("chapters", "book_id=?", args);
        if (!keepBody) d.delete("downloaded_chapters", "book_id=?", args);
        d.delete("downloads", "book_id=?", args);
        d.delete("bookmarks", "book_id=?", args);
        return d.delete("books", "id=?", args) == 1;
    }

    private static boolean stageFile(BackupStore.Snapshot snap, String path, String dir) {
        return !isUnderAppFiles(path, dir) || !new File(path).isFile()
                || BackupStore.moveToTrash(appContext, snap, path);
    }

    public BackupStore.Snapshot moveToTrash(long bookId) {
        synchronized (LOCK) {
            BackupStore.Snapshot snap = null;
            if (pendingDeletes.containsKey(bookId)) return null;
            try {
                SQLiteDatabase d = db();
                d.beginTransaction();
                try {
                    String[] args = {String.valueOf(bookId)};
                    snap = BackupStore.snapshot(appContext, "books", "id=?", args);
                    if (snap.isEmpty()) return null;
                    Map<String, Object> book = snap.rows.get("books").get(0);
                    for (String table : new String[]{"chapters", "bookmarks", "downloads"}) {
                        BackupStore.snapshotInto(appContext, snap, table, "book_id=?", args);
                    }
                    String cover = BackupLogic.str(book, "cover_url");
                    if (!stageFile(snap, BackupLogic.str(book, "local_path"), "books")
                            || (cover.startsWith("file://")
                            && !stageFile(snap, cover.substring(7), "covers"))
                            || !removeRows(d, args, true)) return null;
                    d.setTransactionSuccessful();
                } finally {
                    d.endTransaction();
                }
                pendingDeletes.put(bookId, snap);
                return snap;
            } catch (RuntimeException failure) {
                return null;
            } finally {
                if (snap != null && !pendingDeletes.containsKey(bookId)) {
                    BackupStore.restoreFiles(snap);
                }
            }
        }
    }

    public boolean finishDelete(long bookId, BackupStore.Snapshot snap, boolean undo) {
        synchronized (LOCK) {
            if (snap == null || pendingDeletes.get(bookId) != snap) return false;
            pendingDeletes.remove(bookId);
            try {
                if (undo) return BackupStore.restore(appContext, snap);
                db().delete("downloaded_chapters",
                        "book_id=? AND NOT EXISTS (SELECT 1 FROM books WHERE id=book_id)",
                        new String[]{String.valueOf(bookId)});
                BackupStore.purge(snap);
                return true;
            } catch (RuntimeException failure) {
                return false;
            }
        }
    }

    public boolean delete(long bookId) {
        Book book = get(bookId);
        boolean removed = false;
        synchronized (LOCK) {
            try {
                SQLiteDatabase d = db();
                d.beginTransaction();
                try {
                    removed = removeRows(d, new String[]{String.valueOf(bookId)}, false);
                    d.setTransactionSuccessful();
                } finally {
                    d.endTransaction();
                }
            } catch (Exception ignored) {
                return false;
            }
        }
        if (removed && book != null && isUnderAppFiles(book.localPath, "books")) {
            try {
                File f = new File(book.localPath);
                if (f.exists()) {

                    f.delete();
                }
            } catch (Exception ignored) {

            }
        }
        if (removed && book != null && book.coverUrl != null && book.coverUrl.startsWith("file://")
                && isUnderAppFiles(book.coverUrl.substring("file://".length()), "covers")) {
            try {
                File cf = new File(book.coverUrl.substring("file://".length()));
                if (cf.exists()) {

                    cf.delete();
                }
            } catch (Exception ignored) {

            }
        }
        return removed;
    }

    public List<Book> listAll() {
        synchronized (LOCK) {
            List<Book> out = new ArrayList<Book>();
            Cursor c = null;
            try {
                c = db().query("books", null, null, null, null, null,
                        "last_read_time DESC, add_time DESC");
                while (c.moveToNext()) {
                    out.add(fromCursor(c));
                }
            } catch (Exception e) {
                return new ArrayList<Book>();
            } finally {
                closeQuietly(c);
            }
            return out;
        }
    }

    public Book get(long id) {
        synchronized (LOCK) {
            Cursor c = null;
            try {
                c = db().query("books", null, "id=?",
                        new String[]{String.valueOf(id)}, null, null, null);
                if (c.moveToFirst()) {
                    return fromCursor(c);
                }
                return null;
            } catch (Exception e) {
                return null;
            } finally {
                closeQuietly(c);
            }
        }
    }

    public boolean applySourceSwitch(Book book, List<Chapter> chapters,
                                     int chapterIndex, int offset) {
        if (book == null) {
            return false;
        }
        synchronized (LOCK) {
            SQLiteDatabase d = null;
            try {
                d = db();
                d.beginTransaction();
                ContentValues bv = toValues(book);
                bv.put("last_chapter_index", chapterIndex);
                bv.put("last_read_offset", offset);
                bv.put("last_read_time", System.currentTimeMillis());
                if (d.update("books", bv, "id=?",
                        new String[]{String.valueOf(book.id)}) <= 0) {
                    return false;
                }
                d.delete("chapters", "book_id=?",
                        new String[]{String.valueOf(book.id)});

                d.delete("downloaded_chapters", "book_id=?",
                        new String[]{String.valueOf(book.id)});
                d.delete("downloads", "book_id=?",
                        new String[]{String.valueOf(book.id)});
                if (chapters != null) {
                    for (Chapter ch : chapters) {
                        ContentValues v = new ContentValues();
                        v.put("book_id", book.id);
                        v.put("idx", ch.index);
                        v.put("title", ch.title);
                        v.put("url", ch.url);
                        v.put("start_offset", ch.startOffset);
                        v.put("end_offset", ch.endOffset);
                        if (d.insert("chapters", null, v) < 0) {
                            return false;
                        }
                    }
                }
                d.setTransactionSuccessful();
                return true;
            } catch (Exception e) {
                return false;
            } finally {

                if (d != null && d.inTransaction()) {
                    d.endTransaction();
                }
            }
        }
    }

    public long insertImported(Book book, List<Chapter> chapters) {
        if (book == null) {
            return -1;
        }
        synchronized (LOCK) {
            SQLiteDatabase d = null;
            try {
                d = db();
                d.beginTransaction();
                long id = d.insert("books", null, toValues(book));
                if (id <= 0) {
                    return -1;
                }
                if (chapters != null) {
                    for (Chapter ch : chapters) {
                        ContentValues v = new ContentValues();
                        v.put("book_id", id);
                        v.put("idx", ch.index);
                        v.put("title", ch.title);
                        v.put("url", ch.url);
                        v.put("start_offset", ch.startOffset);
                        v.put("end_offset", ch.endOffset);
                        if (d.insert("chapters", null, v) < 0) {
                            return -1;
                        }
                    }
                }
                d.setTransactionSuccessful();
                return id;
            } catch (Exception e) {
                return -1;
            } finally {
                if (d != null && d.inTransaction()) {
                    d.endTransaction();
                }
            }
        }
    }

    public void updateProgress(long bookId, int chapterIndex, int offset) {
        updateProgress(bookId, chapterIndex, offset, null);
    }

    public void updateProgress(long bookId, int chapterIndex, int offset, String anchor) {
        synchronized (LOCK) {
            try {
                ContentValues v = new ContentValues();
                v.put("last_chapter_index", chapterIndex);
                v.put("last_read_offset", offset);
                if (anchor != null) {
                    v.put("last_read_anchor", anchor);
                }
                v.put("last_read_time", System.currentTimeMillis());
                db().update("books", v, "id=?",
                        new String[]{String.valueOf(bookId)});
            } catch (Exception ignored) {

            }
        }
    }

    public boolean saveChapters(long bookId, List<Chapter> chapters) {
        synchronized (LOCK) {
            SQLiteDatabase d = null;
            try {
                d = db();
                d.beginTransaction();
                try {
                    d.delete("chapters", "book_id=?",
                            new String[]{String.valueOf(bookId)});
                    if (chapters != null) {
                        for (Chapter ch : chapters) {
                            ContentValues v = new ContentValues();
                            v.put("book_id", bookId);
                            v.put("idx", ch.index);
                            v.put("title", ch.title);
                            v.put("url", ch.url);
                            v.put("start_offset", ch.startOffset);
                            v.put("end_offset", ch.endOffset);
                            if (d.insert("chapters", null, v) < 0) {
                                return false;
                            }
                        }
                    }
                    d.setTransactionSuccessful();
                    return true;
                } finally {
                    if (d.inTransaction()) {
                        d.endTransaction();
                    }
                }
            } catch (Exception ignored) {

                return false;
            }
        }
    }

    public boolean saveChaptersIfSource(long bookId, List<Chapter> chapters,
                                        String expectedSourceUrl, String expectedBookUrl) {
        synchronized (LOCK) {
            Cursor c = null;
            try {
                c = db().query("books", new String[]{"source_url", "book_url"},
                        "id=?", new String[]{String.valueOf(bookId)}, null, null, null);
                if (!c.moveToFirst()
                        || !Objects.equals(getString(c, "source_url"), expectedSourceUrl)
                        || !Objects.equals(getString(c, "book_url"), expectedBookUrl)) {
                    return false;
                }
            } catch (Exception e) {
                return false;
            } finally {
                closeQuietly(c);
            }
            return saveChapters(bookId, chapters);
        }
    }

    public List<Chapter> chapters(long bookId) {
        synchronized (LOCK) {
            List<Chapter> out = new ArrayList<Chapter>();
            Cursor c = null;
            try {
                c = db().query("chapters", null, "book_id=?",
                        new String[]{String.valueOf(bookId)}, null, null, "idx ASC");
                while (c.moveToNext()) {
                    Chapter ch = new Chapter();
                    ch.bookId = getLong(c, "book_id");
                    ch.index = getInt(c, "idx");
                    ch.title = getString(c, "title");
                    ch.url = getString(c, "url");
                    ch.startOffset = getInt(c, "start_offset");
                    ch.endOffset = getInt(c, "end_offset");
                    out.add(ch);
                }
            } catch (Exception e) {
                return new ArrayList<Chapter>();
            } finally {
                closeQuietly(c);
            }
            return out;
        }
    }

    public void clearChapters(long bookId) {
        synchronized (LOCK) {
            try {
                db().delete("chapters", "book_id=?",
                        new String[]{String.valueOf(bookId)});
            } catch (Exception ignored) {

            }
        }
    }

    private static ContentValues toValues(Book b) {
        ContentValues v = new ContentValues();
        v.put("name", b.name);
        v.put("author", b.author);
        v.put("intro", b.intro);
        v.put("cover_url", b.coverUrl);
        v.put("local_path", b.localPath);
        v.put("charset", b.charset);
        v.put("source_url", b.sourceUrl);
        v.put("book_url", b.bookUrl);
        v.put("toc_url", b.tocUrl);
        v.put("total_chapters", b.totalChapters);
        v.put("last_chapter_title", b.lastChapterTitle);
        v.put("last_chapter_index", b.lastChapterIndex);
        v.put("last_read_offset", b.lastReadOffset);
        v.put("last_read_anchor", b.lastReadAnchor == null ? "" : b.lastReadAnchor);
        v.put("local_kind", b.localKind);
        v.put("last_read_time", b.lastReadTime);
        v.put("add_time", b.addTime);
        v.put("type", b.type);
        return v;
    }

    private static Book fromCursor(Cursor c) {
        Book b = new Book();
        b.id = getLong(c, "id");
        b.name = getString(c, "name");
        b.author = getString(c, "author");
        b.intro = getString(c, "intro");
        b.coverUrl = getString(c, "cover_url");
        b.localPath = getString(c, "local_path");
        b.charset = getString(c, "charset");
        b.sourceUrl = getString(c, "source_url");
        b.bookUrl = getString(c, "book_url");
        b.tocUrl = getString(c, "toc_url");
        b.totalChapters = getInt(c, "total_chapters");
        b.lastChapterTitle = getString(c, "last_chapter_title");
        b.lastChapterIndex = getInt(c, "last_chapter_index");
        b.lastReadOffset = getInt(c, "last_read_offset");
        b.lastReadAnchor = getString(c, "last_read_anchor");
        b.localKind = getInt(c, "local_kind");
        b.lastReadTime = getLong(c, "last_read_time");
        b.addTime = getLong(c, "add_time");
        b.type = getInt(c, "type");
        return b;
    }

    static String getString(Cursor c, String col) {
        int i = c.getColumnIndex(col);
        return i < 0 || c.isNull(i) ? null : c.getString(i);
    }

    static int getInt(Cursor c, String col) {
        int i = c.getColumnIndex(col);
        return i < 0 || c.isNull(i) ? 0 : c.getInt(i);
    }

    static long getLong(Cursor c, String col) {
        int i = c.getColumnIndex(col);
        return i < 0 || c.isNull(i) ? 0L : c.getLong(i);
    }

    static void closeQuietly(Cursor c) {
        if (c != null) {
            try {
                c.close();
            } catch (Exception ignored) {

            }
        }
    }
}
