package com.taotao.reading.source;

import com.taotao.reading.util.Json;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.Elements;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Legado 规则引擎子集（纯 Java + jsoup）。
 *
 * <p>支持的语法：</p>
 * <ul>
 *   <li>组合：{@code ||} 回退（取首个非空）、{@code &&} 合并（列表拼接；
 *       字符串依次提取取首个非空——与 Legado 对 URL 类规则的拼接语义不同，见类内说明）、
 *       {@code %%} 交叉合并（仅列表，zip interleave）。</li>
 *   <li>尾部净化：{@code ##正则##替换}（只有 {@code ##正则} 时替换为空），仅对字符串结果生效。</li>
 *   <li>HTML：默认 Jsoup 简写与 {@code @css:} 前缀，{@code @} 链式步骤，
 *       尾部可为 text / ownText / html / textNodes / 任意 attr 名提取器。</li>
 *   <li>JSON：{@code $.} 开头或 {@code @json:} 前缀的 JSONPath 子集。</li>
 *   <li>正则：{@code :} 开头的 AllInOne 模式，仅 getString 支持，取第 1 捕获组。</li>
 *   <li>JS：含 {@code @js:} / {@code <js>} / {@code {{}} 的规则段直接跳过（返回空）。</li>
 * </ul>
 *
 * <p>健壮性：任何异常都捕获并返回空结果，绝不向上抛。</p>
 */
public final class AnalyzeRule {

    private AnalyzeRule() {
    }

    /** 已知的文本类提取器（小写比较）。 */
    private static final Set<String> TEXT_EXTRACTORS = new HashSet<>(Arrays.asList(
            "text", "owntext", "html", "textnodes"));

    /** 常见属性名提取器（小写比较）；此外 data-* 与元素实际带有的属性也会被识别。 */
    private static final Set<String> KNOWN_ATTRS = new HashSet<>(Arrays.asList(
            "href", "src", "alt", "title", "content", "value", "action", "poster",
            "data-src", "data-original", "data-url", "data-href", "data-link"));

    /** 步骤尾部索引：{@code .N}（N 可为负）。 */
    private static final Pattern TRAILING_INDEX = Pattern.compile("^(.*)\\.(-?\\d+)$");
    /** 纯索引步骤（如 {@code @0}）。 */
    private static final Pattern PURE_INDEX = Pattern.compile("^-?\\d+$");
    /** 单个单词（标签名或属性名候选）。 */
    private static final Pattern SINGLE_WORD = Pattern.compile("^[A-Za-z][\\w-]*$");

    // ------------------------------------------------------------------
    // 对外 API
    // ------------------------------------------------------------------

    /**
     * 按规则取元素列表。
     * base 为 jsoup Element（HTML 规则）或 Map/List（JSON 规则）。
     * 返回元素为 Element 或 Map/List/标量，永不为 null。
     */
    public static List<Object> getElements(Object base, String rule) {
        List<Object> empty = new ArrayList<>();
        if (base == null || rule == null || rule.trim().isEmpty()) {
            return empty;
        }
        try {
            for (String segment : rule.split("\\|\\|")) {
                List<Object> result = evalElementsSegment(base, segment);
                if (!result.isEmpty()) {
                    return result;
                }
            }
        } catch (Exception ignored) {
            // 规则引擎对外永不抛异常
        }
        return empty;
    }

    /** 按规则取单个字符串，无结果返回 ""。 */
    public static String getString(Object base, String rule) {
        if (base == null || rule == null || rule.trim().isEmpty()) {
            return "";
        }
        try {
            for (String segment : rule.split("\\|\\|")) {
                String result = evalStringSegment(base, segment);
                if (result != null && !result.trim().isEmpty()) {
                    return result.trim();
                }
            }
        } catch (Exception ignored) {
            // 规则引擎对外永不抛异常
        }
        return "";
    }

    /** 按规则取字符串列表，无结果返回空列表。 */
    public static List<String> getStrings(Object base, String rule) {
        List<String> empty = new ArrayList<>();
        if (base == null || rule == null || rule.trim().isEmpty()) {
            return empty;
        }
        try {
            for (String segment : rule.split("\\|\\|")) {
                List<String> result = evalStringsSegment(base, segment);
                if (!result.isEmpty()) {
                    return result;
                }
            }
        } catch (Exception ignored) {
            // 规则引擎对外永不抛异常
        }
        return empty;
    }

    // ------------------------------------------------------------------
    // 组合段处理（## 净化、&&、%%）
    // ------------------------------------------------------------------

    /** {@code ##正则##替换} 拆分结果。 */
    private static class ReplaceSpec {
        String body;          // 去掉 ## 后缀后的规则主体
        String pattern;       // null 表示无净化
        String replacement = "";
    }

    private static ReplaceSpec splitReplace(String segment) {
        ReplaceSpec spec = new ReplaceSpec();
        String seg = segment == null ? "" : segment.trim();
        int idx = seg.indexOf("##");
        if (idx < 0) {
            spec.body = seg;
            return spec;
        }
        spec.body = seg.substring(0, idx).trim();
        String tail = seg.substring(idx + 2);
        int idx2 = tail.indexOf("##");
        if (idx2 >= 0) {
            spec.pattern = tail.substring(0, idx2);
            spec.replacement = tail.substring(idx2 + 2);
        } else {
            spec.pattern = tail;
            spec.replacement = "";
        }
        return spec;
    }

    private static String evalStringSegment(Object base, String segment) {
        if (segment == null) {
            return "";
        }
        ReplaceSpec spec = splitReplace(segment);
        String body = spec.body;
        if (body.isEmpty() || containsJs(body)) {
            return "";
        }
        String result = "";
        // 字符串语义下 %% 与 && 相同：依次提取，取首个非空。
        // 注意：Legado 中字符串 && 是拼接（主要用于 URL 类规则），本版取首个非空。
        String[] parts = body.contains("%%") ? body.split("%%") : body.split("&&");
        for (String part : parts) {
            String value = evalSingleString(base, part.trim());
            if (value != null && !value.trim().isEmpty()) {
                result = value;
                break;
            }
        }
        if (spec.pattern != null && !result.isEmpty()) {
            try {
                result = result.replaceAll(spec.pattern, spec.replacement);
            } catch (Exception ignored) {
                // 正则非法时保留原文
            }
        }
        return result;
    }

    private static List<Object> evalElementsSegment(Object base, String segment) {
        List<Object> out = new ArrayList<>();
        if (segment == null) {
            return out;
        }
        // ## 净化仅对字符串生效，列表规则中直接剥掉后缀避免污染选择器
        String body = splitReplace(segment).body;
        if (body.isEmpty() || containsJs(body)) {
            return out;
        }
        if (body.contains("%%")) {
            List<List<Object>> groups = new ArrayList<>();
            for (String part : body.split("%%")) {
                groups.add(evalSingleElements(base, part.trim()));
            }
            return interleave(groups);
        }
        if (body.contains("&&")) {
            for (String part : body.split("&&")) {
                out.addAll(evalSingleElements(base, part.trim()));
            }
            return out;
        }
        return evalSingleElements(base, body);
    }

    private static List<String> evalStringsSegment(Object base, String segment) {
        List<String> out = new ArrayList<>();
        if (segment == null) {
            return out;
        }
        ReplaceSpec spec = splitReplace(segment);
        String body = spec.body;
        if (body.isEmpty() || containsJs(body)) {
            return out;
        }
        List<String> result;
        if (body.contains("%%")) {
            List<List<String>> groups = new ArrayList<>();
            for (String part : body.split("%%")) {
                groups.add(evalSingleStrings(base, part.trim()));
            }
            result = interleave(groups);
        } else if (body.contains("&&")) {
            result = new ArrayList<>();
            for (String part : body.split("&&")) {
                result.addAll(evalSingleStrings(base, part.trim()));
            }
        } else {
            result = evalSingleStrings(base, body);
        }
        if (spec.pattern != null) {
            List<String> cleaned = new ArrayList<>();
            for (String s : result) {
                try {
                    cleaned.add(s.replaceAll(spec.pattern, spec.replacement));
                } catch (Exception ignored) {
                    cleaned.add(s);
                }
            }
            result = cleaned;
        }
        return result;
    }

    /** 多组结果交叉合并（zip）：a1,b1,a2,b2…，某组耗尽后继续其余组。 */
    private static <T> List<T> interleave(List<List<T>> groups) {
        List<T> out = new ArrayList<>();
        int max = 0;
        for (List<T> g : groups) {
            max = Math.max(max, g.size());
        }
        for (int i = 0; i < max; i++) {
            for (List<T> g : groups) {
                if (i < g.size()) {
                    out.add(g.get(i));
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 单段求值
    // ------------------------------------------------------------------

    private static String evalSingleString(Object base, String rule) {
        if (rule == null || rule.isEmpty()) {
            return "";
        }
        if (containsJs(rule)) {
            return "";
        }
        if (isJsonRule(rule)) {
            List<Object> nodes = evalJsonPath(base, rule);
            for (Object node : nodes) {
                String s = scalarString(node);
                if (!s.isEmpty()) {
                    return s;
                }
            }
            return "";
        }
        if (rule.startsWith(":")) {
            return evalRegex(base, rule.substring(1));
        }
        Element el = asElement(base);
        if (el == null) {
            return "";
        }
        HtmlResult hr = evalHtml(el, rule);
        if (hr.elements.isEmpty()) {
            return "";
        }
        String value = extract(hr.elements.get(0), hr.extractor);
        return value == null ? "" : value;
    }

    private static List<Object> evalSingleElements(Object base, String rule) {
        List<Object> out = new ArrayList<>();
        if (rule == null || rule.isEmpty() || containsJs(rule)) {
            return out;
        }
        if (isJsonRule(rule)) {
            out.addAll(evalJsonPath(base, rule));
            return out;
        }
        if (rule.startsWith(":")) {
            // 正则规则不产生元素列表
            return out;
        }
        Element el = asElement(base);
        if (el == null) {
            return out;
        }
        HtmlResult hr = evalHtml(el, rule);
        out.addAll(hr.elements);
        return out;
    }

    private static List<String> evalSingleStrings(Object base, String rule) {
        List<String> out = new ArrayList<>();
        if (rule == null || rule.isEmpty() || containsJs(rule)) {
            return out;
        }
        if (isJsonRule(rule)) {
            for (Object node : evalJsonPath(base, rule)) {
                String s = scalarString(node);
                if (!s.isEmpty()) {
                    out.add(s);
                }
            }
            return out;
        }
        if (rule.startsWith(":")) {
            String s = evalRegex(base, rule.substring(1));
            if (!s.isEmpty()) {
                out.add(s);
            }
            return out;
        }
        Element el = asElement(base);
        if (el == null) {
            return out;
        }
        HtmlResult hr = evalHtml(el, rule);
        for (Element e : hr.elements) {
            String value = extract(e, hr.extractor);
            if (value != null && !value.isEmpty()) {
                out.add(value);
            }
        }
        return out;
    }

    /** base 转 Element：String 按 HTML 解析，其余类型返回 null。 */
    private static Element asElement(Object base) {
        if (base instanceof Element) {
            return (Element) base;
        }
        if (base instanceof String) {
            try {
                return Jsoup.parse((String) base);
            } catch (Exception e) {
                return null;
            }
        }
        return null;
    }

    /** 正则 AllInOne：对 base 的字符串形式匹配，取第 1 捕获组（无组取整段）。 */
    private static String evalRegex(Object base, String regex) {
        if (regex == null || regex.isEmpty()) {
            return "";
        }
        String text;
        if (base instanceof Element) {
            text = ((Element) base).outerHtml();
        } else if (base instanceof String) {
            text = (String) base;
        } else {
            return "";
        }
        try {
            Matcher m = Pattern.compile(regex, Pattern.DOTALL).matcher(text);
            if (!m.find()) {
                return "";
            }
            if (m.groupCount() >= 1 && m.group(1) != null) {
                return m.group(1);
            }
            return m.group();
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean containsJs(String rule) {
        if (rule == null) {
            return false;
        }
        String lower = rule.toLowerCase();
        return lower.contains("@js:") || lower.contains("<js>")
                || lower.contains("</js>") || rule.contains("{{");
    }

    // ------------------------------------------------------------------
    // HTML 规则（默认简写 / @css:）
    // ------------------------------------------------------------------

    private static class HtmlResult {
        final List<Element> elements = new ArrayList<>();
        /** 提取器：text / ownText / html / textNodes / attr 名。 */
        String extractor = "text";
    }

    private static HtmlResult evalHtml(Element base, String rule) {
        HtmlResult result = new HtmlResult();
        String r = rule.trim();
        boolean css = false;
        if (r.startsWith("@@")) {
            r = r.substring(2);
        } else if (r.toLowerCase().startsWith("@css:")) {
            css = true;
            r = r.substring(5);
        }
        List<String> steps = new ArrayList<>();
        for (String s : r.split("@")) {
            String step = s.trim();
            if (!step.isEmpty()) {
                steps.add(step);
            }
        }
        if (steps.isEmpty()) {
            return result;
        }
        String last = steps.get(steps.size() - 1);
        String lastLower = last.toLowerCase();
        if (TEXT_EXTRACTORS.contains(lastLower) && steps.size() > 1) {
            result.extractor = canonicalExtractor(lastLower);
            result.elements.addAll(evalSteps(base, steps.subList(0, steps.size() - 1), css));
            return result;
        }
        if (steps.size() > 1 && SINGLE_WORD.matcher(last).matches()
                && (KNOWN_ATTRS.contains(lastLower) || lastLower.startsWith("data-"))) {
            result.extractor = last;
            result.elements.addAll(evalSteps(base, steps.subList(0, steps.size() - 1), css));
            return result;
        }
        // 兜底：最后一步若是任意属性名（元素确实带有该属性），按 attr 提取
        if (steps.size() > 1 && SINGLE_WORD.matcher(last).matches()) {
            List<Element> withoutLast = evalSteps(base, steps.subList(0, steps.size() - 1), css);
            for (Element e : withoutLast) {
                if (e.hasAttr(last)) {
                    result.extractor = last;
                    result.elements.addAll(withoutLast);
                    return result;
                }
            }
        }
        result.extractor = "text";
        result.elements.addAll(evalSteps(base, steps, css));
        return result;
    }

    private static String canonicalExtractor(String lower) {
        switch (lower) {
            case "owntext":
                return "ownText";
            case "textnodes":
                return "textNodes";
            default:
                return lower; // text / html
        }
    }

    /** 逐级 select 求值步骤链。 */
    private static List<Element> evalSteps(Element base, List<String> steps, boolean css) {
        List<Element> current = new ArrayList<>();
        current.add(base);
        for (String rawStep : steps) {
            if (current.isEmpty()) {
                break;
            }
            String step = rawStep.trim();
            // children 特殊步骤：取子元素
            if (!css && step.equals("children")) {
                List<Element> next = new ArrayList<>();
                for (Element e : current) {
                    next.addAll(e.children());
                }
                current = next;
                continue;
            }
            // 纯索引步骤：对当前结果集 eq(N)
            if (PURE_INDEX.matcher(step).matches()) {
                current = pickIndex(current, parseIndex(step));
                continue;
            }
            // 步骤尾部 .N 索引
            Integer index = null;
            String selectorPart = step;
            Matcher m = TRAILING_INDEX.matcher(step);
            if (m.matches() && !m.group(1).isEmpty()) {
                selectorPart = m.group(1);
                index = parseIndex(m.group(2));
            }
            String selector = css ? selectorPart : convertShorthand(selectorPart);
            List<Element> next = new ArrayList<>();
            if (!selector.isEmpty()) {
                for (Element e : current) {
                    try {
                        Elements found = e.select(selector);
                        next.addAll(found);
                    } catch (Exception ignored) {
                        // 选择器非法：该步无结果
                    }
                }
            }
            if (index != null) {
                next = pickIndex(next, index);
            }
            current = next;
        }
        return current;
    }

    private static Integer parseIndex(String s) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return null;
        }
    }

    /** 对结果集取第 N 个（负数从末尾计），越界返回空。 */
    private static List<Element> pickIndex(List<Element> list, Integer index) {
        List<Element> out = new ArrayList<>();
        if (index == null || list.isEmpty()) {
            return out;
        }
        int i = index < 0 ? list.size() + index : index;
        if (i >= 0 && i < list.size()) {
            out.add(list.get(i));
        }
        return out;
    }

    /** 默认简写转 CSS 选择器：class.x→.x、id.x→#x、tag.x→x、纯单词→标签名，其余原样。 */
    private static String convertShorthand(String step) {
        if (step.startsWith("class.")) {
            return "." + step.substring(6);
        }
        if (step.startsWith("id.")) {
            return "#" + step.substring(3);
        }
        if (step.startsWith("tag.")) {
            return step.substring(4);
        }
        return step;
    }

    /** 对单个元素执行提取器。 */
    private static String extract(Element el, String extractor) {
        if (el == null || extractor == null) {
            return "";
        }
        try {
            switch (extractor) {
                case "ownText":
                    return el.ownText();
                case "html":
                    return el.html();
                case "textNodes": {
                    StringBuilder sb = new StringBuilder();
                    for (TextNode tn : el.textNodes()) {
                        sb.append(tn.getWholeText());
                    }
                    return sb.toString();
                }
                case "text":
                    return el.text();
                default: {
                    // 属性提取：href/src 优先取绝对地址
                    String lower = extractor.toLowerCase();
                    if (lower.equals("href") || lower.equals("src")) {
                        String abs = el.absUrl(extractor);
                        if (abs != null && !abs.isEmpty()) {
                            return abs;
                        }
                    }
                    String v = el.attr(extractor);
                    return v == null ? "" : v;
                }
            }
        } catch (Exception e) {
            return "";
        }
    }

    // ------------------------------------------------------------------
    // JSON 规则（JSONPath 子集）
    // ------------------------------------------------------------------

    static boolean isJsonRule(String rule) {
        if (rule == null) {
            return false;
        }
        String r = rule.trim();
        return r.startsWith("$.") || r.startsWith("$[")
                || r.toLowerCase().startsWith("@json:");
    }

    /** JSONPath 求值，返回命中的节点列表（Map/List/标量）。 */
    private static List<Object> evalJsonPath(Object base, String rule) {
        List<Object> out = new ArrayList<>();
        Object root = base;
        if (root instanceof String) {
            try {
                root = Json.parse((String) root);
            } catch (Exception e) {
                return out;
            }
        }
        if (root == null) {
            return out;
        }
        String path = rule.trim();
        if (path.toLowerCase().startsWith("@json:")) {
            path = path.substring(6).trim();
        }
        if (path.startsWith("$")) {
            path = path.substring(1);
        }
        List<Object> current = new ArrayList<>();
        current.add(root);
        for (Object token : tokenizeJsonPath(path)) {
            List<Object> next = new ArrayList<>();
            if (token instanceof String) {
                String name = (String) token;
                for (Object node : current) {
                    applyJsonName(node, name, next);
                }
            } else if (token instanceof Integer) {
                int idx = (Integer) token;
                for (Object node : current) {
                    if (node instanceof List) {
                        List<?> list = (List<?>) node;
                        int i = idx < 0 ? list.size() + idx : idx;
                        if (i >= 0 && i < list.size() && list.get(i) != null) {
                            next.add(list.get(i));
                        }
                    }
                }
            } else {
                // 通配 *
                for (Object node : current) {
                    if (node instanceof List) {
                        for (Object item : (List<?>) node) {
                            if (item != null) {
                                next.add(item);
                            }
                        }
                    } else if (node instanceof Map) {
                        for (Object v : ((Map<?, ?>) node).values()) {
                            if (v != null) {
                                next.add(v);
                            }
                        }
                    }
                }
            }
            current = next;
            if (current.isEmpty()) {
                break;
            }
        }
        out.addAll(current);
        return out;
    }

    private static void applyJsonName(Object node, String name, List<Object> next) {
        if (node instanceof Map) {
            Object v = ((Map<?, ?>) node).get(name);
            if (v != null) {
                next.add(v);
            }
        } else if (node instanceof List) {
            // 对数组内每个对象元素取同名字段（JSONPath 语义）
            for (Object item : (List<?>) node) {
                if (item instanceof Map) {
                    Object v = ((Map<?, ?>) item).get(name);
                    if (v != null) {
                        next.add(v);
                    }
                }
            }
        }
    }

    /**
     * 把 {@code .data.list[0].tags[*]} 形式的路径切成 token：
     * String=字段名，Integer=下标，null 通配标记用哨兵对象表示。
     */
    private static List<Object> tokenizeJsonPath(String path) {
        List<Object> tokens = new ArrayList<>();
        int i = 0;
        int n = path.length();
        while (i < n) {
            char c = path.charAt(i);
            if (c == '.') {
                i++;
            } else if (c == '[') {
                int end = path.indexOf(']', i);
                if (end < 0) {
                    break;
                }
                String inner = path.substring(i + 1, end).trim();
                if (inner.equals("*")) {
                    tokens.add(WILDCARD);
                } else {
                    Integer idx = parseIndex(inner.replace("'", "").replace("\"", ""));
                    if (idx != null) {
                        tokens.add(idx);
                    } else if (!inner.isEmpty()) {
                        tokens.add(inner.replace("'", "").replace("\"", ""));
                    }
                }
                i = end + 1;
            } else {
                int j = i;
                while (j < n && path.charAt(j) != '.' && path.charAt(j) != '[') {
                    j++;
                }
                String name = path.substring(i, j).trim();
                if (name.equals("*")) {
                    tokens.add(WILDCARD);
                } else if (!name.isEmpty()) {
                    tokens.add(name);
                }
                i = j;
            }
        }
        return tokens;
    }

    /** 通配 token 哨兵。 */
    private static final Object WILDCARD = new Object();

    /** JSON 节点转字符串：标量直转，Number 去掉无意义的 .0，Map 返回空，List 取首个标量。 */
    private static String scalarString(Object node) {
        if (node == null) {
            return "";
        }
        if (node instanceof String) {
            return (String) node;
        }
        if (node instanceof Number) {
            double d = ((Number) node).doubleValue();
            if (d == Math.floor(d) && !Double.isInfinite(d) && Math.abs(d) < 1e15) {
                return String.valueOf((long) d);
            }
            return node.toString();
        }
        if (node instanceof Boolean) {
            return node.toString();
        }
        if (node instanceof List) {
            for (Object item : (List<?>) node) {
                String s = scalarString(item);
                if (!s.isEmpty()) {
                    return s;
                }
            }
            return "";
        }
        return "";
    }
}
