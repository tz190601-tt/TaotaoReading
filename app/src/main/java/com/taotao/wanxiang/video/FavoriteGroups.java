package com.taotao.wanxiang.video;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class FavoriteGroups {

    public static final String PREF_KEY = "video_favorite_groups";
    public static final String ALL = "全部";
    public static final String UNGROUPED = "未分组";
    public static final int MAX_GROUPS = 12;
    public static final int MAX_NAME = 12;

    private FavoriteGroups() {
    }

    public static String keyOf(String siteKey, String vodId) {
        return (siteKey == null ? "" : siteKey) + "\n" + (vodId == null ? "" : vodId);
    }

    public static String cleanName(String name) {
        if (name == null) {
            return "";
        }
        String cleaned = name.replaceAll("[\\t\\n\\r]", " ").trim();
        if (cleaned.length() > MAX_NAME) {
            cleaned = cleaned.substring(0, MAX_NAME).trim();
        }
        if (ALL.equals(cleaned) || UNGROUPED.equals(cleaned)) {
            return "";
        }
        return cleaned;
    }

    public static Map<String, String> parse(String raw) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        for (String line : raw.split("\n")) {
            String[] parts = line.split("\t", -1);
            if (parts.length != 3) {
                continue;
            }
            String group = cleanName(parts[2]);
            if (!group.isEmpty()) {
                out.put(parts[0] + "\n" + parts[1], group);
            }
        }
        return out;
    }

    public static String encode(Map<String, String> map) {
        StringBuilder sb = new StringBuilder();
        if (map != null) {
            for (Map.Entry<String, String> e : map.entrySet()) {
                String group = cleanName(e.getValue());
                if (group.isEmpty() || e.getKey() == null) {
                    continue;
                }
                String[] parts = e.getKey().split("\n", -1);
                if (parts.length != 2) {
                    continue;
                }
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(parts[0].replaceAll("[\\t\\n\\r]", " "))
                        .append('\t')
                        .append(parts[1].replaceAll("[\\t\\n\\r]", " "))
                        .append('\t')
                        .append(group);
            }
        }
        return sb.toString();
    }

    public static List<String> groupNames(Map<String, String> map) {
        List<String> out = new ArrayList<String>();
        if (map != null) {
            for (String group : map.values()) {
                String cleaned = cleanName(group);
                if (!cleaned.isEmpty() && !out.contains(cleaned)) {
                    out.add(cleaned);
                }
            }
        }
        return out;
    }

    public static Map<String, String> prune(Map<String, String> map,
                                            java.util.Set<String> liveKeys) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (map != null && liveKeys != null) {
            for (Map.Entry<String, String> e : map.entrySet()) {
                if (liveKeys.contains(e.getKey())) {
                    out.put(e.getKey(), e.getValue());
                }
            }
        }
        return out;
    }

    public static boolean canAddGroup(Map<String, String> map, String name) {
        String cleaned = cleanName(name);
        if (cleaned.isEmpty()) {
            return false;
        }
        List<String> names = groupNames(map);
        return names.contains(cleaned) || names.size() < MAX_GROUPS;
    }

    public static String groupOf(Map<String, String> map, String siteKey, String vodId) {
        if (map == null) {
            return "";
        }
        String group = map.get(keyOf(siteKey, vodId));
        return group == null ? "" : group;
    }

    public static boolean matches(String selected, String group) {
        if (selected == null || ALL.equals(selected)) {
            return true;
        }
        if (UNGROUPED.equals(selected)) {
            return group == null || group.isEmpty();
        }
        return selected.equals(group);
    }
}
