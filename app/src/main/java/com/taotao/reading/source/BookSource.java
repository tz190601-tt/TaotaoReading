package com.taotao.reading.source;

import com.taotao.reading.util.Json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Legado 书源数据模型。
 *
 * <p>对应 Legado 书源 JSON 对象：基本信息 + 请求配置 + 五组规则
 * （ruleSearch / ruleExplore / ruleBookInfo / ruleToc / ruleContent）。
 * 规则组在解析时展平为 {@code Map<String,String>}，便于规则引擎按 key 取用。</p>
 */
public class BookSource {

    /** 书源唯一标识（站点根 URL）。 */
    public String bookSourceUrl = "";
    /** 书源名称。 */
    public String bookSourceName = "";
    /**
     * 书源类型（Legado bookSourceType）：0=文本、1=音频、2=图片（漫画）、3=文件。
     * v2.1.0 起解析保存：type=2 的源走漫画链路（正文产物为图片 URL 列表，
     * 打开书籍进 ComicReaderActivity）。缺失/非法一律按 0 处理。
     */
    public int bookSourceType = 0;

    /** 是否漫画（图片）书源。 */
    public boolean isComic() {
        return bookSourceType == 2;
    }
    /** 书源分组。 */
    public String bookSourceGroup = "";
    /** 搜索 URL 模板，可带 {@code ,{选项JSON}} 后缀。 */
    public String searchUrl = "";
    /** 发现 URL 模板。 */
    public String exploreUrl = "";
    /**
     * 书源自带的发现分类（部分书源 JSON 顶层带 exploreKinds 字段，数组或字符串）。
     * 非空时优先于 exploreUrl 解析分类；此处存原始文本（字符串原样、数组/对象存其 JSON 文本）。
     */
    public String exploreKinds = "";
    /** 请求头 JSON 字符串（原样保留，请求时再解析）。 */
    public String header = "";
    /**
     * 登录页地址（Legado loginUrl）。形态多样：http(s) 链接、相对路径、
     * {@code {"url": ...}} JSON、或一段 JS 函数。v1.1.2 起解析保存，
     * 由 LoginUrlResolver 判定可用形态。
     */
    public String loginUrl = "";
    /** 登录表单定义（Legado loginUi，JSON 数组文本）；非空且 loginUrl 为 JS 时走表单登录，本版暂不支持。 */
    public String loginUi = "";
    /** 书源共享 JS 库（jsLib）：该源每次规则求值前先执行一次，定义的函数可被规则 JS 调用。 */
    public String jsLib = "";
    /** 原始书源 JSON 文本（单对象解析时保留；数组导入的条目为空串）。 */
    public String rawJson = "";

    public boolean enabled = true;
    public boolean enabledExplore = false;

    public Map<String, String> ruleSearch = new LinkedHashMap<>();
    public Map<String, String> ruleExplore = new LinkedHashMap<>();
    public Map<String, String> ruleBookInfo = new LinkedHashMap<>();
    public Map<String, String> ruleToc = new LinkedHashMap<>();
    public Map<String, String> ruleContent = new LinkedHashMap<>();

    /**
     * 解析单个 Legado 书源 JSON 对象。
     *
     * @throws IllegalArgumentException JSON 非法或根节点不是对象时抛出，带失败原因
     */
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

    /**
     * 解析书源导入文本：可以是单个对象，也可以是对象数组。
     * 数组中的坏条目会被跳过，不会让整体导入失败；整体文本非法时返回空列表。
     */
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
                // 单对象坏条目：返回空列表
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
                    // 用 util.Json.stringify 还原该条目的 JSON 文本，供入库存储（rawJson）
                    out.add(fromMap(map, Json.stringify(map)));
                } catch (Exception ignored) {
                    // 跳过坏条目，继续解析其余书源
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

    /** 把规则组对象展平为字符串 map；非对象输入返回空 map。 */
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
