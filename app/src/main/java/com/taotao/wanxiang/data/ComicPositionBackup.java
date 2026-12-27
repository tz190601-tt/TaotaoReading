package com.taotao.wanxiang.data;

import com.taotao.wanxiang.util.Json;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ComicPositionBackup {
    static final String PREFIX = "comic_pos_";
    private static final Pattern KEY = Pattern.compile("comic_pos_([1-9][0-9]{0,18})_([0-9]{1,10})");
    private static final Pattern VALUE = Pattern.compile("p[0-9]{1,10}@(?:0(?:\\.[0-9]{1,6})?|1(?:\\.0{1,6})?)");
    private static final int LIMIT = 100_000;

    private ComicPositionBackup() {}

    static Map<String, String> export(Map<String, Object> prefs, Map<Long, String> books) {
        Map<String, String> out = new LinkedHashMap<>();
        if (prefs == null) return out;
        for (Map.Entry<String, Object> e : prefs.entrySet()) {
            Matcher key = match(e.getKey());
            if (key == null || !books.containsKey(bookId(key)) || !valid(e.getValue())) continue;
            out.put(e.getKey(), (String) e.getValue());
            checkSize(out.size());
        }
        return out;
    }

    static void validate(Map<String, Object> doc) {
        if (!doc.containsKey("comic_positions")) return;
        Object positions = doc.get("comic_positions");
        if (!(positions instanceof Map)) throw new IllegalArgumentException("漫画进度数据损坏");
        checkSize(((Map<?, ?>) positions).size());
    }

    static Map<String, String> remap(Map<String, Object> doc, Map<String, Long> localIds) {
        Map<Long, String> identities = new HashMap<>();
        Set<String> seen = new HashSet<>();
        Set<String> ambiguous = new HashSet<>();
        for (Map<String, Object> row : BackupLogic.rowsOf(doc, "books")) {
            long id = BackupLogic.num(row, "_id");
            if (id <= 0) continue;
            String identity = BackupLogic.bookIdentity(row);
            if (!seen.add(identity)) ambiguous.add(identity);
            if (identities.put(id, identity) != null) identities.put(id, "");
        }
        Map<String, String> out = new LinkedHashMap<>();
        Map<String, Object> settings = Json.asObject(doc.get("settings"));
        boolean legacy = !doc.containsKey("comic_positions");
        Map<String, Object> entries = Json.asObject(legacy ? settings.get("main") : doc.get("comic_positions"));
        checkSize(entries.size());
        for (Map.Entry<String, Object> e : entries.entrySet()) {
            Matcher key = match(e.getKey());
            if (key == null) continue;
            String identity = identities.get(bookId(key));
            if (identity == null || identity.isEmpty() || ambiguous.contains(identity)) continue;
            Long local = localIds.get(identity);
            if (local == null || local <= 0) continue;
            Object value = legacy ? Json.asObject(e.getValue()).get("v") : e.getValue();
            if (valid(value)) out.put(PREFIX + local + "_" + key.group(2), (String) value);
        }
        return out;
    }

    private static Matcher match(String key) {
        if (key == null || !key.startsWith(PREFIX)) return null;
        Matcher m = KEY.matcher(key);
        return m.matches() ? m : null;
    }

    private static long bookId(Matcher m) {
        try {
            return Long.parseLong(m.group(1));
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static boolean valid(Object value) {
        return value instanceof String && VALUE.matcher((String) value).matches();
    }

    private static void checkSize(int size) {
        if (size > LIMIT) throw new IllegalArgumentException("漫画进度超过备份上限 " + LIMIT + " 项");
    }
}
