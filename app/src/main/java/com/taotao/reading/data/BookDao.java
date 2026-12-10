package com.taotao.reading.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 书籍与章节的 DAO。DbHelper 用 static 单例持有，避免多实例打开同一数据库。
 * 所有方法以静态锁串行化，可在任意线程调用（耗时操作请放后台线程）。
 * 查询异常一律兜底：返回空列表/null，不向上抛，保证 UI 不崩溃。
 */
public class BookDao {

    private static DbHelper helper;
    private static Context appContext;
    private static final Object LOCK = new Object();

    public BookDao(Context ctx) {
        synchronized (LOCK) {
            if (appContext == null && ctx != null) {
                appContext = ctx.getApplicationContext();
            }
            if (helper == null) {
                helper = new DbHelper(ctx);
            }
        }
    }

    /**
     * v2.3.19 审查 H1：删书时只删 App 自有目录下的文件。在线书的
     * coverUrl/localPath 可能来自书源数据（file:// 指向任意路径），
     * 不校验目录就 delete 会连带删掉数据库/其他本地书。canonical
     * 路径必须落在 files/<subdir>/ 内才允许删。
     */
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
        return helper.getWritableDatabase();
    }

    static Object lock() {
        return LOCK;
    }

    // ------------------------------------------------------------------ 书籍

    /** 插入书籍，成功后回填 book.id 并返回；失败返回 -1。 */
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

    /** 按 book.id 更新整行。v2.0.1：改回返回成败（影响行数 &gt; 0 为成功）——
     * 原 void 版内部吞异常，导入链靠它回填 localPath/totalChapters，失败时
     * 导入仍返回成功、书行却是坏的。忽略返回值的旧调用方不受影响。 */
    public boolean update(Book book) {
        synchronized (LOCK) {
            try {
                return db().update("books", toValues(book), "id=?",
                        new String[]{String.valueOf(book.id)}) > 0;
            } catch (Exception ignored) {
                // 兜底不崩溃
                return false;
            }
        }
    }

    /** 删除书籍：同时删章节、整本下载与本地文件。 */
    public boolean delete(long bookId) {
        Book book = get(bookId);
        boolean removed = false;
        synchronized (LOCK) {
            try {
                SQLiteDatabase d = db();
                d.beginTransaction();
                try {
                    d.delete("chapters", "book_id=?",
                            new String[]{String.valueOf(bookId)});
                    d.delete("downloaded_chapters", "book_id=?",
                            new String[]{String.valueOf(bookId)});
                    d.delete("downloads", "book_id=?",
                            new String[]{String.valueOf(bookId)});
                    int bookRows = d.delete("books", "id=?",
                            new String[]{String.valueOf(bookId)});
                    d.setTransactionSuccessful();
                    // v2.0.1：以 books 行实际删到为准，删不存在的书不再假报 true
                    removed = bookRows > 0;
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
                    // 删除本地正文文件（失败不影响删书结果）
                    f.delete();
                }
            } catch (Exception ignored) {
                // 忽略文件删除异常
            }
        }
        if (removed && book != null && book.coverUrl != null && book.coverUrl.startsWith("file://")
                && isUnderAppFiles(book.coverUrl.substring("file://".length()), "covers")) {
            try {
                File cf = new File(book.coverUrl.substring("file://".length()));
                if (cf.exists()) {
                    // 删除本地封面文件（如 EPUB 导入落盘的封面，失败不影响删书结果）
                    cf.delete();
                }
            } catch (Exception ignored) {
                // 忽略文件删除异常
            }
        }
        return removed;
    }

    /** 全部书籍：最近阅读优先，其次最近添加优先。 */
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

    /** 按 id 取书，无则 null。 */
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

    /**
     * 换源落库（三步合一，单事务）：更新 Book 行 + 替换整本章 + 写进度，
     * 全部成功才提交，任一步失败整笔回滚并返回 false。
     *
     * <p>v1.5.1 修复：原先 SourceSwitchHelper.switchBook 依次调用
     * update / saveChapters / updateProgress，三者各自提交且都是 void
     * 静默兜底——中途失败时界面仍按换源成功继续，书源、章节、进度
     * 三者可不一致。本方法照 delete() 的事务 + boolean 模板合并：
     * Book 行不存在（update 影响 0 行）也算失败回滚。进度列与
     * last_read_time 的写入口径与 updateProgress 一致（映射章、offset、
     * 当前时间），覆盖 toValues 里 Book 对象自带的旧进度值，与原三步
     * 顺序执行的最终落盘结果等价。</p>
     *
     * <p>v2.0.1 补：同一事务内一并清 downloaded_chapters / downloads
     * （理由见方法内注释），与 delete() 的口径对齐。</p>
     *
     * @return true 表示三步已原子提交；false 表示已回滚、数据未变更
     */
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
                    return false; // 书行不存在：回滚（finally 中未成功即回滚）
                }
                d.delete("chapters", "book_id=?",
                        new String[]{String.valueOf(book.id)});
                // v2.0.1：与 delete() 同口径清离线下载——旧源正文以 (book_id, idx)
                // 为键留在 downloaded_chapters 里，正文读取优先级「已下载 > 缓存 >
                // 网络」，不清的话换源后读到的仍是旧源文本、downloads 元数据
                // （total/done/status）也是旧源口径，与新目录对不上。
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
                            return false; // 章节插入失败：整笔回滚
                        }
                    }
                }
                d.setTransactionSuccessful();
                return true;
            } catch (Exception e) {
                return false;
            } finally {
                // v2.0.1：db()/beginTransaction 纳入 try 后，finally 须防未开启
                // 事务时 endTransaction 抛 IllegalStateException
                if (d != null && d.inTransaction()) {
                    d.endTransaction();
                }
            }
        }
    }

    /** 更新阅读进度，并刷新 last_read_time 为当前时间。 */
    public void updateProgress(long bookId, int chapterIndex, int offset) {
        synchronized (LOCK) {
            try {
                ContentValues v = new ContentValues();
                v.put("last_chapter_index", chapterIndex);
                v.put("last_read_offset", offset);
                v.put("last_read_time", System.currentTimeMillis());
                db().update("books", v, "id=?",
                        new String[]{String.valueOf(bookId)});
            } catch (Exception ignored) {
                // 兜底不崩溃
            }
        }
    }

    // ------------------------------------------------------------------ 章节

    /**
     * 保存整本书的章节：先清后批量插入，单事务完成。
     *
     * <p>v2.0.1：改回返回成败并检查每条 insert 返回值——chapters 表有
     * UNIQUE(book_id, idx)，insert() 遇冲突返回 -1 不抛异常，原 void 版
     * 会静默丢章还照常提交，导入方却按本地列表回填 totalChapters 报成功。
     * 任一章插入失败即整笔回滚返回 false（与 applySourceSwitch 同口径）；
     * 忽略返回值的旧调用方不受影响。</p>
     */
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
                                return false; // 冲突/失败：整笔回滚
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
                // 兜底不崩溃
                return false;
            }
        }
    }

    /** 取整本书章节，按 idx 升序。 */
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

    /** 清空某本书的全部章节。 */
    public void clearChapters(long bookId) {
        synchronized (LOCK) {
            try {
                db().delete("chapters", "book_id=?",
                        new String[]{String.valueOf(bookId)});
            } catch (Exception ignored) {
                // 兜底不崩溃
            }
        }
    }

    // ------------------------------------------------------------------ 内部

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
        b.lastReadTime = getLong(c, "last_read_time");
        b.addTime = getLong(c, "add_time");
        b.type = getInt(c, "type");
        return b;
    }

    // 按列名取值，列不存在时返回默认值，避免表结构变动导致崩溃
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
                // 忽略
            }
        }
    }
}
