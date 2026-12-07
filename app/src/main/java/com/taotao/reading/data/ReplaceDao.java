package com.taotao.reading.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.taotao.reading.util.ReplaceRules;

import java.util.ArrayList;
import java.util.List;

/**
 * 全局净化规则 DAO（replace_rules 表）。
 * 与 BookDao/ContentCache 共用 DbHelper 单例与静态锁；异常一律兜底，不向上抛。
 * id 升序即规则的应用顺序。
 */
public class ReplaceDao {

    public ReplaceDao(Context ctx) {
        // 确保 DbHelper 单例已初始化（与 BookDao 共用）
        new BookDao(ctx);
    }

    /** 仅启用的规则，按 id 升序（= 应用顺序），转换为引擎 Rule。 */
    public List<ReplaceRules.Rule> enabledRules() {
        List<ReplaceRules.Rule> out = new ArrayList<ReplaceRules.Rule>();
        for (ReplaceRule r : listAll()) {
            if (r.enabled) {
                out.add(new ReplaceRules.Rule(r.name, r.pattern, r.replacement, true));
            }
        }
        return out;
    }

    /** 全部规则，按 id 升序。 */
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

    /** 插入规则，成功后回填 rule.id 并返回；失败返回 -1。 */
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

    /**
     * 批量插入（单事务版，供批量导入）：语义与逐条 {@link #insert} 一致
     * （成功回填 rule.id、单行失败跳过计数），整批只提交一次（v1.5.1）。
     * 注意这是「部分提交」语义：失败行跳过、其余行照常提交，不是全有全无；
     * 调用方须按返回计数判断是否全量成功（v2.0.1 注释纠偏）。
     *
     * @return 成功插入的行数
     */
    public int insertAll(List<ReplaceRule> rules) {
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
                    try {
                        long id = db.insert("replace_rules", null, toValues(rule));
                        if (id > 0) {
                            rule.id = id;
                            ok++;
                        }
                    } catch (Exception ignored) {
                        // 单行失败跳过，与逐条 insert 返回 -1 的语义一致
                    }
                }
                db.setTransactionSuccessful();
            } catch (Exception ignored) {
                // 兜底不崩溃
            } finally {
                if (db != null && db.inTransaction()) {
                    db.endTransaction();
                }
            }
        }
        return ok;
    }

    /** 按 rule.id 更新整行。v2.0.1：返回成败——原 void 版吞异常，UI 侧的
     * 失败回滚分支永远触发不了，开关/保存会假报成功。 */
    public boolean update(ReplaceRule rule) {
        if (rule == null) {
            return false;
        }
        synchronized (BookDao.lock()) {
            try {
                return BookDao.db().update("replace_rules", toValues(rule), "id=?",
                        new String[]{String.valueOf(rule.id)}) > 0;
            } catch (Exception ignored) {
                // 兜底不崩溃
                return false;
            }
        }
    }

    /** 按 id 删除规则。v2.0.1：返回成败（同 update 的理由）。 */
    public boolean delete(long id) {
        synchronized (BookDao.lock()) {
            try {
                return BookDao.db().delete("replace_rules", "id=?",
                        new String[]{String.valueOf(id)}) > 0;
            } catch (Exception ignored) {
                // 兜底不崩溃
                return false;
            }
        }
    }

    /** 在同一事务中删除一组规则；全部成功才提交。 */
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
        return v;
    }
}
