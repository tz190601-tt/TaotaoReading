package com.taotao.reading.data;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/**
 * 数据库 taotao.db（version 3）。
 * 表：books（书架）、chapters（章节目录）、sources（书源）、content_cache（正文缓存）、
 * replace_rules（全局净化规则，v2 新增）、
 * downloads / downloaded_chapters（整本下载的离线正文与进度元数据，v3 新增，1.0.5）。
 */
public class DbHelper extends SQLiteOpenHelper {

    public static final String DB_NAME = "taotao.db";
    public static final int DB_VERSION = 3;

    private static final String SQL_BOOKS =
            "CREATE TABLE IF NOT EXISTS books("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "name TEXT,"
                    + "author TEXT,"
                    + "intro TEXT,"
                    + "cover_url TEXT,"
                    + "local_path TEXT,"
                    + "charset TEXT,"
                    + "source_url TEXT,"
                    + "book_url TEXT,"
                    + "toc_url TEXT,"
                    + "total_chapters INTEGER DEFAULT 0,"
                    + "last_chapter_title TEXT,"
                    + "last_chapter_index INTEGER DEFAULT 0,"
                    + "last_read_offset INTEGER DEFAULT 0,"
                    + "last_read_time INTEGER DEFAULT 0,"
                    + "add_time INTEGER DEFAULT 0,"
                    + "type INTEGER DEFAULT 0)";

    private static final String SQL_CHAPTERS =
            "CREATE TABLE IF NOT EXISTS chapters("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "book_id INTEGER,"
                    + "idx INTEGER,"
                    + "title TEXT,"
                    + "url TEXT,"
                    + "start_offset INTEGER DEFAULT 0,"
                    + "end_offset INTEGER DEFAULT 0,"
                    + "UNIQUE(book_id, idx))";

    private static final String SQL_SOURCES =
            "CREATE TABLE IF NOT EXISTS sources("
                    + "source_url TEXT PRIMARY KEY,"
                    + "name TEXT,"
                    + "group_name TEXT,"
                    + "enabled INTEGER DEFAULT 1,"
                    + "raw_json TEXT,"
                    + "add_time INTEGER DEFAULT 0)";

    private static final String SQL_CONTENT_CACHE =
            "CREATE TABLE IF NOT EXISTS content_cache("
                    + "url TEXT PRIMARY KEY,"
                    + "content TEXT,"
                    + "update_time INTEGER DEFAULT 0)";

    private static final String SQL_REPLACE_RULES =
            "CREATE TABLE IF NOT EXISTS replace_rules("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "name TEXT,"
                    + "pattern TEXT,"
                    + "replacement TEXT,"
                    + "enabled INTEGER DEFAULT 1)";

    /** 整本下载元数据：一书一行（状态/总数/已下数/失败章下标 CSV）。 */
    private static final String SQL_DOWNLOADS =
            "CREATE TABLE IF NOT EXISTS downloads("
                    + "book_id INTEGER PRIMARY KEY,"
                    + "total INTEGER DEFAULT 0,"
                    + "done INTEGER DEFAULT 0,"
                    + "status INTEGER DEFAULT 0,"
                    + "failed_csv TEXT,"
                    + "update_time INTEGER DEFAULT 0)";

    /** 整本下载的章节正文（永久保存，不受 content_cache 的 TTL/条数淘汰影响）。 */
    private static final String SQL_DOWNLOADED_CHAPTERS =
            "CREATE TABLE IF NOT EXISTS downloaded_chapters("
                    + "book_id INTEGER,"
                    + "idx INTEGER,"
                    + "url TEXT,"
                    + "content TEXT,"
                    + "PRIMARY KEY(book_id, idx))";

    public DbHelper(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(SQL_BOOKS);
        db.execSQL(SQL_CHAPTERS);
        db.execSQL(SQL_SOURCES);
        db.execSQL(SQL_CONTENT_CACHE);
        db.execSQL(SQL_REPLACE_RULES);
        db.execSQL(SQL_DOWNLOADS);
        db.execSQL(SQL_DOWNLOADED_CHAPTERS);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            // v2 新增全局净化规则表
            db.execSQL(SQL_REPLACE_RULES);
        }
        if (oldVersion < 3) {
            // v3 新增整本下载两表
            db.execSQL(SQL_DOWNLOADS);
            db.execSQL(SQL_DOWNLOADED_CHAPTERS);
        }
    }

    @Override
    public void onDowngrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // 降级安装旧版时不抛异常：新版只是多几张表（replace_rules / downloads /
        // downloaded_chapters），旧版不读它们即可，保留数据不删表。
    }
}
