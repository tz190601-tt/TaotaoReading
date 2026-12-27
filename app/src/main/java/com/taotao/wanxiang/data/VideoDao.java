package com.taotao.wanxiang.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.taotao.wanxiang.util.Json;
import com.taotao.wanxiang.video.EpisodeProgress;
import com.taotao.wanxiang.video.ParseService;
import com.taotao.wanxiang.video.VideoConfig;
import com.taotao.wanxiang.video.CmsPages;
import com.taotao.wanxiang.video.VideoSite;
import com.taotao.wanxiang.video.VodItem;
import com.taotao.wanxiang.video.WatchEntry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class VideoDao {

    public VideoDao(Context ctx) {
        new BookDao(ctx);
    }

    private ContentValues configValues(String name, String source, String rawJson,
                                       List<ParseService> parses) {
        ContentValues cv = new ContentValues();
        cv.put("name", name == null ? "" : name);
        cv.put("source", source == null ? "" : source);
        cv.put("raw_json", rawJson == null ? "" : rawJson);
        cv.put("parses_json", parsesToJson(parses));
        cv.put("add_time", System.currentTimeMillis());
        return cv;
    }

    private void replaceSitesLocked(SQLiteDatabase db, long configId,
                                    List<VideoSite> sites) {
        db.delete("video_sites", "config_id=?",
                new String[]{String.valueOf(configId)});
        List<String> validSiteKeys = new ArrayList<>();
        for (VideoSite site : sites) {
            site.configId = configId;
            validSiteKeys.add(site.siteKey());
            long rowId = db.insertWithOnConflict("video_sites", null,
                    siteValues(site), SQLiteDatabase.CONFLICT_REPLACE);
            if (rowId < 0) {
                throw new IllegalStateException("站点写入失败: " + site.siteKey());
            }
        }
        deleteOrphanVideoRows(db, configId, validSiteKeys);
    }

    public long insertConfigWithSites(String name, String source, String rawJson,
                                      List<ParseService> parses,
                                      List<VideoSite> sites) {
        synchronized (BookDao.lock()) {
            SQLiteDatabase db = BookDao.db();
            db.beginTransaction();
            try {
                long configId = db.insert("video_configs", null,
                        configValues(name, source, rawJson, parses));
                if (configId < 0) {
                    throw new IllegalStateException("配置写入失败");
                }
                replaceSitesLocked(db, configId, sites);
                db.setTransactionSuccessful();
                return configId;
            } finally {
                db.endTransaction();
                CmsPages.invalidate();
            }
        }
    }

    public int countConfigSites(long configId) {
        synchronized (BookDao.lock()) {
            Cursor c = null;
            try {
                c = BookDao.db().rawQuery(
                        "SELECT COUNT(*) FROM video_sites WHERE config_id=?",
                        new String[]{String.valueOf(configId)});
                return c.moveToFirst() ? c.getInt(0) : 0;
            } finally {
                BookDao.closeQuietly(c);
            }
        }
    }

    public void replaceConfigSites(long configId, List<VideoSite> sites) {
        synchronized (BookDao.lock()) {
            SQLiteDatabase db = BookDao.db();
            db.beginTransaction();
            try {
                replaceSitesLocked(db, configId, sites);
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
                CmsPages.invalidate();
            }
        }
    }

    public void upsertConfigSites(long configId, List<VideoSite> sites) {
        synchronized (BookDao.lock()) {
            SQLiteDatabase db = BookDao.db();
            db.beginTransaction();
            try {
                for (VideoSite site : sites) {
                    site.configId = configId;
                    Cursor c = null;
                    try {
                        c = db.query("video_sites",
                                new String[]{"enabled", "health_status",
                                        "health_ms", "health_time",
                                        "https_state", "effective_api",
                                        "search_supported", "api"},
                                "config_id=? AND key=?",
                                new String[]{String.valueOf(configId), site.key},
                                null, null, null);
                        if (c.moveToFirst()) {
                            site.enabled = c.getInt(0) != 0;
                            site.healthStatus = c.getInt(1);
                            site.healthMs = c.getInt(2);
                            site.healthTime = c.getLong(3);
                            String oldApi = c.isNull(7) ? "" : c.getString(7);
                            String newApi = site.api == null ? "" : site.api;
                            if (oldApi.equals(newApi)) {
                                site.httpsState = c.getInt(4);
                                site.effectiveApi = c.isNull(5) ? "" : c.getString(5);
                                site.searchSupported = c.getInt(6);
                            } else {
                                site.httpsState = VideoSite.HTTPS_UNKNOWN;
                                site.effectiveApi = "";
                                site.searchSupported = -1;
                            }
                        }
                    } finally {
                        BookDao.closeQuietly(c);
                    }
                    long rowId = db.insertWithOnConflict("video_sites", null,
                            siteValues(site), SQLiteDatabase.CONFLICT_REPLACE);
                    if (rowId < 0) {
                        throw new IllegalStateException(
                                "站点写入失败: " + site.siteKey());
                    }
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
                CmsPages.invalidate();
            }
        }
    }

    public void updateConfigRaw(long configId, String name, String rawJson,
                                List<ParseService> parses) {
        synchronized (BookDao.lock()) {
            ContentValues cv = new ContentValues();
            if (name != null && !name.trim().isEmpty()) {
                cv.put("name", name.trim());
            }
            cv.put("raw_json", rawJson == null ? "" : rawJson);
            cv.put("parses_json", parsesToJson(parses));
            cv.put("add_time", System.currentTimeMillis());
            BookDao.db().update("video_configs", cv, "id=?",
                    new String[]{String.valueOf(configId)});
            CmsPages.invalidate();
        }
    }

    public List<VideoConfig> listConfigs() {
        synchronized (BookDao.lock()) {
            List<VideoConfig> out = new ArrayList<>();
            Cursor c = null;
            try {
                c = BookDao.db().query("video_configs", null, null, null, null, null,
                        "add_time ASC");
                while (c.moveToNext()) {
                    out.add(configFromCursor(c));
                }
            } catch (Exception e) {
                return new ArrayList<>();
            } finally {
                BookDao.closeQuietly(c);
            }
            return out;
        }
    }

    public int removeBuiltinConfigs() {
        synchronized (BookDao.lock()) {
            List<VideoConfig> configs = listConfigsLocked();
            List<Long> builtinIds = new ArrayList<>();
            for (VideoConfig config : configs) {
                if (com.taotao.wanxiang.video.BuiltinRemovalLogic
                        .isBuiltinSource(config.source)) {
                    builtinIds.add(config.id);
                }
            }
            if (builtinIds.isEmpty()) {
                return 0;
            }
            List<VideoSite> builtinSites = new ArrayList<>();
            List<VideoSite> userSites = new ArrayList<>();
            for (VideoSite site : listAllSitesLocked()) {
                if (builtinIds.contains(site.configId)) {
                    builtinSites.add(site);
                } else {
                    userSites.add(site);
                }
            }
            Map<String, String> remap = com.taotao.wanxiang.video.BuiltinRemovalLogic
                    .remapTargets(builtinSites, userSites);
            SQLiteDatabase db = BookDao.db();
            db.beginTransaction();
            try {
                String[] tables = {"video_favorites", "watch_history", "episode_progress"};
                for (Map.Entry<String, String> e : remap.entrySet()) {
                    for (String table : tables) {
                        db.execSQL("UPDATE OR IGNORE " + table
                                + " SET site_key=? WHERE site_key=?",
                                new Object[]{e.getValue(), e.getKey()});
                    }
                }
                for (long configId : builtinIds) {
                    db.delete("video_sites", "config_id=?",
                            new String[]{String.valueOf(configId)});
                    db.delete("video_configs", "id=?",
                            new String[]{String.valueOf(configId)});
                    deleteOrphanVideoRows(db, configId, new ArrayList<>());
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
                CmsPages.invalidate();
            }
            return builtinIds.size();
        }
    }

    private List<VideoConfig> listConfigsLocked() {
        List<VideoConfig> out = new ArrayList<>();
        Cursor c = null;
        try {
            c = BookDao.db().query("video_configs", null, null, null, null, null,
                    "add_time ASC");
            while (c.moveToNext()) {
                out.add(configFromCursor(c));
            }
        } catch (Exception e) {
            return new ArrayList<>();
        } finally {
            BookDao.closeQuietly(c);
        }
        return out;
    }

    private List<VideoSite> listAllSitesLocked() {
        List<VideoSite> out = new ArrayList<>();
        Cursor c = null;
        try {
            c = BookDao.db().query("video_sites", null, null, null, null, null,
                    "config_id ASC, rowid ASC");
            while (c.moveToNext()) {
                out.add(siteFromCursor(c));
            }
        } catch (Exception e) {
            return new ArrayList<>();
        } finally {
            BookDao.closeQuietly(c);
        }
        return out;
    }

    public VideoConfig getConfig(long configId) {
        synchronized (BookDao.lock()) {
            Cursor c = null;
            try {
                c = BookDao.db().query("video_configs", null, "id=?",
                        new String[]{String.valueOf(configId)}, null, null, null);
                if (c.moveToFirst()) {
                    return configFromCursor(c);
                }
                return null;
            } catch (Exception e) {
                return null;
            } finally {
                BookDao.closeQuietly(c);
            }
        }
    }

    public void deleteConfig(long configId) {
        synchronized (BookDao.lock()) {
            SQLiteDatabase db = BookDao.db();
            db.beginTransaction();
            try {
                db.delete("video_sites", "config_id=?",
                        new String[]{String.valueOf(configId)});
                db.delete("video_configs", "id=?",
                        new String[]{String.valueOf(configId)});
                deleteOrphanVideoRows(db, configId, new ArrayList<>());
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
                CmsPages.invalidate();
            }
        }
    }

    private static void deleteOrphanVideoRows(SQLiteDatabase db, long configId,
            List<String> validSiteKeys) {
        String prefix = configId + ":%";
        String[] tables = {"video_favorites", "watch_history", "episode_progress"};
        for (String table : tables) {
            if (validSiteKeys.isEmpty()) {
                db.delete(table, "site_key LIKE ?", new String[]{prefix});
            } else {
                StringBuilder where = new StringBuilder("site_key LIKE ? AND site_key NOT IN (");
                String[] args = new String[validSiteKeys.size() + 1];
                args[0] = prefix;
                for (int i = 0; i < validSiteKeys.size(); i++) {
                    if (i > 0) {
                        where.append(',');
                    }
                    where.append('?');
                    args[i + 1] = validSiteKeys.get(i);
                }
                where.append(')');
                db.delete(table, where.toString(), args);
            }
        }
    }

    public List<VideoSite> listAllSites() {
        synchronized (BookDao.lock()) {
            List<VideoSite> out = new ArrayList<>();
            Cursor c = null;
            try {
                c = BookDao.db().query("video_sites", null, null, null, null, null,
                        "config_id ASC, rowid ASC");
                while (c.moveToNext()) {
                    out.add(siteFromCursor(c));
                }
            } catch (Exception e) {
                return new ArrayList<>();
            } finally {
                BookDao.closeQuietly(c);
            }
            return out;
        }
    }

    public VideoSite getSite(String siteKey) {
        if (siteKey == null) {
            return null;
        }
        int colon = siteKey.indexOf(':');
        if (colon <= 0) {
            return null;
        }
        long configId;
        try {
            configId = Long.parseLong(siteKey.substring(0, colon));
        } catch (NumberFormatException e) {
            return null;
        }
        String key = siteKey.substring(colon + 1);
        synchronized (BookDao.lock()) {
            Cursor c = null;
            try {
                c = BookDao.db().query("video_sites", null, "config_id=? AND key=?",
                        new String[]{String.valueOf(configId), key}, null, null, null);
                if (c.moveToFirst()) {
                    return siteFromCursor(c);
                }
                return null;
            } catch (Exception e) {
                return null;
            } finally {
                BookDao.closeQuietly(c);
            }
        }
    }

    public void setSiteEnabled(VideoSite site, boolean enabled) {
        synchronized (BookDao.lock()) {
            ContentValues cv = new ContentValues();
            cv.put("enabled", enabled ? 1 : 0);
            BookDao.db().update("video_sites", cv, "config_id=? AND key=?",
                    new String[]{String.valueOf(site.configId), site.key});
            site.enabled = enabled;
        }
    }

    public void updateHttpsState(VideoSite site) {
        synchronized (BookDao.lock()) {
            ContentValues cv = new ContentValues();
            cv.put("https_state", site.httpsState);
            cv.put("effective_api", site.effectiveApi == null ? "" : site.effectiveApi);
            BookDao.db().update("video_sites", cv, "config_id=? AND key=?",
                    new String[]{String.valueOf(site.configId), site.key});
        }
    }

    public void updateHealth(VideoSite site) {
        synchronized (BookDao.lock()) {
            ContentValues cv = new ContentValues();
            cv.put("health_status", site.healthStatus);
            cv.put("health_ms", site.healthMs);
            cv.put("health_time", site.healthTime);
            BookDao.db().update("video_sites", cv, "config_id=? AND key=?",
                    new String[]{String.valueOf(site.configId), site.key});
        }
    }

    public void updateSearchSupported(VideoSite site) {
        synchronized (BookDao.lock()) {
            ContentValues cv = new ContentValues();
            cv.put("search_supported", site.searchSupported);
            BookDao.db().update("video_sites", cv, "config_id=? AND key=?",
                    new String[]{String.valueOf(site.configId), site.key});
        }
    }

    public boolean toggleFavorite(String siteKey, VodItem item) {
        synchronized (BookDao.lock()) {
            if (isFavoriteLocked(siteKey, item.id)) {
                BookDao.db().delete("video_favorites", "site_key=? AND vod_id=?",
                        new String[]{siteKey, item.id});
                return false;
            }
            ContentValues cv = new ContentValues();
            cv.put("site_key", siteKey);
            cv.put("vod_id", item.id);
            cv.put("name", item.name);
            cv.put("pic", item.pic);
            cv.put("add_time", System.currentTimeMillis());
            BookDao.db().insertWithOnConflict("video_favorites", null, cv,
                    SQLiteDatabase.CONFLICT_REPLACE);
            return true;
        }
    }

    public boolean isFavorite(String siteKey, String vodId) {
        synchronized (BookDao.lock()) {
            return isFavoriteLocked(siteKey, vodId);
        }
    }

    private boolean isFavoriteLocked(String siteKey, String vodId) {
        Cursor c = null;
        try {
            c = BookDao.db().query("video_favorites", new String[]{"vod_id"},
                    "site_key=? AND vod_id=?", new String[]{siteKey, vodId},
                    null, null, null);
            return c.moveToFirst();
        } catch (Exception e) {
            return false;
        } finally {
            BookDao.closeQuietly(c);
        }
    }

    public List<WatchEntry> listFavorites() {
        synchronized (BookDao.lock()) {
            List<WatchEntry> out = new ArrayList<>();
            Cursor c = null;
            try {
                c = BookDao.db().query("video_favorites", null, null, null, null, null,
                        "add_time DESC");
                while (c.moveToNext()) {
                    WatchEntry e = new WatchEntry();
                    e.siteKey = str(c, "site_key");
                    e.vodId = str(c, "vod_id");
                    e.name = str(c, "name");
                    e.pic = str(c, "pic");
                    e.updateTime = lng(c, "add_time");
                    out.add(e);
                }
            } catch (Exception e) {
                return new ArrayList<>();
            } finally {
                BookDao.closeQuietly(c);
            }
            return out;
        }
    }

    public void upsertHistory(WatchEntry entry) {
        synchronized (BookDao.lock()) {
            ContentValues cv = new ContentValues();
            cv.put("site_key", entry.siteKey);
            cv.put("vod_id", entry.vodId);
            cv.put("name", entry.name);
            cv.put("pic", entry.pic);
            cv.put("line_name", entry.lineName);
            cv.put("episode_name", entry.episodeName);
            cv.put("position_ms", entry.positionMs);
            cv.put("duration_ms", entry.durationMs);
            cv.put("update_time", entry.updateTime > 0 ? entry.updateTime : System.currentTimeMillis());
            BookDao.db().insertWithOnConflict("watch_history", null, cv,
                    SQLiteDatabase.CONFLICT_REPLACE);
        }
    }

    public WatchEntry getHistory(String siteKey, String vodId) {
        synchronized (BookDao.lock()) {
            Cursor c = null;
            try {
                c = BookDao.db().query("watch_history", null, "site_key=? AND vod_id=?",
                        new String[]{siteKey, vodId}, null, null, null);
                if (c.moveToFirst()) {
                    return historyFromCursor(c);
                }
                return null;
            } catch (Exception e) {
                return null;
            } finally {
                BookDao.closeQuietly(c);
            }
        }
    }

    public List<WatchEntry> listHistory(int limit) {
        synchronized (BookDao.lock()) {
            List<WatchEntry> out = new ArrayList<>();
            Cursor c = null;
            try {
                c = BookDao.db().query("watch_history", null, null, null, null, null,
                        "update_time DESC", String.valueOf(Math.max(1, limit)));
                while (c.moveToNext()) {
                    out.add(historyFromCursor(c));
                }
            } catch (Exception e) {
                return new ArrayList<>();
            } finally {
                BookDao.closeQuietly(c);
            }
            return out;
        }
    }

    public void deleteHistory(String siteKey, String vodId) {
        synchronized (BookDao.lock()) {
            try {
                BookDao.db().delete("watch_history", "site_key=? AND vod_id=?",
                        new String[]{siteKey, vodId});
            } catch (Exception ignored) {

            }
        }
    }

    public int clearHistory() {
        synchronized (BookDao.lock()) {
            try {
                return BookDao.db().delete("watch_history", null, null);
            } catch (Exception ignored) {
                return 0;
            }
        }
    }

    public void upsertEpisodeProgress(EpisodeProgress progress) {
        synchronized (BookDao.lock()) {
            ContentValues cv = new ContentValues();
            cv.put("site_key", progress.siteKey);
            cv.put("vod_id", progress.vodId);
            cv.put("line_name", progress.lineName);
            cv.put("episode_name", progress.episodeName);
            cv.put("position_ms", progress.positionMs);
            cv.put("duration_ms", progress.durationMs);
            cv.put("watched", progress.watched ? 1 : 0);
            cv.put("update_time", System.currentTimeMillis());
            BookDao.db().insertWithOnConflict("episode_progress", null, cv,
                    SQLiteDatabase.CONFLICT_REPLACE);
        }
    }

    public Map<String, EpisodeProgress> getEpisodeProgress(String siteKey, String vodId) {
        synchronized (BookDao.lock()) {
            Map<String, EpisodeProgress> out = new LinkedHashMap<>();
            Cursor c = null;
            try {
                c = BookDao.db().query("episode_progress", null, "site_key=? AND vod_id=?",
                        new String[]{siteKey, vodId}, null, null, null);
                while (c.moveToNext()) {
                    EpisodeProgress p = new EpisodeProgress();
                    p.siteKey = str(c, "site_key");
                    p.vodId = str(c, "vod_id");
                    p.lineName = str(c, "line_name");
                    p.episodeName = str(c, "episode_name");
                    p.positionMs = lng(c, "position_ms");
                    p.durationMs = lng(c, "duration_ms");
                    p.watched = integer(c, "watched") != 0;
                    p.updateTime = lng(c, "update_time");
                    out.put(p.mapKey(), p);
                }
            } catch (Exception e) {
                return out;
            } finally {
                BookDao.closeQuietly(c);
            }
            return out;
        }
    }

    private static ContentValues siteValues(VideoSite site) {
        ContentValues cv = new ContentValues();
        cv.put("config_id", site.configId);
        cv.put("key", site.key);
        cv.put("name", site.name);
        cv.put("type", site.type);
        cv.put("api", site.api);
        cv.put("searchable", site.searchable ? 1 : 0);
        cv.put("filterable", site.filterable ? 1 : 0);
        cv.put("timeout_ms", site.timeoutMs);
        cv.put("header_json", headerToJson(site.header));
        cv.put("categories_json", categoriesToJson(site.categories));
        cv.put("ext", site.ext == null ? "" : site.ext);
        cv.put("enabled", site.enabled ? 1 : 0);
        cv.put("health_status", site.healthStatus);
        cv.put("health_ms", site.healthMs);
        cv.put("health_time", site.healthTime);
        cv.put("https_state", site.httpsState);
        cv.put("effective_api", site.effectiveApi == null ? "" : site.effectiveApi);
        cv.put("search_supported", site.searchSupported);
        return cv;
    }

    private static VideoSite siteFromCursor(Cursor c) {
        VideoSite site = new VideoSite();
        site.configId = lng(c, "config_id");
        site.key = str(c, "key");
        site.name = str(c, "name");
        site.type = integer(c, "type");
        site.api = str(c, "api");
        site.searchable = integer(c, "searchable") != 0;
        site.filterable = integer(c, "filterable") != 0;
        site.timeoutMs = integer(c, "timeout_ms");
        if (site.timeoutMs <= 0) {
            site.timeoutMs = 12000;
        }
        site.header = headerFromJson(str(c, "header_json"));
        site.categories = categoriesFromJson(str(c, "categories_json"));
        site.ext = str(c, "ext");
        site.enabled = integer(c, "enabled") != 0;
        site.healthStatus = integer(c, "health_status");
        site.healthMs = integer(c, "health_ms");
        site.healthTime = lng(c, "health_time");
        site.httpsState = integer(c, "https_state");
        site.effectiveApi = str(c, "effective_api");
        site.searchSupported = integer(c, "search_supported");
        return site;
    }

    private static VideoConfig configFromCursor(Cursor c) {
        VideoConfig config = new VideoConfig();
        config.id = lng(c, "id");
        config.name = str(c, "name");
        config.source = str(c, "source");
        config.rawJson = str(c, "raw_json");
        config.addTime = lng(c, "add_time");
        config.parses.addAll(parsesFromJson(str(c, "parses_json")));
        return config;
    }

    private static WatchEntry historyFromCursor(Cursor c) {
        WatchEntry e = new WatchEntry();
        e.siteKey = str(c, "site_key");
        e.vodId = str(c, "vod_id");
        e.name = str(c, "name");
        e.pic = str(c, "pic");
        e.lineName = str(c, "line_name");
        e.episodeName = str(c, "episode_name");
        e.positionMs = lng(c, "position_ms");
        e.durationMs = lng(c, "duration_ms");
        e.updateTime = lng(c, "update_time");
        return e;
    }

    static String headerToJson(Map<String, String> header) {
        if (header == null || header.isEmpty()) {
            return "";
        }
        Map<String, Object> map = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : header.entrySet()) {
            map.put(e.getKey(), e.getValue());
        }
        return Json.stringify(map);
    }

    static Map<String, String> headerFromJson(String json) {
        Map<String, String> out = new LinkedHashMap<>();
        if (json == null || json.isEmpty()) {
            return out;
        }
        try {
            Map<String, Object> map = Json.asObject(Json.parse(json));
            if (map != null) {
                for (Map.Entry<String, Object> e : map.entrySet()) {
                    String v = Json.asString(e.getValue(), "");
                    if (!v.isEmpty()) {
                        out.put(e.getKey(), v);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    static String categoriesToJson(List<String> categories) {
        if (categories == null || categories.isEmpty()) {
            return "";
        }
        List<Object> list = new ArrayList<>();
        list.addAll(categories);
        return Json.stringify(list);
    }

    static List<String> categoriesFromJson(String json) {
        if (json == null || json.isEmpty()) {
            return null;
        }
        try {
            List<Object> list = Json.asArray(Json.parse(json));
            if (list == null || list.isEmpty()) {
                return null;
            }
            List<String> out = new ArrayList<>();
            for (Object o : list) {
                String s = Json.asString(o, "").trim();
                if (!s.isEmpty()) {
                    out.add(s);
                }
            }
            return out.isEmpty() ? null : out;
        } catch (Exception e) {
            return null;
        }
    }

    static String parsesToJson(List<ParseService> parses) {
        if (parses == null || parses.isEmpty()) {
            return "";
        }
        List<Object> list = new ArrayList<>();
        for (ParseService p : parses) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("name", p.name);
            map.put("url", p.url);
            map.put("type", (long) p.type);
            list.add(map);
        }
        return Json.stringify(list);
    }

    static List<ParseService> parsesFromJson(String json) {
        List<ParseService> out = new ArrayList<>();
        if (json == null || json.isEmpty()) {
            return out;
        }
        try {
            List<Object> list = Json.asArray(Json.parse(json));
            if (list == null) {
                return out;
            }
            for (Object o : list) {
                Map<String, Object> map = Json.asObject(o);
                if (map == null) {
                    continue;
                }
                ParseService p = new ParseService();
                p.name = Json.getString(map, "name", "");
                p.url = Json.getString(map, "url", "");
                Object t = map.get("type");
                p.type = t instanceof Number ? ((Number) t).intValue() : 0;
                if (p.usable()) {
                    out.add(p);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static String str(Cursor c, String column) {
        int idx = c.getColumnIndex(column);
        if (idx < 0 || c.isNull(idx)) {
            return "";
        }
        String v = c.getString(idx);
        return v == null ? "" : v;
    }

    private static int integer(Cursor c, String column) {
        int idx = c.getColumnIndex(column);
        return idx < 0 || c.isNull(idx) ? 0 : c.getInt(idx);
    }

    private static long lng(Cursor c, String column) {
        int idx = c.getColumnIndex(column);
        return idx < 0 || c.isNull(idx) ? 0 : c.getLong(idx);
    }
}
