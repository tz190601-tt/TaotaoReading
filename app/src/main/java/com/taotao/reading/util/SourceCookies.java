package com.taotao.reading.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 按书源隔离的 Cookie 存储（纯逻辑，JVM 可测）。v1.1.2 新增。
 *
 * <p>键 = bookSourceUrl。持久化由 {@link Store} 实现注入（Android 侧用
 * SharedPreferences，见 {@link #initStore}）；未注入时仅内存生效。
 * 序列化格式为自有简单文本：每行 {@code sourceKey \t name \t value}，
 * 三段都做 URL 编码避免分隔符冲突。</p>
 */
public final class SourceCookies {

    /** 持久化后端：load 返回上次 save 的全文（无则空串/null）。 */
    public interface Store {
        String load();

        void save(String data);
    }

    private static volatile Store store;
    private static Map<String, Map<String, String>> jar;
    private static boolean loaded;

    private SourceCookies() {
    }

    /** Android 侧启动时注入持久化后端（幂等）。 */
    public static synchronized void initStore(Store s) {
        store = s;
        loaded = false;
        ensureLoaded();
    }

    private static synchronized void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        jar = new LinkedHashMap<>();
        if (store != null) {
            try {
                deserialize(store.load());
            } catch (Exception ignored) {
                // 持久化数据损坏时按空存储处理，不阻塞抓取
                jar = new LinkedHashMap<>();
            }
        }
    }

    private static synchronized void persist() {
        if (store != null) {
            try {
                store.save(serialize());
            } catch (Exception ignored) {
                // 落盘失败仅影响重启后的登录态，不抛
            }
        }
    }

    /** 取某源的 Cookie 请求头值（{@code a=1; b=2}）；无则返回空串。 */
    public static synchronized String headerFor(String sourceKey) {
        ensureLoaded();
        Map<String, String> m = jar.get(normKey(sourceKey));
        if (m == null || m.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : m.entrySet()) {
            if (sb.length() > 0) {
                sb.append("; ");
            }
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    /** 某源是否已有任何 Cookie（登录态判断的粗略信号）。 */
    public static synchronized boolean hasAny(String sourceKey) {
        ensureLoaded();
        Map<String, String> m = jar.get(normKey(sourceKey));
        return m != null && !m.isEmpty();
    }

    /**
     * 吸收响应 Set-Cookie（可多条）。过期/删除指令（空值或 Max-Age=0）按
     * 删除处理。吸收后立即持久化（登录态滚动更新）。
     */
    public static synchronized void absorbSetCookies(String sourceKey, List<String> setCookieHeaders) {
        if (setCookieHeaders == null || setCookieHeaders.isEmpty()) {
            return;
        }
        ensureLoaded();
        boolean changed = false;
        for (String h : setCookieHeaders) {
            changed |= absorbOne(sourceKey, h);
        }
        if (changed) {
            persist();
        }
    }

    /** 吸收单条 Set-Cookie，返回是否有变化。 */
    static synchronized boolean absorbOne(String sourceKey, String setCookie) {
        if (setCookie == null) {
            return false;
        }
        String first = setCookie.split(";", 2)[0].trim();
        int eq = first.indexOf('=');
        if (eq <= 0) {
            return false;
        }
        String name = first.substring(0, eq).trim();
        String value = first.substring(eq + 1).trim();
        if (name.isEmpty()) {
            return false;
        }
        String key = normKey(sourceKey);
        Map<String, String> m = jar.get(key);
        boolean delete = value.isEmpty()
                || setCookie.toLowerCase(java.util.Locale.ROOT).contains("max-age=0");
        if (delete) {
            if (m != null && m.remove(name) != null) {
                if (m.isEmpty()) {
                    jar.remove(key);
                }
                return true;
            }
            return false;
        }
        if (m == null) {
            m = new LinkedHashMap<>();
            jar.put(key, m);
        }
        String old = m.put(name, value);
        return !value.equals(old);
    }

    /**
     * 吸收 WebView CookieManager 形式的 Cookie 头
     * （{@code a=1; b=2}，登录完成时同步用）。
     */
    public static synchronized void absorbCookieHeader(String sourceKey, String cookieHeader) {
        if (cookieHeader == null || cookieHeader.trim().isEmpty()) {
            return;
        }
        ensureLoaded();
        String key = normKey(sourceKey);
        Map<String, String> m = jar.get(key);
        if (m == null) {
            m = new LinkedHashMap<>();
            jar.put(key, m);
        }
        boolean changed = false;
        for (String part : cookieHeader.split(";")) {
            String p = part.trim();
            int eq = p.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String name = p.substring(0, eq).trim();
            String value = p.substring(eq + 1).trim();
            if (!name.isEmpty() && !value.equals(m.put(name, value))) {
                changed = true;
            }
        }
        if (m.isEmpty()) {
            jar.remove(key);
        }
        if (changed) {
            persist();
        }
    }

    /** 清除某源全部 Cookie（退出登录/排查用）。 */
    public static synchronized void clear(String sourceKey) {
        ensureLoaded();
        if (jar.remove(normKey(sourceKey)) != null) {
            persist();
        }
    }

    // ------------------------------------------------------------------
    // 序列化（纯函数，供持久化与单测）
    // ------------------------------------------------------------------

    static synchronized String serialize() {
        ensureLoaded();
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Map<String, String>> e : jar.entrySet()) {
            for (Map.Entry<String, String> c : e.getValue().entrySet()) {
                sb.append(enc(e.getKey())).append('\t')
                        .append(enc(c.getKey())).append('\t')
                        .append(enc(c.getValue())).append('\n');
            }
        }
        return sb.toString();
    }

    static synchronized void deserialize(String data) {
        jar = new LinkedHashMap<>();
        if (data == null || data.isEmpty()) {
            return;
        }
        for (String line : data.split("\n")) {
            if (line.isEmpty()) {
                continue;
            }
            String[] parts = line.split("\t", -1);
            if (parts.length != 3) {
                continue;
            }
            String key = dec(parts[0]);
            Map<String, String> m = jar.get(key);
            if (m == null) {
                m = new LinkedHashMap<>();
                jar.put(key, m);
            }
            m.put(dec(parts[1]), dec(parts[2]));
        }
    }

    /** 测试/重置用：清空内存与已加载标记（不触碰持久化后端）。 */
    static synchronized void resetForTest() {
        jar = new LinkedHashMap<>();
        loaded = true;
        store = null;
    }

    private static String normKey(String sourceKey) {
        return sourceKey == null ? "" : sourceKey.trim();
    }

    private static String enc(String s) {
        try {
            return java.net.URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private static String dec(String s) {
        try {
            return java.net.URLDecoder.decode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    /** 当前全部源键（调试用）。 */
    public static synchronized List<String> sourceKeys() {
        ensureLoaded();
        return new ArrayList<>(jar.keySet());
    }
}
