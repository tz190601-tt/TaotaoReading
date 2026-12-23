package com.taotao.wanxiang.source;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class SourceRuleState {

    private static final int MAX_BOOKS = 64;

    static final int MAX_TOTAL_ELEMENTS = 1000;
    static final int MAX_STRING_CHARS = 64 * 1024;
    static final int MAX_VARS = 128;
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

    static Map<String, Object> snapshot(String key) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (key == null) return out;
        synchronized (STATES) {
            Map<String, Object> saved = STATES.get(key);

            if (saved != null) out.putAll(deepCopyMap(saved));
        }
        return out;
    }

    static Map<String, Object> deepCopyMap(Map<String, Object> vars) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (vars == null) return out;
        int[] budget = {MAX_TOTAL_ELEMENTS};
        for (Map.Entry<String, Object> e : vars.entrySet()) {
            if (out.size() >= MAX_VARS || e.getKey() == null
                    || e.getKey().length() > 256) {
                continue;
            }
            Object copy = snapshot(e.getValue(), 4, budget);
            if (copy != null) out.put(e.getKey(), copy);
        }
        return out;
    }

    static void loadInto(String key, RuleContext ctx) {
        if (key == null || ctx == null) return;
        synchronized (STATES) {
            Map<String, Object> saved = STATES.get(key);
            if (saved != null) ctx.vars.putAll(deepCopyMap(saved));
        }
    }

    static void saveFrom(String key, Map<String, Object> vars) {
        if (key == null || vars == null) return;
        Map<String, Object> safe = deepCopyMap(vars);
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
            if (vars == null) return null;
            Object v = vars.get(name);
            return v == null ? null : snapshot(v, 4, new int[]{MAX_TOTAL_ELEMENTS});
        }
    }

    static void setSourceVariable(BookSource source, String name, Object value) {
        String key = sourceKey(source);
        if (key == null || name == null || name.length() > 256) return;
        Object copy = snapshot(value, 4, new int[]{MAX_TOTAL_ELEMENTS});
        synchronized (SOURCE_STATES) {
            Map<String, Object> vars = SOURCE_STATES.get(key);
            if (vars == null) {
                vars = new LinkedHashMap<>();
                SOURCE_STATES.put(key, vars);
            }
            if (copy == null) {
                vars.remove(name);
            } else {
                if (!vars.containsKey(name)) {
                    while (vars.size() >= MAX_VARS) {
                        java.util.Iterator<String> it = vars.keySet().iterator();
                        if (!it.hasNext()) break;
                        it.next();
                        it.remove();
                    }
                }
                vars.put(name, copy);
            }
        }
    }

    static int sourceVariableCount(BookSource source) {
        String key = sourceKey(source);
        if (key == null) return 0;
        synchronized (SOURCE_STATES) {
            Map<String, Object> vars = SOURCE_STATES.get(key);
            return vars == null ? 0 : vars.size();
        }
    }

    private static String sourceKey(BookSource source) {
        if (source == null || source.bookSourceUrl == null) return null;
        String key = source.bookSourceUrl.trim();
        return key.isEmpty() ? null : key;
    }

    private static Object snapshot(Object value, int depth, int[] budget) {
        if (value == null || value instanceof Number
                || value instanceof Boolean || value instanceof Character) {
            return value;
        }
        if (value instanceof String) {
            String str = (String) value;
            return str.length() > MAX_STRING_CHARS
                    ? str.substring(0, MAX_STRING_CHARS) : str;
        }
        if (depth <= 0 || budget[0] <= 0) return null;
        if (value instanceof List) {
            List<Object> out = new ArrayList<>();
            for (Object item : (List<?>) value) {
                if (--budget[0] < 0) break;
                Object copy = snapshot(item, depth - 1, budget);
                if (copy != null) out.add(copy);
            }
            return out;
        }
        if (value instanceof Set) {
            Set<Object> out = new LinkedHashSet<>();
            for (Object item : (Set<?>) value) {
                if (--budget[0] < 0) break;
                Object copy = snapshot(item, depth - 1, budget);
                if (copy != null) out.add(copy);
            }
            return out;
        }
        if (value instanceof Map) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (--budget[0] < 0) break;
                Object copy = snapshot(entry.getValue(), depth - 1, budget);
                if (copy != null) out.put(String.valueOf(entry.getKey()), copy);
            }
            return out;
        }
        return null;
    }
}
