package com.taotao.reading.source;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 跨阶段书源变量：Legado 常在 ruleBookInfo.init 里 java.put，
 * 在目录或正文规则里再 java.get。状态按“书源 URL + 书籍 URL”隔离，
 * 只保留可安全长期存活的标量/小集合，最多 64 本书。
 */
final class SourceRuleState {

    private static final int MAX_BOOKS = 64;
    private static final Map<String, Map<String, Object>> STATES =
            new LinkedHashMap<String, Map<String, Object>>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        Map.Entry<String, Map<String, Object>> eldest) {
                    return size() > MAX_BOOKS;
                }
            };

    private static final Map<String, Map<String, Object>> SOURCE_STATES =
            new LinkedHashMap<String, Map<String, Object>>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        Map.Entry<String, Map<String, Object>> eldest) {
                    return size() > MAX_BOOKS;
                }
            };

    private SourceRuleState() {
    }

    static String key(BookSource source, String bookUrl) {
        String src = source == null || source.bookSourceUrl == null
                ? "" : source.bookSourceUrl.trim();
        String book = bookUrl == null ? "" : bookUrl.trim();
        if (src.isEmpty() || book.isEmpty()) return null;
        return src + "\n" + book;
    }

    static boolean has(String key) {
        synchronized (STATES) {
            return key != null && STATES.containsKey(key);
        }
    }

    /** 取某本书已存状态的副本（无则空表），供合并新变量后再 saveFrom。 */
    static Map<String, Object> snapshot(String key) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (key == null) return out;
        synchronized (STATES) {
            Map<String, Object> saved = STATES.get(key);
            if (saved != null) out.putAll(saved);
        }
        return out;
    }

    static void loadInto(String key, RuleContext ctx) {
        if (key == null || ctx == null) return;
        synchronized (STATES) {
            Map<String, Object> saved = STATES.get(key);
            if (saved != null) ctx.vars.putAll(saved);
        }
    }

    static void saveFrom(String key, Map<String, Object> vars) {
        if (key == null || vars == null) return;
        Map<String, Object> safe = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : vars.entrySet()) {
            Object value = snapshot(e.getValue(), 2);
            if (value != null) safe.put(e.getKey(), value);
        }
        synchronized (STATES) {
            STATES.put(key, safe);
        }
    }

    static void clearAll() {
        synchronized (STATES) {
            STATES.clear();
        }
        synchronized (SOURCE_STATES) {
            SOURCE_STATES.clear();
        }
    }

    static Object getSourceVariable(BookSource source, String name) {
        String key = sourceKey(source);
        if (key == null || name == null) return null;
        synchronized (SOURCE_STATES) {
            Map<String, Object> vars = SOURCE_STATES.get(key);
            return vars == null ? null : vars.get(name);
        }
    }

    static void setSourceVariable(BookSource source, String name, Object value) {
        String key = sourceKey(source);
        if (key == null || name == null) return;
        Object copy = snapshot(value, 2);
        synchronized (SOURCE_STATES) {
            Map<String, Object> vars = SOURCE_STATES.get(key);
            if (vars == null) {
                vars = new LinkedHashMap<>();
                SOURCE_STATES.put(key, vars);
            }
            if (copy == null) vars.remove(name);
            else vars.put(name, copy);
        }
    }

    private static String sourceKey(BookSource source) {
        if (source == null || source.bookSourceUrl == null) return null;
        String key = source.bookSourceUrl.trim();
        return key.isEmpty() ? null : key;
    }

    /** 只持久化标量和浅层小集合；Element/Document 等页面对象不跨阶段持有。 */
    private static Object snapshot(Object value, int depth) {
        if (value == null || value instanceof String || value instanceof Number
                || value instanceof Boolean || value instanceof Character) {
            return value;
        }
        if (depth <= 0) return null;
        if (value instanceof List) {
            List<Object> out = new ArrayList<>();
            for (Object item : (List<?>) value) {
                Object copy = snapshot(item, depth - 1);
                if (copy != null) out.add(copy);
            }
            return out;
        }
        if (value instanceof Set) {
            Set<Object> out = new LinkedHashSet<>();
            for (Object item : (Set<?>) value) {
                Object copy = snapshot(item, depth - 1);
                if (copy != null) out.add(copy);
            }
            return out;
        }
        if (value instanceof Map) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                Object copy = snapshot(entry.getValue(), depth - 1);
                if (copy != null) out.put(String.valueOf(entry.getKey()), copy);
            }
            return out;
        }
        return null;
    }
}
