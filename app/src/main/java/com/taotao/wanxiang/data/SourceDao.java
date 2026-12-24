package com.taotao.wanxiang.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.List;

public class SourceDao {

    public static class SourceRow {
        public String url;
        public String name;
        public String group;
        public boolean enabled;

        public String rawJson;

        public int healthStatus;

        public long healthMs = -1;

        public long healthTime;

        public SourceRow() {
        }
    }

    public static class HealthUpdate {
        public String url;
        public int statusCode;
        public long elapsedMs;
        public long checkedAt;

        public HealthUpdate(String url, int statusCode, long elapsedMs, long checkedAt) {
            this.url = url;
            this.statusCode = statusCode;
            this.elapsedMs = elapsedMs;
            this.checkedAt = checkedAt;
        }
    }

    public SourceDao(Context ctx) {

        new BookDao(ctx);
    }

    public List<SourceRow> listAll() {
        synchronized (BookDao.lock()) {
            List<SourceRow> out = new ArrayList<SourceRow>();
            Cursor c = null;
            try {
                c = BookDao.db().query("sources", null, null, null, null, null,
                        "add_time ASC");
                while (c.moveToNext()) {
                    out.add(fromCursor(c));
                }
            } catch (Exception e) {
                return new ArrayList<SourceRow>();
            } finally {
                BookDao.closeQuietly(c);
            }
            return out;
        }
    }

    public SourceRow getByUrl(String url) {
        synchronized (BookDao.lock()) {
            Cursor c = null;
            try {
                c = BookDao.db().query("sources", null, "source_url=?",
                        new String[]{url}, null, null, null);
                if (c.moveToFirst()) {
                    return fromCursor(c);
                }
                return null;
            } catch (Exception e) {
                return null;
            } finally {
                BookDao.closeQuietly(c);
            }
        }
    }

    public void upsert(SourceRow row) {
        if (row == null || row.url == null) {
            return;
        }
        synchronized (BookDao.lock()) {
            try {
                long addTime = System.currentTimeMillis();

                int healthStatus = row.healthStatus;
                long healthMs = row.healthMs;
                long healthTime = row.healthTime;
                Cursor c = null;
                try {
                    c = BookDao.db().query("sources", new String[]{"add_time",
                                    "health_status", "health_ms", "health_time"},
                            "source_url=?", new String[]{row.url}, null, null, null);
                    if (c.moveToFirst()) {
                        if (!c.isNull(0)) {
                            addTime = c.getLong(0);
                        }
                        healthStatus = c.getInt(1);
                        healthMs = c.getLong(2);
                        healthTime = c.getLong(3);
                    }
                } finally {
                    BookDao.closeQuietly(c);
                }
                ContentValues v = new ContentValues();
                v.put("source_url", row.url);
                v.put("name", row.name);
                v.put("group_name", row.group);
                v.put("enabled", row.enabled ? 1 : 0);
                v.put("raw_json", row.rawJson);
                v.put("add_time", addTime);
                v.put("health_status", healthStatus);
                v.put("health_ms", healthMs);
                v.put("health_time", healthTime);
                BookDao.db().insertWithOnConflict("sources", null, v,
                        SQLiteDatabase.CONFLICT_REPLACE);
            } catch (Exception ignored) {

            }
        }
    }

    public boolean setEnabled(String url, boolean enabled) {
        synchronized (BookDao.lock()) {
            try {
                ContentValues v = new ContentValues();
                v.put("enabled", enabled ? 1 : 0);
                return BookDao.db().update("sources", v, "source_url=?",
                        new String[]{url}) > 0;
            } catch (Exception ignored) {

                return false;
            }
        }
    }

    public int upsertAll(List<SourceRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return 0;
        }
        int ok = 0;
        synchronized (BookDao.lock()) {
            SQLiteDatabase d = null;
            try {
                d = BookDao.db();
                d.beginTransaction();
                for (SourceRow row : rows) {
                    if (row == null || row.url == null) {
                        continue;
                    }
                    try {
                        long addTime = System.currentTimeMillis();

                        boolean enabled = row.enabled;
                        int healthStatus = row.healthStatus;
                        long healthMs = row.healthMs;
                        long healthTime = row.healthTime;
                        Cursor c = null;
                        try {
                            c = d.query("sources", new String[]{"add_time",
                                            "health_status", "health_ms", "health_time",
                                            "enabled"},
                                    "source_url=?", new String[]{row.url},
                                    null, null, null);
                            if (c.moveToFirst()) {
                                if (!c.isNull(0)) {
                                    addTime = c.getLong(0);
                                }
                                healthStatus = c.getInt(1);
                                healthMs = c.getLong(2);
                                healthTime = c.getLong(3);
                                if (!c.isNull(4)) enabled = c.getInt(4) != 0;
                            }
                        } finally {
                            BookDao.closeQuietly(c);
                        }
                        ContentValues v = new ContentValues();
                        v.put("source_url", row.url);
                        v.put("name", row.name);
                        v.put("group_name", row.group);
                        v.put("enabled", enabled ? 1 : 0);
                        v.put("raw_json", row.rawJson);
                        v.put("add_time", addTime);
                        v.put("health_status", healthStatus);
                        v.put("health_ms", healthMs);
                        v.put("health_time", healthTime);

                        if (d.insertWithOnConflict("sources", null, v,
                                SQLiteDatabase.CONFLICT_REPLACE) != -1) {
                            ok++;
                        }
                    } catch (Exception ignored) {

                    }
                }
                d.setTransactionSuccessful();
            } catch (Exception ignored) {

            } finally {
                if (d != null && d.inTransaction()) {
                    d.endTransaction();
                }
            }
        }
        return ok;
    }

    public int updateHealthBatch(List<HealthUpdate> updates) {
        if (updates == null || updates.isEmpty()) {
            return 0;
        }
        int ok = 0;
        synchronized (BookDao.lock()) {
            SQLiteDatabase d = null;
            try {
                d = BookDao.db();
                d.beginTransaction();
                for (HealthUpdate u : updates) {
                    if (u == null || u.url == null) {
                        continue;
                    }
                    try {
                        ContentValues v = new ContentValues();
                        v.put("health_status", u.statusCode);
                        v.put("health_ms", u.elapsedMs);
                        v.put("health_time", u.checkedAt);
                        if (d.update("sources", v, "source_url=?",
                                new String[]{u.url}) > 0) {
                            ok++;
                        }
                    } catch (Exception ignored) {

                    }
                }
                d.setTransactionSuccessful();
            } catch (Exception ignored) {

            } finally {
                if (d != null && d.inTransaction()) {
                    d.endTransaction();
                }
            }
        }
        return ok;
    }

    public void delete(String url) {
        synchronized (BookDao.lock()) {
            try {
                BookDao.db().delete("sources", "source_url=?", new String[]{url});
            } catch (Exception ignored) {

            }
        }
    }

    public int count() {
        synchronized (BookDao.lock()) {
            Cursor c = null;
            try {
                c = BookDao.db().rawQuery("SELECT COUNT(*) FROM sources", null);
                if (c.moveToFirst()) {
                    return c.getInt(0);
                }
                return 0;
            } catch (Exception e) {
                return 0;
            } finally {
                BookDao.closeQuietly(c);
            }
        }
    }

    private static SourceRow fromCursor(Cursor c) {
        SourceRow r = new SourceRow();
        r.url = BookDao.getString(c, "source_url");
        r.name = BookDao.getString(c, "name");
        r.group = BookDao.getString(c, "group_name");
        r.enabled = BookDao.getInt(c, "enabled") != 0;
        r.rawJson = BookDao.getString(c, "raw_json");
        r.healthStatus = BookDao.getInt(c, "health_status");
        r.healthMs = BookDao.getLong(c, "health_ms");
        r.healthTime = BookDao.getLong(c, "health_time");
        return r;
    }
}
