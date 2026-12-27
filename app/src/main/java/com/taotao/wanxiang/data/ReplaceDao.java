package com.taotao.wanxiang.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.taotao.wanxiang.util.ReplaceRules;

import java.util.ArrayList;
import java.util.List;

public class ReplaceDao {

    public static final class InsertResult {
        public final int ok;
        public final int failed;

        InsertResult(int ok, int failed) {
            this.ok = ok;
            this.failed = failed;
        }
    }

    static int countFailed(int total, int ok) {
        return Math.max(0, total - ok);
    }

    public ReplaceDao(Context ctx) {

        new BookDao(ctx);
    }

    public List<ReplaceRules.Rule> enabledRules() {
        synchronized (BookDao.lock()) {
            try (Cursor c = BookDao.db().query("replace_rules",
                    new String[]{"name", "pattern", "replacement"}, "enabled <> 0",
                    null, null, null, "id ASC")) {
                List<ReplaceRules.Rule> out = new ArrayList<>(c.getCount());
                while (c.moveToNext()) {
                    out.add(new ReplaceRules.Rule(c.getString(0), c.getString(1), c.getString(2), true));
                }
                return out;
            } catch (Exception e) {
                return new ArrayList<>();
            }
        }
    }

    public List<ReplaceRule> listAll() {
        synchronized (BookDao.lock()) {
            List<ReplaceRule> out = new ArrayList<ReplaceRule>();
            Cursor c = null;
            try {
                c = BookDao.db().query("replace_rules", null, null, null,
                        null, null, "id ASC");
                while (c.moveToNext()) {
                    ReplaceRule r = new ReplaceRule();
                    r.id = BookDao.getLong(c, "id");
                    r.name = BookDao.getString(c, "name");
                    r.pattern = BookDao.getString(c, "pattern");
                    r.replacement = BookDao.getString(c, "replacement");
                    r.enabled = BookDao.getInt(c, "enabled") != 0;
                    r.group = BookDao.getString(c, "group_name");
                    out.add(r);
                }
            } catch (Exception e) {
                return new ArrayList<ReplaceRule>();
            } finally {
                BookDao.closeQuietly(c);
            }
            return out;
        }
    }

    public long insert(ReplaceRule rule) {
        if (rule == null) {
            return -1;
        }
        synchronized (BookDao.lock()) {
            try {
                long id = BookDao.db().insert("replace_rules", null, toValues(rule));
                if (id > 0) {
                    rule.id = id;
                }
                return id;
            } catch (Exception e) {
                return -1;
            }
        }
    }

    public int insertAll(List<ReplaceRule> rules) {
        return insertAllWithResult(rules).ok;
    }

    public InsertResult insertAllWithResult(List<ReplaceRule> rules) {
        if (rules == null || rules.isEmpty()) {
            return new InsertResult(0, 0);
        }
        int total = 0;
        for (ReplaceRule rule : rules) {
            if (rule != null) {
                total++;
            }
        }
        int ok = 0;
        boolean committed = false;
        synchronized (BookDao.lock()) {
            SQLiteDatabase db = null;
            try {
                db = BookDao.db();
                db.beginTransaction();
                for (ReplaceRule rule : rules) {
                    if (rule == null) {
                        continue;
                    }
                    try {
                        long id = db.insert("replace_rules", null, toValues(rule));
                        if (id > 0) {
                            rule.id = id;
                            ok++;
                        }
                    } catch (Exception ignored) {

                    }
                }
                db.setTransactionSuccessful();
                committed = true;
            } catch (Exception ignored) {

            } finally {
                if (db != null && db.inTransaction()) {
                    db.endTransaction();
                }
            }
        }
        if (!committed) {
            ok = 0;
        }
        return new InsertResult(ok, countFailed(total, ok));
    }

    public boolean update(ReplaceRule rule) {
        if (rule == null) {
            return false;
        }
        synchronized (BookDao.lock()) {
            try {
                return BookDao.db().update("replace_rules", toValues(rule), "id=?",
                        new String[]{String.valueOf(rule.id)}) > 0;
            } catch (Exception ignored) {

                return false;
            }
        }
    }

    public int updateAll(List<ReplaceRule> rules) {
        if (rules == null || rules.isEmpty()) {
            return 0;
        }
        int ok = 0;
        synchronized (BookDao.lock()) {
            SQLiteDatabase db = null;
            try {
                db = BookDao.db();
                db.beginTransaction();
                for (ReplaceRule rule : rules) {
                    if (rule == null) {
                        continue;
                    }
                    if (db.update("replace_rules", toValues(rule), "id=?",
                            new String[]{String.valueOf(rule.id)}) > 0) {
                        ok++;
                    }
                }
                db.setTransactionSuccessful();
            } catch (Exception ignored) {

            } finally {
                if (db != null && db.inTransaction()) {
                    db.endTransaction();
                }
            }
        }
        return ok;
    }

    public boolean delete(long id) {
        synchronized (BookDao.lock()) {
            try {
                return BookDao.db().delete("replace_rules", "id=?",
                        new String[]{String.valueOf(id)}) > 0;
            } catch (Exception ignored) {

                return false;
            }
        }
    }

    public boolean deleteAll(List<ReplaceRule> rules) {
        if (rules == null || rules.isEmpty()) {
            return true;
        }
        synchronized (BookDao.lock()) {
            SQLiteDatabase db = null;
            try {
                db = BookDao.db();
                db.beginTransaction();
                for (ReplaceRule rule : rules) {
                    if (rule != null) {
                        db.delete("replace_rules", "id=?", new String[]{String.valueOf(rule.id)});
                    }
                }
                db.setTransactionSuccessful();
                return true;
            } catch (Exception e) {
                return false;
            } finally {
                if (db != null && db.inTransaction()) {
                    db.endTransaction();
                }
            }
        }
    }

    private static ContentValues toValues(ReplaceRule r) {
        ContentValues v = new ContentValues();
        v.put("name", r.name);
        v.put("pattern", r.pattern);
        v.put("replacement", r.replacement);
        v.put("enabled", r.enabled ? 1 : 0);
        v.put("group_name", r.group);
        return v;
    }
}
