package com.taotao.wanxiang.data;

import android.content.Context;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.taotao.wanxiang.util.Prefs;

import java.io.File;

public class DbHelper extends SQLiteOpenHelper {

    public static final String DB_NAME = "taotao.db";
    public static final int DB_VERSION = 8;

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
                    + "last_read_anchor TEXT DEFAULT '',"
                    + "local_kind INTEGER DEFAULT 0,"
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
                    + "add_time INTEGER DEFAULT 0,"

                    + "health_status INTEGER DEFAULT 0,"
                    + "health_ms INTEGER DEFAULT -1,"
                    + "health_time INTEGER DEFAULT 0)";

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
                    + "enabled INTEGER DEFAULT 1,"
                    + "group_name TEXT)";

    private static final String SQL_DOWNLOADS =
            "CREATE TABLE IF NOT EXISTS downloads("
                    + "book_id INTEGER PRIMARY KEY,"
                    + "total INTEGER DEFAULT 0,"
                    + "done INTEGER DEFAULT 0,"
                    + "status INTEGER DEFAULT 0,"
                    + "failed_csv TEXT,"
                    + "update_time INTEGER DEFAULT 0)";

    private static final String SQL_DOWNLOADED_CHAPTERS =
            "CREATE TABLE IF NOT EXISTS downloaded_chapters("
                    + "book_id INTEGER,"
                    + "idx INTEGER,"
                    + "url TEXT,"
                    + "content TEXT,"
                    + "PRIMARY KEY(book_id, idx))";

    private static final String SQL_READING_TIME =
            "CREATE TABLE IF NOT EXISTS reading_time("
                    + "book_key TEXT,"
                    + "book_name TEXT,"
                    + "type INTEGER DEFAULT 0,"
                    + "day INTEGER DEFAULT 0,"
                    + "seconds INTEGER DEFAULT 0,"
                    + "PRIMARY KEY(book_key, type, day))";

    private static final String SQL_VIDEO_CONFIGS =
            "CREATE TABLE IF NOT EXISTS video_configs("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "name TEXT,"
                    + "source TEXT,"
                    + "raw_json TEXT,"
                    + "parses_json TEXT,"
                    + "add_time INTEGER DEFAULT 0)";

    private static final String SQL_VIDEO_SITES =
            "CREATE TABLE IF NOT EXISTS video_sites("
                    + "config_id INTEGER,"
                    + "key TEXT,"
                    + "name TEXT,"
                    + "type INTEGER DEFAULT 1,"
                    + "api TEXT,"
                    + "searchable INTEGER DEFAULT 1,"
                    + "filterable INTEGER DEFAULT 1,"
                    + "timeout_ms INTEGER DEFAULT 12000,"
                    + "header_json TEXT,"
                    + "categories_json TEXT,"
                    + "ext TEXT,"
                    + "enabled INTEGER DEFAULT 1,"
                    + "health_status INTEGER DEFAULT 0,"
                    + "health_ms INTEGER DEFAULT -1,"
                    + "health_time INTEGER DEFAULT 0,"
                    + "https_state INTEGER DEFAULT 0,"
                    + "effective_api TEXT,"
                    + "search_supported INTEGER DEFAULT -1,"
                    + "PRIMARY KEY(config_id, key))";

    private static final String SQL_VIDEO_FAVORITES =
            "CREATE TABLE IF NOT EXISTS video_favorites("
                    + "site_key TEXT,"
                    + "vod_id TEXT,"
                    + "name TEXT,"
                    + "pic TEXT,"
                    + "add_time INTEGER DEFAULT 0,"
                    + "PRIMARY KEY(site_key, vod_id))";

    private static final String SQL_WATCH_HISTORY =
            "CREATE TABLE IF NOT EXISTS watch_history("
                    + "site_key TEXT,"
                    + "vod_id TEXT,"
                    + "name TEXT,"
                    + "pic TEXT,"
                    + "line_name TEXT,"
                    + "episode_name TEXT,"
                    + "position_ms INTEGER DEFAULT 0,"
                    + "duration_ms INTEGER DEFAULT 0,"
                    + "update_time INTEGER DEFAULT 0,"
                    + "PRIMARY KEY(site_key, vod_id))";

    private static final String SQL_EPISODE_PROGRESS =
            "CREATE TABLE IF NOT EXISTS episode_progress("
                    + "site_key TEXT,"
                    + "vod_id TEXT,"
                    + "line_name TEXT,"
                    + "episode_name TEXT,"
                    + "position_ms INTEGER DEFAULT 0,"
                    + "duration_ms INTEGER DEFAULT 0,"
                    + "watched INTEGER DEFAULT 0,"
                    + "update_time INTEGER DEFAULT 0,"
                    + "PRIMARY KEY(site_key, vod_id, line_name, episode_name))";

    public static final String PREF_KEY_CORRUPT_NOTICE = "db_corrupt_notice_pending";

    public static final String PREF_KEY_CORRUPT_BACKUP = "db_corrupt_backup_path";

    public DbHelper(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION,
                new CorruptionHandler(context.getApplicationContext()));
    }

    private static final class CorruptionHandler implements DatabaseErrorHandler {
        private final Context app;

        CorruptionHandler(Context app) {
            this.app = app;
        }

        @Override
        public void onCorruption(SQLiteDatabase db) {
            try {
                String path = db.getPath();
                try {
                    db.close();
                } catch (Exception ignored) {
                }
                String backup = backupCorruptFiles(path, System.currentTimeMillis());
                Prefs.putStringSync(app, PREF_KEY_CORRUPT_BACKUP,
                        backup == null ? "" : backup);
                Prefs.putBoolSync(app, PREF_KEY_CORRUPT_NOTICE, true);
            } catch (Exception ignored) {

            }
        }
    }

    static String corruptBackupName(String fileName, long ts) {
        return fileName + ".corrupt-" + ts;
    }

    private static String backupCorruptFiles(String path, long ts) {
        if (path == null || path.isEmpty() || ":memory:".equals(path)) {
            return null;
        }
        File main = new File(path);
        String backupPath = null;
        String[] suffixes = {"", "-wal", "-shm", "-journal"};
        for (String suffix : suffixes) {
            File f = new File(path + suffix);
            if (!f.exists()) {
                continue;
            }
            File dest = new File(main.getParentFile(),
                    corruptBackupName(main.getName() + suffix, ts));
            boolean moved = false;
            try {
                moved = f.renameTo(dest);
            } catch (Exception ignored) {
            }
            if (moved) {
                if (suffix.isEmpty()) {
                    backupPath = dest.getAbsolutePath();
                }
            } else {
                try {

                    f.delete();
                } catch (Exception ignored) {
                }
            }
        }
        return backupPath;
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
        db.execSQL(SQL_READING_TIME);
        db.execSQL(SQL_VIDEO_CONFIGS);
        db.execSQL(SQL_VIDEO_SITES);
        db.execSQL(SQL_VIDEO_FAVORITES);
        db.execSQL(SQL_WATCH_HISTORY);
        db.execSQL(SQL_EPISODE_PROGRESS);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {

            db.execSQL(SQL_REPLACE_RULES);
        }
        if (oldVersion < 3) {

            db.execSQL(SQL_DOWNLOADS);
            db.execSQL(SQL_DOWNLOADED_CHAPTERS);
        }
        if (oldVersion < 5) {

            addColumnIfMissing(db, "replace_rules", "group_name", "TEXT");
        }
        if (oldVersion < 4) {

            addColumnIfMissing(db, "sources", "health_status", "INTEGER DEFAULT 0");
            addColumnIfMissing(db, "sources", "health_ms", "INTEGER DEFAULT -1");
            addColumnIfMissing(db, "sources", "health_time", "INTEGER DEFAULT 0");
        }
        if (oldVersion < 6) {

            db.execSQL(SQL_READING_TIME);
        }
        if (oldVersion < 7) {

            addColumnIfMissing(db, "books", "last_read_anchor", "TEXT DEFAULT ''");
            addColumnIfMissing(db, "books", "local_kind", "INTEGER DEFAULT 0");
        }
        if (oldVersion < 8) {

            db.execSQL(SQL_VIDEO_CONFIGS);
            db.execSQL(SQL_VIDEO_SITES);
            db.execSQL(SQL_VIDEO_FAVORITES);
            db.execSQL(SQL_WATCH_HISTORY);
            db.execSQL(SQL_EPISODE_PROGRESS);
        }
    }

    private static void addColumnIfMissing(SQLiteDatabase db, String table,
                                           String column, String typeAndDefault) {
        android.database.Cursor c = db.rawQuery("PRAGMA table_info(" + table + ")", null);
        try {
            while (c.moveToNext()) {
                if (column.equals(c.getString(1))) {
                    return;
                }
            }
        } finally {
            c.close();
        }
        db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + column + " " + typeAndDefault);
    }

    @Override
    public void onDowngrade(SQLiteDatabase db, int oldVersion, int newVersion) {

    }
}
