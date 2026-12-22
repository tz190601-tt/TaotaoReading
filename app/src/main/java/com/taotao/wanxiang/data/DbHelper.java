package com.taotao.wanxiang.data;

import android.content.Context;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.taotao.wanxiang.util.Prefs;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

public class DbHelper extends SQLiteOpenHelper {

    public static final String DB_NAME = "taotao.db";
    public static final int DB_VERSION = 9;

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


    private static final String SQL_MUSIC_TRACKS =
            "CREATE TABLE IF NOT EXISTS music_tracks("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "kind INTEGER DEFAULT 0,"
                    + "source_key TEXT UNIQUE,"
                    + "source_id TEXT,"
                    + "track_id TEXT,"
                    + "uri TEXT,"
                    + "title TEXT,"
                    + "artist TEXT,"
                    + "album TEXT,"
                    + "duration_ms INTEGER DEFAULT 0,"
                    + "cover_url TEXT,"
                    + "liked_at INTEGER DEFAULT 0,"
                    + "last_played_at INTEGER DEFAULT 0,"
                    + "add_time INTEGER DEFAULT 0,"
                    + "available INTEGER DEFAULT 1)";

    private static final String SQL_MUSIC_PLAYLISTS =
            "CREATE TABLE IF NOT EXISTS music_playlists("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "name TEXT,"
                    + "add_time INTEGER DEFAULT 0,"
                    + "update_time INTEGER DEFAULT 0)";

    private static final String SQL_MUSIC_PLAYLIST_ITEMS =
            "CREATE TABLE IF NOT EXISTS music_playlist_items("
                    + "playlist_id INTEGER,"
                    + "track_id INTEGER,"
                    + "sort_order INTEGER DEFAULT 0,"
                    + "PRIMARY KEY(playlist_id, track_id))";

    private static final String SQL_MUSIC_QUEUE =
            "CREATE TABLE IF NOT EXISTS music_queue("
                    + "entry_id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "track_id INTEGER,"
                    + "sort_order INTEGER DEFAULT 0)";

    private static final String SQL_MUSIC_PLAYBACK_STATE =
            "CREATE TABLE IF NOT EXISTS music_playback_state("
                    + "id INTEGER PRIMARY KEY CHECK(id=1),"
                    + "current_entry_id INTEGER DEFAULT -1,"
                    + "position_ms INTEGER DEFAULT 0,"
                    + "mode INTEGER DEFAULT 0,"
                    + "generation INTEGER DEFAULT 0,"
                    + "update_time INTEGER DEFAULT 0)";

    private static final String SQL_MUSIC_SOURCES =
            "CREATE TABLE IF NOT EXISTS music_sources("
                    + "id TEXT PRIMARY KEY,"
                    + "name TEXT,"
                    + "base_url TEXT,"
                    + "search TEXT,"
                    + "play TEXT,"
                    + "media_hosts TEXT,"
                    + "enabled INTEGER DEFAULT 1,"
                    + "sort_order INTEGER DEFAULT 0,"
                    + "config_url TEXT,"
                    + "add_time INTEGER DEFAULT 0,"
                    + "health_status INTEGER DEFAULT 0,"
                    + "health_time INTEGER DEFAULT 0)";

    private static void createMusicTables(SQLiteDatabase db) {
        db.execSQL(SQL_MUSIC_TRACKS);
        db.execSQL(SQL_MUSIC_PLAYLISTS);
        db.execSQL(SQL_MUSIC_PLAYLIST_ITEMS);
        db.execSQL(SQL_MUSIC_QUEUE);
        db.execSQL(SQL_MUSIC_PLAYBACK_STATE);
        db.execSQL(SQL_MUSIC_SOURCES);
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_music_tracks_last_played"
                + " ON music_tracks(last_played_at)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_music_tracks_liked"
                + " ON music_tracks(liked_at)");
    }

    public static final String PREF_KEY_CORRUPT_NOTICE = "db_corrupt_notice_pending";

    public static final String PREF_KEY_CORRUPT_BACKUP = "db_corrupt_backup_path";

    public static final String PREF_KEY_CORRUPT_STATE = "db_corrupt_backup_state";

    public static final String CORRUPT_STATE_BACKUP = "backup";

    public static final String CORRUPT_STATE_IN_PLACE = "in_place";

    public static final String CORRUPT_STATE_NONE = "none";

    private static DbHelper sharedInstance;

    public static synchronized DbHelper shared(Context context) {
        if (sharedInstance == null) {
            sharedInstance = new DbHelper(context);
        }
        return sharedInstance;
    }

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
                BackupResult result = backupCorruptFiles(path, System.currentTimeMillis());
                Prefs.putStringSync(app, PREF_KEY_CORRUPT_BACKUP,
                        result.backupPath == null ? "" : result.backupPath);
                Prefs.putStringSync(app, PREF_KEY_CORRUPT_STATE, result.state());
                Prefs.putBoolSync(app, PREF_KEY_CORRUPT_NOTICE, true);
            } catch (Exception ignored) {

            }
        }
    }

    static String corruptBackupName(String fileName, long ts) {
        return fileName + ".corrupt-" + ts;
    }

    interface FileMover {
        boolean rename(File src, File dest);

        boolean copy(File src, File dest);
    }

    static final class BackupResult {
        String backupPath;
        boolean mainPreserved;
        boolean mainLeftInPlace;

        String state() {
            if (mainPreserved) return CORRUPT_STATE_BACKUP;
            if (mainLeftInPlace) return CORRUPT_STATE_IN_PLACE;
            return CORRUPT_STATE_NONE;
        }
    }

    private static final FileMover DEFAULT_MOVER = new FileMover() {
        @Override public boolean rename(File src, File dest) {
            try {
                return src.renameTo(dest);
            } catch (Exception e) {
                return false;
            }
        }

        @Override public boolean copy(File src, File dest) {
            try (InputStream in = new FileInputStream(src);
                 OutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                out.flush();
            } catch (Exception e) {
                return false;
            }
            return dest.isFile() && dest.length() == src.length();
        }
    };

    static BackupResult backupCorruptFiles(String path, long ts) {
        return backupCorruptFiles(path, ts, DEFAULT_MOVER);
    }

    static BackupResult backupCorruptFiles(String path, long ts, FileMover mover) {
        BackupResult result = new BackupResult();
        if (path == null || path.isEmpty() || ":memory:".equals(path)) {
            return result;
        }
        File main = new File(path);
        String[] suffixes = {"", "-wal", "-shm", "-journal"};
        for (String suffix : suffixes) {
            File f = new File(path + suffix);
            if (!f.exists()) {
                continue;
            }
            File dest = new File(main.getParentFile(),
                    corruptBackupName(main.getName() + suffix, ts));
            boolean preserved = false;
            if (mover.rename(f, dest) && dest.isFile()) {
                preserved = true;
            } else if (mover.copy(f, dest) && dest.isFile()
                    && dest.length() == f.length()) {
                preserved = true;
                try {
                    f.delete();
                } catch (Exception ignored) {
                }
            }
            if (suffix.isEmpty()) {
                if (preserved) {
                    result.mainPreserved = true;
                    result.backupPath = dest.getAbsolutePath();
                } else {
                    result.mainLeftInPlace = f.exists();
                }
            }
        }
        return result;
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
        createMusicTables(db);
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
        if (oldVersion < 9) {

            createMusicTables(db);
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
