package com.taotao.wanxiang.data;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.taotao.wanxiang.util.Json;
import com.taotao.wanxiang.util.Prefs;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class BackupStore {

    private BackupStore() {
    }

    private static SQLiteDatabase db(Context ctx) {
        return DbHelper.shared(ctx).getWritableDatabase();
    }

    public static Map<String, List<Map<String, Object>>> readAll(Context ctx) {
        SQLiteDatabase d = db(ctx);
        d.beginTransactionNonExclusive();
        try {
            Map<String, List<Map<String, Object>>> snapshot = readSnapshot(d);
            d.setTransactionSuccessful();
            return snapshot;
        } finally {
            d.endTransaction();
        }
    }

    private static Map<String, List<Map<String, Object>>> readSnapshot(SQLiteDatabase d) {
        Map<String, List<Map<String, Object>>> out =
                new LinkedHashMap<String, List<Map<String, Object>>>();
        Map<Long, String> bookIdentity = new LinkedHashMap<Long, String>();
        Map<Long, String> configIdentity = new LinkedHashMap<Long, String>();
        Map<Long, String> playlistName = new LinkedHashMap<Long, String>();
        Map<Long, String> trackKey = new LinkedHashMap<Long, String>();
        for (BackupLogic.Table t : BackupLogic.TABLES) {
            List<Map<String, Object>> rows = readTable(d, t);
            out.put(t.name, rows);
            if ("books".equals(t.name)) {
                for (Map<String, Object> row : rows) {
                    bookIdentity.put(BackupLogic.num(row, "_id"),
                            BackupLogic.bookIdentity(row));
                }
            } else if ("video_configs".equals(t.name)) {
                for (Map<String, Object> row : rows) {
                    configIdentity.put(BackupLogic.num(row, "_id"),
                            BackupLogic.configIdentity(row));
                }
            } else if ("music_playlists".equals(t.name)) {
                for (Map<String, Object> row : rows) {
                    playlistName.put(BackupLogic.num(row, "_id"),
                            BackupLogic.playlistIdentity(row));
                }
            } else if ("music_tracks".equals(t.name)) {
                for (Map<String, Object> row : rows) {
                    trackKey.put(BackupLogic.num(row, "_id"),
                            BackupLogic.str(row, "source_key"));
                }
            }
        }
        for (Map<String, Object> row : out.get("chapters")) {
            row.put("_book", bookIdentity.get(BackupLogic.num(row, "book_id")));
            row.remove("book_id");
        }
        for (Map<String, Object> row : out.get("bookmarks")) {
            row.put("_book", bookIdentity.get(BackupLogic.num(row, "book_id")));
            row.remove("book_id");
        }
        for (Map<String, Object> row : out.get("video_sites")) {
            row.put("_config", configIdentity.get(BackupLogic.num(row, "config_id")));
            row.remove("config_id");
        }
        for (Map<String, Object> row : out.get("music_playlist_items")) {
            row.put("_playlist",
                    playlistName.get(BackupLogic.num(row, "playlist_id")));
            row.put("_track", trackKey.get(BackupLogic.num(row, "track_id")));
            row.remove("playlist_id");
            row.remove("track_id");
        }
        return out;
    }

    private static List<Map<String, Object>> readTable(SQLiteDatabase d,
                                                       BackupLogic.Table t) {
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        StringBuilder cols = new StringBuilder();
        boolean hasId = false;
        for (String col : t.columns) {
            if (cols.length() > 0) cols.append(',');
            cols.append(col);
            if ("id".equals(col)) hasId = true;
        }
        if ("chapters".equals(t.name)) cols.append(",book_id");
        if ("bookmarks".equals(t.name)) cols.append(",book_id,id AS _id");
        if ("video_sites".equals(t.name)) cols.append(",config_id");
        if ("music_playlist_items".equals(t.name)) cols.append(",playlist_id,track_id");
        if (!hasId && ("books".equals(t.name) || "video_configs".equals(t.name)
                || "music_playlists".equals(t.name)
                || "music_tracks".equals(t.name))) {
            cols.append(",id AS _id");
        }
        Cursor c = null;
        try {
            c = d.rawQuery("SELECT " + cols + " FROM " + t.name
                    + " LIMIT " + (t.cap + 1), null);
            BackupLogic.checkRowCount(t, c.getCount());
            while (c.moveToNext()) {
                Map<String, Object> row = new LinkedHashMap<String, Object>();
                for (int i = 0; i < c.getColumnCount(); i++) {
                    String name = c.getColumnName(i);
                    int type = c.getType(i);
                    if (type == Cursor.FIELD_TYPE_NULL) {
                        row.put(name, null);
                    } else if (type == Cursor.FIELD_TYPE_INTEGER) {
                        row.put(name, c.getLong(i));
                    } else if (type == Cursor.FIELD_TYPE_FLOAT) {
                        row.put(name, c.getDouble(i));
                    } else {
                        row.put(name, c.getString(i));
                    }
                }
                rows.add(row);
            }
        } finally {
            if (c != null) c.close();
        }
        return rows;
    }

    public static String exportJson(Context ctx, String appVersion) {
        return Json.stringify(exportDocument(ctx, appVersion));
    }

    private static Map<String, Object> exportDocument(Context ctx, String appVersion) {
        Map<String, Object> mainPrefs = new LinkedHashMap<String, Object>(
                Prefs.sp(ctx).getAll());
        Map<String, Object> readerPrefs = new LinkedHashMap<String, Object>(
                ctx.getSharedPreferences("reader_settings", Context.MODE_PRIVATE)
                        .getAll());
        String shelfGroups = Prefs.getString(ctx, BackupLogic.SHELF_GROUPS_KEY, "");
        return BackupLogic.buildDocument(readAll(ctx),
                mainPrefs, readerPrefs, shelfGroups, System.currentTimeMillis(),
                appVersion, DbHelper.DB_VERSION);
    }

    public static void exportTo(Context ctx, String version, android.net.Uri destination)
            throws java.io.IOException {
        java.nio.file.Path temp = java.nio.file.Files.createTempFile(ctx.getCacheDir().toPath(), "backup-", ".tmp");
        try {
            try (java.io.OutputStream out = java.nio.file.Files.newOutputStream(temp)) {
                BackupStreams.write(exportDocument(ctx, version), out, BackupLogic.MAX_BYTES);
            }
            try (java.io.OutputStream out = ctx.getContentResolver().openOutputStream(destination, "wt")) {
                if (out == null) throw new java.io.IOException("无法写入所选文件");
                java.nio.file.Files.copy(temp, out);
            }
        } finally {
            java.nio.file.Files.deleteIfExists(temp);
        }
    }

    public static final class Preview {
        private Map<String, Object> document;
        public String summary;
        public long exportedAt;
        public String appVersion;
    }

    public static Preview preview(Context ctx, String json) {
        Map<String, Object> doc = BackupLogic.validate(Json.parse(json));
        Preview p = new Preview();
        p.document = doc;
        p.summary = BackupLogic.summaryLine(BackupLogic.plan(readAll(ctx), doc), doc);
        p.exportedAt = BackupLogic.num(doc, "exported_at");
        p.appVersion = Json.asString(doc.get("app_version"), "");
        return p;
    }

    public static final class Result {
        public int insert;
        public int update;
        public int skip;
        public int settings;
        int preservedParents;
        int unresolvedVideo;
        private final List<String> unsaved = new ArrayList<>();

        void recordSettings(String name, java.util.function.IntSupplier write) {
            try {
                int count = write.getAsInt();
                if (count >= 0) {
                    settings += count;
                    return;
                }
            } catch (RuntimeException ignored) {
            }
            unsaved.add(name);
        }

        public String summary() {
            if (!unsaved.isEmpty()) {
                return "数据已导入，以下内容未确认保存：" + String.join("、", unsaved);
            }
            String summary = "导入完成：新增 " + insert + "，更新 " + update + "，跳过 " + skip;
            if (preservedParents > 0) summary += "，保留本机目录或站点 " + preservedParents;
            if (unresolvedVideo > 0) summary += "，未匹配影视记录 " + unresolvedVideo;
            return summary;
        }
    }

    public static Result apply(Context ctx, String json) {
        return applyDocument(ctx, BackupLogic.validate(Json.parse(json)));
    }

    public static Result applyPreview(Context ctx, Preview preview) {
        return applyDocument(ctx, preview.document);
    }

    private static Result applyDocument(Context ctx, Map<String, Object> doc) {
        Result result = new Result();
        SQLiteDatabase d = db(ctx);
        Map<String, Long> bookIds;
        Map<String, String> positions;
        Set<Long> changedBooks = new HashSet<>();
        d.beginTransaction();
        try {
            Map<String, List<Map<String, Object>>> existing = readSnapshot(d);
            BackupLogic.Plan plan = BackupLogic.plan(existing, doc);
            result.skip = plan.totalSkip();
            result.preservedParents = plan.preservedParents;
            result.unresolvedVideo = plan.unresolvedVideo;
            bookIds = identityIds(existing.get("books"), "books");
            Map<String, Long> configIds = identityIds(existing.get("video_configs"), "video_configs");
            Map<String, Long> playlistIds = identityIds(existing.get("music_playlists"), "music_playlists");
            Map<String, Long> trackIds = identityIds(existing.get("music_tracks"), "music_tracks");
            for (BackupLogic.Action action : plan.actions) {
                BackupLogic.Table t = BackupLogic.table(action.table);
                ContentValues values = toValues(t, action.row, bookIds, configIds,
                        playlistIds, trackIds);
                if (values == null) {
                    result.skip++;
                    continue;
                }
                if (action.existing == null) {
                    long rowId = d.insertOrThrow(t.name, null, values);
                    if (rowId <= 0) {
                        throw new IllegalStateException(t.label + "写入失败，已取消导入");
                    }
                    result.insert++;
                    String identity = BackupLogic.identityOf(t.name, action.row);
                    if ("books".equals(t.name)) bookIds.put(identity, rowId);
                    if ("video_configs".equals(t.name)) configIds.put(identity, rowId);
                    if ("music_playlists".equals(t.name)) {
                        playlistIds.put(identity, rowId);
                    }
                    if ("music_tracks".equals(t.name)) trackIds.put(identity, rowId);
                } else {
                    StringBuilder where = new StringBuilder();
                    List<String> args = new ArrayList<String>();
                    for (String pk : t.pkColumns) {
                        if (where.length() > 0) where.append(" AND ");
                        where.append(pk).append("=?");
                        if ("id".equals(pk) && action.existing.containsKey("_id")) {
                            args.add(String.valueOf(
                                    BackupLogic.num(action.existing, "_id")));
                        } else if ("book_id".equals(pk) || "config_id".equals(pk)) {
                            args.add(values.getAsString(pk));
                        } else {
                            args.add(BackupLogic.str(action.existing, pk));
                        }
                    }
                    int changed = d.update(t.name, values, where.toString(),
                            args.toArray(new String[0]));
                    if (changed != 1) throw new IllegalStateException(t.label + "更新失败，已取消导入");
                    result.update++;
                }
                if ("books".equals(t.name)) changedBooks.add(bookIds.get(BackupLogic.bookIdentity(action.row)));
            }
            Map<String, Long> positionIds = new LinkedHashMap<>(bookIds);
            Set<String> seenBooks = new HashSet<>();
            for (Map<String, Object> row : existing.get("books")) {
                String key = BackupLogic.bookIdentity(row);
                if (!seenBooks.add(key)) positionIds.remove(key);
            }
            positions = ComicPositionBackup.remap(doc, positionIds);
            d.setTransactionSuccessful();
        } finally {
            d.endTransaction();
        }
        com.taotao.wanxiang.video.CmsPages.invalidate();
        Map<String, Object> settings = Json.asObject(doc.get("settings"));
        result.recordSettings("应用设置", () -> applyPrefs(Prefs.sp(ctx),
                Json.asObject(settings.get("main"))));
        if (!positions.isEmpty()) result.recordSettings("漫画进度", () -> {
            SharedPreferences prefs = Prefs.sp(ctx);
            SharedPreferences.Editor editor = prefs.edit();
            int count = 0;
            for (Map.Entry<String, String> e : positions.entrySet()) {
                String key = e.getKey();
                long id = Long.parseLong(key.substring(ComicPositionBackup.PREFIX.length(), key.lastIndexOf('_')));
                if (prefs.contains(key) && !changedBooks.contains(id)) continue;
                editor.putString(key, e.getValue());
                count++;
            }
            return count == 0 || editor.commit() ? count : -1;
        });
        result.recordSettings("阅读设置", () -> applyPrefs(ctx.getSharedPreferences(
                "reader_settings", Context.MODE_PRIVATE), Json.asObject(settings.get("reader"))));
        Map<String, Object> groups = Json.asObject(doc.get("shelf_groups"));
        if (!groups.isEmpty()) {
            result.recordSettings("书架分组", () -> {
                String current = Prefs.getString(ctx, BackupLogic.SHELF_GROUPS_KEY, "");
                String merged = BackupLogic.mergeShelfGroups(current, groups, bookIds);
                if (merged.equals(current)) return 0;
                return Prefs.putStringSync(ctx, BackupLogic.SHELF_GROUPS_KEY, merged) ? 1 : -1;
            });
        }
        return result;
    }

    private static Map<String, Long> identityIds(
            List<Map<String, Object>> rows, String table) {
        Map<String, Long> out = new LinkedHashMap<String, Long>();
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                String identity = BackupLogic.identityOf(table, row);
                long id = BackupLogic.num(row, "_id");
                if (!identity.isEmpty() && id > 0 && !out.containsKey(identity)) {
                    out.put(identity, id);
                }
            }
        }
        return out;
    }

    private static ContentValues toValues(BackupLogic.Table t,
            Map<String, Object> row, Map<String, Long> bookIds,
            Map<String, Long> configIds, Map<String, Long> playlistIds,
            Map<String, Long> trackIds) {
        ContentValues values = new ContentValues();
        for (String col : t.columns) {
            if (!row.containsKey(col)) continue;
            Object v = row.get(col);
            if (v == null) {
                values.putNull(col);
            } else if (v instanceof Boolean) {
                values.put(col, ((Boolean) v).booleanValue() ? 1 : 0);
            } else if (v instanceof Number) {
                Number n = (Number) v;
                if (col.endsWith("_db") || col.equals("rg_peak")) {
                    values.put(col, n.doubleValue());
                } else {
                    values.put(col, n.longValue());
                }
            } else {
                values.put(col, String.valueOf(v));
            }
        }
        if ("chapters".equals(t.name) || "bookmarks".equals(t.name)) {
            Long bookId = bookIds.get(BackupLogic.str(row, "_book"));
            if (bookId == null) return null;
            values.put("book_id", bookId);
        } else if ("video_sites".equals(t.name)) {
            Long configId = configIds.get(BackupLogic.str(row, "_config"));
            if (configId == null) return null;
            values.put("config_id", configId);
        } else if (BackupVideoLinks.isRecord(t.name)) {
            Long configId = configIds.get(BackupLogic.str(row, "_config"));
            String key = BackupLogic.str(row, "_site");
            if (configId == null || key.isEmpty()) {
                throw new IllegalStateException("影视站点关联失败，已取消导入");
            }
            values.put("site_key", configId + ":" + key);
        } else if ("music_playlist_items".equals(t.name)) {
            Long playlistId = playlistIds.get(BackupLogic.str(row, "_playlist"));
            Long trackId = trackIds.get(BackupLogic.str(row, "_track"));
            if (playlistId == null || trackId == null) return null;
            values.put("playlist_id", playlistId);
            values.put("track_id", trackId);
        }
        return values;
    }

    static int applyPrefs(SharedPreferences sp, Map<String, Object> encoded) {
        if (encoded.isEmpty()) return 0;
        SharedPreferences.Editor editor = sp.edit();
        int count = 0;
        for (Map.Entry<String, Object> e : encoded.entrySet()) {
            if (!BackupLogic.prefKeyAllowed(e.getKey())) continue;
            Map<String, Object> item = Json.asObject(e.getValue());
            String type = Json.asString(item.get("t"), "");
            Object v = item.get("v");
            if ("s".equals(type) && v instanceof String
                    && ((String) v).length()
                            <= BackupLogic.MAX_PREF_VALUE_LEN
                    && !BackupLogic.hasCredentialText((String) v)) {
                editor.putString(e.getKey(), (String) v);
                count++;
            } else if ("b".equals(type) && v instanceof Boolean) {
                editor.putBoolean(e.getKey(), (Boolean) v);
                count++;
            } else if ("i".equals(type) && v instanceof Number) {
                editor.putInt(e.getKey(), ((Number) v).intValue());
                count++;
            } else if ("l".equals(type) && v instanceof Number) {
                editor.putLong(e.getKey(), ((Number) v).longValue());
                count++;
            } else if ("f".equals(type) && v instanceof Number) {
                editor.putFloat(e.getKey(), ((Number) v).floatValue());
                count++;
            } else if ("ss".equals(type) && v instanceof List) {
                Set<String> set = new HashSet<String>();
                for (Object item2 : (List<?>) v) {
                    if (item2 == null || set.size() >= 1000) continue;
                    String s = String.valueOf(item2);
                    if (s.length() <= 500
                            && !BackupLogic.hasCredentialText(s)) {
                        set.add(s);
                    }
                }
                editor.putStringSet(e.getKey(), set);
                count++;
            }
        }
        return count == 0 || editor.commit() ? count : -1;
    }

    public static final class Snapshot {
        public final Map<String, List<Map<String, Object>>> rows =
                new LinkedHashMap<String, List<Map<String, Object>>>();
        public final Map<String, String> movedFiles =
                new LinkedHashMap<String, String>();

        public boolean isEmpty() {
            for (List<Map<String, Object>> list : rows.values()) {
                if (!list.isEmpty()) return false;
            }
            return movedFiles.isEmpty();
        }
    }

    public static Snapshot snapshot(Context ctx, String table, String where,
                                    String[] args) {
        Snapshot snap = new Snapshot();
        snap.rows.put(table, readRows(db(ctx), table, where, args));
        return snap;
    }

    public static void snapshotInto(Context ctx, Snapshot snap, String table,
                                    String where, String[] args) {
        snap.rows.put(table, readRows(db(ctx), table, where, args));
    }

    private static List<Map<String, Object>> readRows(SQLiteDatabase d,
            String table, String where, String[] args) {
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        Cursor c = null;
        try {
            c = d.query(table, null, where, args, null, null, null);
            while (c.moveToNext()) {
                Map<String, Object> row = new LinkedHashMap<String, Object>();
                for (int i = 0; i < c.getColumnCount(); i++) {
                    int type = c.getType(i);
                    if (type == Cursor.FIELD_TYPE_NULL) {
                        row.put(c.getColumnName(i), null);
                    } else if (type == Cursor.FIELD_TYPE_INTEGER) {
                        row.put(c.getColumnName(i), c.getLong(i));
                    } else if (type == Cursor.FIELD_TYPE_FLOAT) {
                        row.put(c.getColumnName(i), c.getDouble(i));
                    } else if (type == Cursor.FIELD_TYPE_BLOB) {
                        row.put(c.getColumnName(i), c.getBlob(i));
                    } else {
                        row.put(c.getColumnName(i), c.getString(i));
                    }
                }
                rows.add(row);
            }
        } finally {
            if (c != null) c.close();
        }
        return rows;
    }

    public static boolean moveToTrash(Context ctx, Snapshot snap, String path) {
        if (path == null || path.isEmpty()) return false;
        File src = new File(path);
        if (!src.isFile()) return false;
        File dir = new File(ctx.getCacheDir(), "undo-trash");
        if (!dir.exists() && !dir.mkdirs()) return false;
        File dest = new File(dir, System.nanoTime() + "-" + src.getName());
        if (!src.renameTo(dest)) return false;
        snap.movedFiles.put(path, dest.getAbsolutePath());
        return true;
    }

    public static boolean restore(Context ctx, Snapshot snap) {
        if (snap == null) return false;
        SQLiteDatabase d = db(ctx);
        boolean ok = true;
        d.beginTransaction();
        try {
            for (Map.Entry<String, List<Map<String, Object>>> e
                    : snap.rows.entrySet()) {
                for (Map<String, Object> row : e.getValue()) {
                    ContentValues values = new ContentValues();
                    for (Map.Entry<String, Object> col : row.entrySet()) {
                        Object v = col.getValue();
                        if (v == null) {
                            values.putNull(col.getKey());
                        } else if (v instanceof byte[]) {
                            values.put(col.getKey(), (byte[]) v);
                        } else if (v instanceof Double) {
                            values.put(col.getKey(), (Double) v);
                        } else if (v instanceof Number) {
                            values.put(col.getKey(), ((Number) v).longValue());
                        } else {
                            values.put(col.getKey(), String.valueOf(v));
                        }
                    }
                    long rowId = d.insertWithOnConflict(e.getKey(), null, values,
                            SQLiteDatabase.CONFLICT_IGNORE);
                    if (rowId <= 0) ok = false;
                }
            }
            if (!ok && snap.rows.containsKey("books")) return false;
            d.setTransactionSuccessful();
        } finally {
            d.endTransaction();
        }
        com.taotao.wanxiang.video.CmsPages.invalidate();
        return restoreFiles(snap) && ok;
    }

    static boolean restoreFiles(Snapshot snap) {
        boolean ok = true;
        java.util.Iterator<Map.Entry<String, String>> it =
                snap.movedFiles.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, String> e = it.next();
            File trash = new File(e.getValue());
            File dest = new File(e.getKey());
            if (!trash.isFile()) {
                ok = false;
                continue;
            }
            if (dest.exists()) {
                ok = false;
                continue;
            }
            File parent = dest.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            if (trash.renameTo(dest)) {
                it.remove();
            } else {
                ok = false;
            }
        }
        return ok;
    }

    public static void purge(Snapshot snap) {
        if (snap == null) return;
        for (String trashPath : snap.movedFiles.values()) {
            try {
                new File(trashPath).delete();
            } catch (Exception ignored) {
            }
        }
        snap.movedFiles.clear();
    }
}
