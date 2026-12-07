package com.taotao.reading.util;

import com.taotao.reading.data.ReplaceRule;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Legado 净化规则（ReplaceRule）JSON 的导入解析 / 导出序列化（纯 JVM，只依赖 util/Json 与 data/ReplaceRule）。
 *
 * 导入口径（与本应用「全局规则、无作用范围」的模型对齐）：
 * <ul>
 *   <li>顶层接受数组或单对象；整体不是合法 JSON / 顶层类型不对时返回空结果，不抛异常。</li>
 *   <li>pattern 为空（缺失/null/纯空白）→ 跳过，计 skippedInvalid；数组中的非对象条目同理。</li>
 *   <li>isRegex=false → pattern 按字面量处理，存入前用 {@link Pattern#quote} 转义成等价正则；
 *       isRegex=true（缺省 true）→ 先试编译，失败跳过，计 skippedInvalid。</li>
 *   <li>作用范围：scope / scopeContent / scopeSource / scopeTitle 任一字符串「有值」→ 跳过，
 *       计 skippedScoped。注意真实 Legado 数据里 scopeContent/scopeSource/scopeTitle 是布尔
 *       标志（表示规则作用于正文/书源/标题哪一部分，缺省 scopeContent=true），单独为 true
 *       并不构成范围——真正的范围目标只写在 scope 字符串里。故字符串「有值」只认修剪后
 *       非空；布尔/数字标志本身忽略。
 *       （实测 luanmuc 配套 1176 条：scope 非空恰 19 条，其余 1157 条 scopeContent 多为 true，
 *       若把布尔 true 也算有值会误杀全部。）</li>
 *   <li>例外：{@code scopeContent} 显式为布尔 false 的规则明确不作用于正文（多为标题/目录
 *       专用规则，如 pattern 为 {@code [\S\s]+} 的标题排版脚本），而本应用的全局规则只有
 *       正文一个应用点（ReaderActivity.purify），导入后只会误伤正文 → 同样跳过，计
 *       skippedScoped。（实测 luanmuc 配套 1176 条中恰 28 条。）</li>
 *   <li>isEnabled 缺省 true；name 为空用原始 pattern 文本兜底；replacement 缺失/null 按 ""。</li>
 *   <li>按 order 字段升序排序（数值型才认，缺失按 0），稳定排序，同 order 保持输入顺序。</li>
 * </ul>
 */
public final class ReplaceRuleImport {

    private ReplaceRuleImport() {
    }

    /** 解析结果：成功转换的规则 + 跳过计数。 */
    public static final class Result {
        public final List<ReplaceRule> rules = new ArrayList<ReplaceRule>();
        public int skippedInvalid;
        public int skippedScoped;
        /** v2.0.1：与存量/本批重复被剔除的条数（由 dedupe 回填）。 */
        public int skippedDuplicate;
    }

    /**
     * 导入判重（v2.0.1）：剔除与存量规则、或本批先行保留条目在
     * (name, pattern, replacement) 三元组上完全相同的条目，结果写回
     * {@code result.rules} 并回填 {@code result.skippedDuplicate}。
     *
     * <p>原先导入全程不判重：同一规则包重复导入（或导入已内置的 cleanup
     * 包）会整批重复入库，引擎按 id 升序重复应用，$1 类改写规则可能被
     * 二次改写。判重只认三元组全同——同名但 pattern 不同的规则是合法的
     * 分段规则，不误杀（与播种按 name 判重的区别在此）。enabled 不入
     * 三元组：同内容不同启停态也算重复，保留存量那条的启停态。</p>
     */
    public static void dedupe(Result result, List<ReplaceRule> existing) {
        java.util.Set<String> seen = new java.util.HashSet<String>();
        if (existing != null) {
            for (ReplaceRule r : existing) {
                if (r != null) {
                    seen.add(keyOf(r));
                }
            }
        }
        List<ReplaceRule> kept = new ArrayList<ReplaceRule>();
        int dup = 0;
        for (ReplaceRule r : result.rules) {
            if (r == null || !seen.add(keyOf(r))) {
                dup++;
                continue;
            }
            kept.add(r);
        }
        result.rules.clear();
        result.rules.addAll(kept);
        result.skippedDuplicate = dup;
    }

    private static String keyOf(ReplaceRule r) {
        return nn(r.name) + '' + nn(r.pattern) + '' + nn(r.replacement);
    }

    private static String nn(String s) {
        return s == null ? "" : s;
    }

    /** 带 order 的中间项，排序后剥离。 */
    private static final class Item {
        final ReplaceRule rule;
        final double order;

        Item(ReplaceRule rule, double order) {
            this.rule = rule;
            this.order = order;
        }
    }

    /** 解析 Legado 净化规则 JSON 文本。任何输入都不抛异常。 */
    public static Result parse(String jsonText) {
        Result result = new Result();
        if (jsonText == null || jsonText.trim().isEmpty()) {
            return result;
        }
        Object root;
        try {
            root = Json.parse(jsonText);
        } catch (Exception e) {
            return result; // 整体非法 JSON：空结果，调用方按「没解析到」提示
        }
        List<Object> entries = new ArrayList<Object>();
        if (root instanceof List) {
            entries.addAll((List<?>) root);
        } else if (root instanceof Map) {
            entries.add(root);
        } else {
            return result;
        }

        List<Item> items = new ArrayList<Item>();
        for (Object e : entries) {
            if (!(e instanceof Map)) {
                result.skippedInvalid++;
                continue;
            }
            Map<String, Object> m = Json.asObject(e);

            if (hasScope(m)) {
                result.skippedScoped++;
                continue;
            }

            String rawPattern = Json.getString(m, "pattern", null);
            if (rawPattern == null || rawPattern.trim().isEmpty()) {
                result.skippedInvalid++;
                continue;
            }
            boolean isRegex = Json.getBool(m, "isRegex", true);
            String pattern;
            if (isRegex) {
                try {
                    Pattern.compile(rawPattern);
                } catch (Exception ex) {
                    result.skippedInvalid++;
                    continue;
                }
                pattern = rawPattern;
            } else {
                pattern = Pattern.quote(rawPattern);
            }

            ReplaceRule r = new ReplaceRule();
            String name = Json.getString(m, "name", "");
            r.name = (name == null || name.trim().isEmpty()) ? rawPattern : name;
            r.pattern = pattern;
            String rep = Json.getString(m, "replacement", "");
            r.replacement = rep == null ? "" : rep;
            r.enabled = Json.getBool(m, "isEnabled", true);
            items.add(new Item(r, orderOf(m)));
        }

        // List.sort 为稳定排序：同 order（含都缺失=0）保持输入顺序
        Collections.sort(items, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                return Double.compare(a.order, b.order);
            }
        });
        for (Item it : items) {
            result.rules.add(it.rule);
        }
        return result;
    }

    /** scope 类字段是否有值：字符串只认修剪后非空（布尔标志的理由见类注释）；
     *  另 scopeContent 显式为布尔 false（不作用于正文）也算「有范围」。 */
    private static boolean hasScope(Map<String, Object> m) {
        return nonEmptyString(m.get("scope"))
                || nonEmptyString(m.get("scopeContent"))
                || nonEmptyString(m.get("scopeSource"))
                || nonEmptyString(m.get("scopeTitle"))
                || Boolean.FALSE.equals(m.get("scopeContent"));
    }

    private static boolean nonEmptyString(Object v) {
        return v instanceof String && !((String) v).trim().isEmpty();
    }

    private static double orderOf(Map<String, Object> m) {
        Object v = m.get("order");
        if (v instanceof Number) {
            return ((Number) v).doubleValue();
        }
        if (v instanceof String) {
            try {
                return Double.parseDouble(((String) v).trim());
            } catch (Exception ignored) {
                return 0;
            }
        }
        return 0;
    }

    /**
     * 导出为 Legado 格式 JSON 数组字符串：每条含 name/pattern/replacement/isRegex=true/isEnabled/scope=""。
     * 本应用存的 pattern 恒为正则（字面量导入时已 quote），故 isRegex 恒 true，导出可被 Legado 及本应用再导入。
     */
    public static String toLegadoJson(List<ReplaceRule> rules) {
        List<Object> arr = new ArrayList<Object>();
        if (rules != null) {
            for (ReplaceRule r : rules) {
                if (r == null) {
                    continue;
                }
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("name", r.name == null ? "" : r.name);
                m.put("pattern", r.pattern == null ? "" : r.pattern);
                m.put("replacement", r.replacement == null ? "" : r.replacement);
                m.put("isRegex", Boolean.TRUE);
                m.put("isEnabled", Boolean.valueOf(r.enabled));
                m.put("scope", "");
                arr.add(m);
            }
        }
        return Json.stringify(arr);
    }
}
