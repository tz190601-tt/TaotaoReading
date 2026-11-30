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

        public SourceRow() {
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
                // 已存在同一 url 时保留其原 add_time，避免书源顺序被反复导入打乱
                Cursor c = null;
                try {
                    c = BookDao.db().query("sources", new String[]{"add_time"},
                            "source_url=?", new String[]{row.url}, null, null, null);
                    if (c.moveToFirst() && !c.isNull(0)) {
                        addTime = c.getLong(0);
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
                BookDao.db().insertWithOnConflict("sources", null, v,
                        SQLiteDatabase.CONFLICT_REPLACE);
            } catch (Exception ignored) {
                // 兜底不崩溃
            }
        }
    }

    /** 启用/禁用书源。 */
    public void setEnabled(String url, boolean enabled) {
        synchronized (BookDao.lock()) {
            try {
                ContentValues v = new ContentValues();
                v.put("enabled", enabled ? 1 : 0);
                BookDao.db().update("sources", v, "source_url=?", new String[]{url});
            } catch (Exception ignored) {
                // 兜底不崩溃
            }
        }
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
        return r;
    }
}
