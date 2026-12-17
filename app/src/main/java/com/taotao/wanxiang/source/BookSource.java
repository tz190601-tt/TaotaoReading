package com.taotao.wanxiang.source;

import com.taotao.wanxiang.util.Json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class BookSource {

    public String bookSourceUrl = "";

    public String bookSourceName = "";

    public int bookSourceType = 0;

    public boolean isComic() {
        return bookSourceType == 2;
    }

    public String bookSourceGroup = "";

    public String bookSourceComment = "";

    public String searchUrl = "";

    public String exploreUrl = "";

    public String exploreKinds = "";

    public String header = "";

    public String loginUrl = "";

    public String loginUi = "";

    public String jsLib = "";

    public String rawJson = "";

    public boolean enabled = true;
    public boolean enabledExplore = false;

    public Map<String, String> ruleSearch = new LinkedHashMap<>();
    public Map<String, String> ruleExplore = new LinkedHashMap<>();
    public Map<String, String> ruleBookInfo = new LinkedHashMap<>();
    public Map<String, String> ruleToc = new LinkedHashMap<>();
    public Map<String, String> ruleContent = new LinkedHashMap<>();

    public static BookSource parse(String json) {
        if (json == null || json.trim().isEmpty()) {
            throw new IllegalArgumentException("书源 JSON 为空");
        }
        Object root;
        try {
            root = Json.parse(json);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("书源 JSON 解析失败: " + e.getMessage(), e);
        }
        if (!(root instanceof Map)) {
            throw new IllegalArgumentException("书源 JSON 根节点不是对象");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) root;
        return fromMap(map, json);
    }

    public static List<BookSource> parseArray(String json) {
        List<BookSource> out = new ArrayList<>();
        if (json == null || json.trim().isEmpty()) {
            return out;
        }
        Object root;
        try {
            root = Json.parse(json);
        } catch (RuntimeException e) {
            return out;
        }
        if (root instanceof Map) {
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> map = (Map<String, Object>) root;
                out.add(fromMap(map, json));
            } catch (Exception ignored) {

            }
            return out;
        }
        if (root instanceof List) {
            for (Object item : (List<?>) root) {
                if (!(item instanceof Map)) {
                    continue;
                }
                try {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> map = (Map<String, Object>) item;

                    out.add(fromMap(map, Json.stringify(map)));
                } catch (Exception ignored) {

                }
            }
        }
        return out;
    }

    private static BookSource fromMap(Map<String, Object> map, String rawJson) {
        BookSource src = new BookSource();
        src.bookSourceUrl = Json.getString(map, "bookSourceUrl", "");
        src.bookSourceName = Json.getString(map, "bookSourceName", "");
        Object typeVal = map.get("bookSourceType");
        if (typeVal instanceof Number) {
            src.bookSourceType = ((Number) typeVal).intValue();
        } else if (typeVal instanceof String) {
            try {
                src.bookSourceType = Integer.parseInt(((String) typeVal).trim());
            } catch (NumberFormatException ignored) {
                src.bookSourceType = 0;
            }
        }
        src.bookSourceGroup = Json.getString(map, "bookSourceGroup", "");
        src.bookSourceComment = Json.getString(map, "bookSourceComment", "");
        src.searchUrl = Json.getString(map, "searchUrl", "");
        src.exploreUrl = Json.getString(map, "exploreUrl", "");
        Object ek = map.get("exploreKinds");
        if (ek instanceof String) {
            src.exploreKinds = (String) ek;
        } else if (ek instanceof List || ek instanceof Map) {
            src.exploreKinds = Json.stringify(ek);
        }
        src.header = Json.getString(map, "header", "");
        src.loginUrl = Json.getString(map, "loginUrl", "");
        Object lui = map.get("loginUi");
        if (lui instanceof String) {
            src.loginUi = (String) lui;
        } else if (lui instanceof List || lui instanceof Map) {
            src.loginUi = Json.stringify(lui);
        }
        src.jsLib = Json.getString(map, "jsLib", "");
        src.rawJson = rawJson == null ? "" : rawJson;
        src.enabled = Json.getBool(map, "enabled", true);
        src.enabledExplore = Json.getBool(map, "enabledExplore", false);
        src.ruleSearch = flatten(map.get("ruleSearch"));
        src.ruleExplore = flatten(map.get("ruleExplore"));
        src.ruleBookInfo = flatten(map.get("ruleBookInfo"));
        src.ruleToc = flatten(map.get("ruleToc"));
        src.ruleContent = flatten(map.get("ruleContent"));
        return src;
    }

    private static Map<String, String> flatten(Object ruleObj) {
        Map<String, String> out = new LinkedHashMap<>();
        Map<String, Object> obj = Json.asObject(ruleObj);
        for (Map.Entry<String, Object> e : obj.entrySet()) {
            if (e.getKey() == null) {
                continue;
            }
            out.put(e.getKey(), Json.asString(e.getValue(), ""));
        }
        return out;
    }

    @Override
    public String toString() {
        return "BookSource{" + bookSourceName + " <" + bookSourceUrl + ">}";
    }
}
