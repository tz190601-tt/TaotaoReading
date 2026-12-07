package com.taotao.reading.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.List;

/**
 * 书源 DAO（sources 表）。与 BookDao 共用同一个 DbHelper 单例与静态锁。
 * 查询异常兜底返回空列表/null/0，不向上抛。
 */
public class SourceDao {

    /** 书源行模型。 */
    public static class SourceRow {
        public String url;
        public String name;
        public String group;
        public boolean enabled;
        /** 书源的原始 JSON 文本（Legado 格式整条）。 */
        public String rawJson;
        /** 书源体检状态代码（v1.9.0，见 SourceHealth：0=未体检 1=正常 2=慢 3=失效）。 */
        public int healthStatus;
        /** 书源体检探测耗时（毫秒）；-1 表示无记录。 */
        public long healthMs = -1;
        /** 书源体检检查时间（毫秒时间戳）；0 表示从未体检。 */
        public long healthTime;

        public SourceRow() {
        }
    }

    /** 一条体检结果（供 {@link #updateHealthBatch} 批量落库）。 */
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
        // 确保 DbHelper 单例已初始化（与 BookDao 共用）
        new BookDao(ctx);
    }

    /** 全部书源，按添加时间升序。 */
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

    /** 按 source_url 取书源，无则 null。 */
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

    /**
     * 插入或覆盖书源（以 url 为主键）。已存在同一 url 时保留其原 add_time，
     * 避免书源顺序被反复导入打乱。
     */
    public void upsert(SourceRow row) {
        if (row == null || row.url == null) {
            return;
        }
        synchronized (BookDao.lock()) {
            try {
                long addTime = System.currentTimeMillis();
                // 已存在同一 url 时保留其原 add_time 与体检结果，避免书源顺序
                // 被反复导入打乱、体检标记被重新导入洗掉（CONFLICT_REPLACE
                // 是整行替换，不带过来的列会回默认值）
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
                // 兜底不崩溃
            }
        }
    }

    /**
     * 启用/禁用书源。
     *
     * @return true 表示已落库（影响行数 &gt; 0）；false 表示失败或源不存在。
     *         v1.5.1 由 void 改 boolean：调用方（书源开关）据此在失败时
     *         回滚界面态，避免界面与数据库不一致（规则开关已有同款回滚）。
     */
    public boolean setEnabled(String url, boolean enabled) {
        synchronized (BookDao.lock()) {
            try {
                ContentValues v = new ContentValues();
                v.put("enabled", enabled ? 1 : 0);
                return BookDao.db().update("sources", v, "source_url=?",
                        new String[]{url}) > 0;
            } catch (Exception ignored) {
                // 兜底不崩溃
                return false;
            }
        }
    }

    /**
     * 批量 upsert（单事务版，供批量导入）：语义与逐条 {@link #upsert} 一致
     * （已存在 url 保留原 add_time、坏行跳过不影响其余行），但整批只提交
     * 一次，避免逐条 autocommit 的 IO 往返（v1.5.1）。
     *
     * @return 成功写入的行数
     */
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
                        // 同 upsert：保留原 add_time 与体检结果
                        int healthStatus = row.healthStatus;
                        long healthMs = row.healthMs;
                        long healthTime = row.healthTime;
                        Cursor c = null;
                        try {
                            c = d.query("sources", new String[]{"add_time",
                                            "health_status", "health_ms", "health_time"},
                                    "source_url=?", new String[]{row.url},
                                    null, null, null);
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
                        // v2.0.1：检查返回值再计数，-1（失败）不再虚报成功行数
                        if (d.insertWithOnConflict("sources", null, v,
                                SQLiteDatabase.CONFLICT_REPLACE) != -1) {
                            ok++;
                        }
                    } catch (Exception ignored) {
                        // 单行失败跳过，与逐条 upsert 的兜底语义一致
                    }
                }
                d.setTransactionSuccessful();
            } catch (Exception ignored) {
                // 兜底不崩溃
            } finally {
                if (d != null && d.inTransaction()) {
                    d.endTransaction();
                }
            }
        }
        return ok;
    }

    /**
     * 批量落库体检结果（v1.9.0）：单事务一次提交，坏行跳过不影响其余行；
     * 只更新 health 三列，不动 enabled 等其他字段——体检只标记、绝不禁用源。
     *
     * @return 成功更新的行数
     */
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
                        // 单行失败跳过
                    }
                }
                d.setTransactionSuccessful();
            } catch (Exception ignored) {
                // 兜底不崩溃
            } finally {
                if (d != null && d.inTransaction()) {
                    d.endTransaction();
                }
            }
        }
        return ok;
    }

    /** 删除书源。 */
    public void delete(String url) {
        synchronized (BookDao.lock()) {
            try {
                BookDao.db().delete("sources", "source_url=?", new String[]{url});
            } catch (Exception ignored) {
                // 兜底不崩溃
            }
        }
    }

    /** 书源总数。 */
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
