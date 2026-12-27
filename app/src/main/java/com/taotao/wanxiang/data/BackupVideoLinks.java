package com.taotao.wanxiang.data;

import com.taotao.wanxiang.util.Json;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class BackupVideoLinks {
    private final Map<String, String> configs = new HashMap<>();
    private final Set<String> ambiguous = new HashSet<>();

    private static final class Site {
        final String config;
        final String key;

        Site(String config, String key) {
            this.config = config;
            this.key = key;
        }
    }

    private final Map<String, Site> byKey = new HashMap<>();

    private void register(String alias, Site site) {
        if (ambiguous.contains(alias)) return;
        Site old = byKey.put(alias, site);
        if (old != null && (!site.config.equals(old.config) || !site.key.equals(old.key))) {
            ambiguous.add(alias);
            byKey.remove(alias);
        }
    }

    void index(String table, Map<String, Object> row) {
        if ("video_configs".equals(table)) {
            String identity = BackupLogic.configIdentity(row);
            long id = BackupLogic.num(row, "_id");
            String value = id > 0 ? Long.toString(id) : "";
            if (configs.containsKey(identity) && !value.equals(configs.get(identity))) {
                configs.put(identity, null);
            } else {
                configs.put(identity, value);
            }
        } else if ("video_sites".equals(table)) {
            String config = BackupLogic.str(row, "_config");
            String parent = configs.get(config);
            if (parent == null) return;
            String key = BackupLogic.str(row, "key");
            Site site = new Site(config, key);
            register(key, site);
            if (!parent.isEmpty()) register(parent + ":" + key, site);
        }
    }

    static boolean isRecord(String table) {
        return "watch_history".equals(table) || "video_favorites".equals(table)
                || "episode_progress".equals(table);
    }

    String identity(String table, Map<String, Object> row, boolean incoming) {
        Site site = byKey.get(BackupLogic.str(row, "site_key"));
        if (site == null) return "";
        if (incoming) {
            row.put("_config", site.config);
            row.put("_site", site.key);
        }
        return Json.stringify(Arrays.asList(site.config, site.key, BackupLogic.str(row, "vod_id"),
                "episode_progress".equals(table) ? BackupLogic.str(row, "line_name") : "",
                "episode_progress".equals(table) ? BackupLogic.str(row, "episode_name") : ""));
    }
}
