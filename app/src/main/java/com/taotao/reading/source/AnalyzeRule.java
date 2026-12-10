package com.taotao.reading.source;

import com.taotao.reading.util.Json;
import com.taotao.reading.util.RegexGuard;
import com.taotao.reading.util.ReplaceRules;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.Elements;
import org.seimicrawler.xpath.JXDocument;
import org.seimicrawler.xpath.JXNode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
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
 *   <li>XPath：{@code @xpath:} 前缀或 {@code //} 开头的规则走 JsoupXpath 求值，
 *       支持尾部 {@code @text} / {@code @href} 等提取器步骤。</li>
 *   <li>JSON：{@code $.} 开头或 {@code @json:} 前缀的 JSONPath 子集。</li>
 *   <li>正则：{@code :} 开头的 AllInOne 模式，仅 getString 支持，取第 1 捕获组。</li>
 *   <li>JS（Rhino，见 {@link JsEngine}）：整段 {@code @js:} / {@code <js>...</js>}、
 *       规则尾部追加的 {@code <js>...</js>} 或 {@code @js:} 段（对前段结果再加工，
 *       {@code @js:} 可与前段以换行分隔、其后多行均为脚本）、{@code </js>} 后
 *       还可继续接规则链、整段 {@code {{...}}} 表达式、以及规则文本中内嵌的
 *       {@code {{...}}} 表达式替换。
 *       JS 绑定 result 为当前结果（并预绑定别名 r=result），失败 / 超时按空结果
 *       处理，不影响其他规则段。</li>
 *   <li>变量（Legado 语义）：{@code @put:{key:规则,...}} 在链中任意位置执行——
 *       逐项以当前 base 求值并存入 {@link RuleContext#vars}（与 {@code java.put/get}
 *       共用同一变量表，生命周期为一次书源操作），@put 段本身被剥除不影响主结果，
 *       value 为成对引号包裹时按字面量存储；{@code @get:{key}} 作为链步出现时，
 *       以变量值替换当前内容，其后剩余链继续对变量值求值。XPath / JSON /
 *       原子 JS 规则不做此处理，避免误伤谓词与表达式内部文本。</li>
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
    /** Legado 排除索引：option!0 = 选中 option 后排除第 0 个。 */
    private static final Pattern TRAILING_EXCLUDE = Pattern.compile("^(.*)!(\\d+)$");
    /** 纯索引步骤（如 {@code @0}）。 */
    private static final Pattern PURE_INDEX = Pattern.compile("^-?\\d+$");
    /** 单个单词（标签名或属性名候选）。 */
    private static final Pattern SINGLE_WORD = Pattern.compile("^[A-Za-z][\\w-]*$");

    // ------------------------------------------------------------------
    // 对外 API
    // ------------------------------------------------------------------

    /**
     * 按规则取元素列表（无上下文版本：JS 规则可求值，但无书源绑定）。
     * base 为 jsoup Element（HTML 规则）或 Map/List（JSON 规则）。
     * 返回元素为 Element 或 Map/List/标量，永不为 null。
     */
    public static List<Object> getElements(Object base, String rule) {
        return getElements(new RuleContext(null), base, rule);
    }

    /** 按规则取单个字符串（无上下文版本），无结果返回 ""。 */
    public static String getString(Object base, String rule) {
        return getString(new RuleContext(null), base, rule);
    }

    /** 按规则取字符串列表（无上下文版本），无结果返回空列表。 */
    public static List<String> getStrings(Object base, String rule) {
        return getStrings(new RuleContext(null), base, rule);
    }

    /** 带上下文取元素列表：JS 规则可使用书源绑定（jsLib / java 工具 / book 等）。 */
    public static List<Object> getElements(RuleContext ctx, Object base, String rule) {
        List<Object> empty = new ArrayList<>();
        if (base == null || rule == null || rule.trim().isEmpty()) {
            return empty;
        }
        if (ctx == null) {
            ctx = new RuleContext(null);
        }
        try {
            for (String segment : splitOrSegments(rule)) {
                List<Object> result = evalElementsSegment(ctx, base, segment);
                if (!result.isEmpty()) {
                    // v2.3.19 审查 H4：结果总量封顶，防 $..* 链式膨胀
                    if (result.size() > 50000) {
                        return new ArrayList<>(result.subList(0, 50000));
                    }
                    return result;
                }
            }
        } catch (Exception | StackOverflowError ignored) {
            // 规则引擎对外永不抛异常（野规则嵌套递归的 SO 也收敛为空）
        }
        return empty;
    }

    /** 带上下文取单个字符串，无结果返回 ""。 */
    public static String getString(RuleContext ctx, Object base, String rule) {
        if (base == null || rule == null || rule.trim().isEmpty()) {
            return "";
        }
        if (ctx == null) {
            ctx = new RuleContext(null);
        }
        try {
            for (String segment : splitOrSegments(rule)) {
                String result = evalStringSegment(ctx, base, segment);
                if (result != null && !result.trim().isEmpty()) {
                    return result.trim();
                }
            }
        } catch (Exception | StackOverflowError ignored) {
            // 规则引擎对外永不抛异常（野规则嵌套递归的 SO 也收敛为空）
        }
        return "";
    }

    /** 带上下文取字符串列表，无结果返回空列表。 */
    public static List<String> getStrings(RuleContext ctx, Object base, String rule) {
        List<String> empty = new ArrayList<>();
        if (base == null || rule == null || rule.trim().isEmpty()) {
            return empty;
        }
        if (ctx == null) {
            ctx = new RuleContext(null);
        }
        try {
            for (String segment : splitOrSegments(rule)) {
                List<String> result = evalStringsSegment(ctx, base, segment);
                if (!result.isEmpty()) {
                    return result;
                }
            }
        } catch (Exception | StackOverflowError ignored) {
            // 规则引擎对外永不抛异常（野规则嵌套递归的 SO 也收敛为空）
        }
        return empty;
    }

    /**
     * 形如 HTML 标签的片段（仅用于「是否含标签」判定）：标签名后必须是
     * {@code >}、{@code />} 或合语法的属性串（属性名 + 可选的引号/无引号值），
     * 避免把 {@code a<b 与 c>d} 这类纯文本里的尖括号误判为标签。
     */
    private static final Pattern HTML_TAG_LIKE = Pattern.compile(
            "</?[A-Za-z][A-Za-z0-9-]*"
                    + "(\\s+[A-Za-z_:][\\w:.-]*(\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s\"'=<>`]+))?)*"
                    + "\\s*/?>");

    /**
     * 展示文本的 HTML 清洗：结果含 HTML 标签时用 jsoup 解析取纯文本
     * （去标签留内容、合并全部空白为单个空格）；不含标签时原样返回。
     * 保守策略：只有出现「{@code <} 紧跟字母且后续有 {@code >}」的标签样式
     * 才判定为 HTML，纯文本里的数学不等号（如 {@code 3 < 5}、{@code a<b}）
     * 不会被误伤。供 SourceEngine 在组装 SearchBook / BookDetail 的展示
     * 字段（name / author / intro / kind / lastChapter 等）时统一调用；
     * 正文 content 不走这里（正文有自己的 htmlToText 管线）。
     */
    public static String stripHtml(String s) {
        if (s == null) {
            return "";
        }
        // v2.0.1：标签判定改走 RegexGuard——HTML_TAG_LIKE 是本包最复杂的
        // 正则，原先裸 matcher 跑在不可信文本上无超时保护；超时（疑似回溯）
        // 按「不含标签」保守处理，原样返回
        boolean hasTag;
        try {
            hasTag = com.taotao.reading.util.RegexGuard.matcher(HTML_TAG_LIKE, s).find();
        } catch (Throwable t) {
            hasTag = false;
        }
        if (!hasTag) {
            return s;
        }
        try {
            String text = Jsoup.parseBodyFragment(s).body().wholeText();
            return text.replaceAll("\\s+", " ").trim();
        } catch (Exception e) {
            return s;
        }
    }

    /**
     * 按 {@code ||} 切分规则段。整段是 JS / {{}} 表达式时不切分
     * （表达式内部可能出现 {@code ||}）；切分只在花括号/引号之外进行，
     * 避免误切 {@code @put:{...}} 值规则内部的 {@code ||}。
     */
    private static String[] splitOrSegments(String rule) {
        if (isAtomicJs(rule.trim())) {
            return new String[]{rule};
        }
        List<String> parts = splitTopLevelStr(rule, "||");
        return parts.toArray(new String[0]);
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
        // ## 只在花括号/引号之外识别，避免误切 @put:{...##...} 内部的净化符
        int idx = indexOfTopLevelStr(seg, "##");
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

    private static String evalStringSegment(RuleContext ctx, Object base, String segment) {
        if (segment == null) {
            return "";
        }
        ReplaceSpec spec = splitReplace(segment);
        String body = spec.body;
        if (body.isEmpty()) {
            return "";
        }
        String result = "";
        if (isAtomicJs(body)) {
            // 整段 JS / {{}}：不切分组合符（JS 内部可能含 && / %%）
            result = evalSingleString(ctx, base, body);
        } else {
            // 字符串语义下 %% 与 && 相同：依次提取，取首个非空。
            // 注意：Legado 中字符串 && 是拼接（主要用于 URL 类规则），本版取首个非空。
            // 组合符只在花括号/引号之外切分，保护 @put:{...} 内部的值规则。
            List<String> parts = splitTopLevelStr(body, "%%");
            if (parts.size() <= 1) {
                parts = splitTopLevelStr(body, "&&");
            }
            for (String part : parts) {
                String value = evalSingleString(ctx, base, part.trim());
                if (value != null && !value.trim().isEmpty()) {
                    result = value;
                    break;
                }
            }
        }
        if (spec.pattern != null && !result.isEmpty()) {
            try {
                // 书源自带正则走超时防护：灾难性回溯超时即保留原文，不挂死线程
                // v1.5.1：编译走 ReplaceRules 的共享 LRU 缓存（本方法在结果
                // 列表上逐条目调用，同一 pattern 原先每条目重复编译）；
                // 非法正则缓存返回 null，与原 catch 兜底同义保留原文
                Pattern compiled = ReplaceRules.compileCached(spec.pattern, 0);
                if (compiled != null) {
                    result = RegexGuard.replaceAll(compiled, result, spec.replacement);
                }
            } catch (Exception ignored) {
                // 正则超时时保留原文
            }
        }
        return result;
    }

    private static List<Object> evalElementsSegment(RuleContext ctx, Object base, String segment) {
        List<Object> out = new ArrayList<>();
        if (segment == null) {
            return out;
        }
        // ## 净化仅对字符串生效，列表规则中直接剥掉后缀避免污染选择器
        String body = splitReplace(segment).body;
        if (body.isEmpty()) {
            return out;
        }
        if (isAtomicJs(body)) {
            return evalSingleElements(ctx, base, body);
        }
        List<String> zipParts = splitTopLevelStr(body, "%%");
        if (zipParts.size() > 1) {
            List<List<Object>> groups = new ArrayList<>();
            for (String part : zipParts) {
                groups.add(evalSingleElements(ctx, base, part.trim()));
            }
            return interleave(groups);
        }
        List<String> andParts = splitTopLevelStr(body, "&&");
        if (andParts.size() > 1) {
            for (String part : andParts) {
                out.addAll(evalSingleElements(ctx, base, part.trim()));
            }
            return out;
        }
        return evalSingleElements(ctx, base, body);
    }

    private static List<String> evalStringsSegment(RuleContext ctx, Object base, String segment) {
        List<String> out = new ArrayList<>();
        if (segment == null) {
            return out;
        }
        ReplaceSpec spec = splitReplace(segment);
        String body = spec.body;
        if (body.isEmpty()) {
            return out;
        }
        List<String> result;
        if (isAtomicJs(body)) {
            result = evalSingleStrings(ctx, base, body);
        } else if (splitTopLevelStr(body, "%%").size() > 1) {
            List<List<String>> groups = new ArrayList<>();
            for (String part : splitTopLevelStr(body, "%%")) {
                groups.add(evalSingleStrings(ctx, base, part.trim()));
            }
            result = interleave(groups);
        } else if (splitTopLevelStr(body, "&&").size() > 1) {
            result = new ArrayList<>();
            for (String part : splitTopLevelStr(body, "&&")) {
                result.addAll(evalSingleStrings(ctx, base, part.trim()));
            }
        } else {
            result = evalSingleStrings(ctx, base, body);
        }
        if (spec.pattern != null) {
            List<String> cleaned = new ArrayList<>();
            Pattern compiled = null;
            try {
                compiled = Pattern.compile(spec.pattern);
            } catch (Exception ignored) {
                // 正则非法：整段保留原文
            }
            for (String s : result) {
                if (compiled == null) {
                    cleaned.add(s);
                    continue;
                }
                try {
                    cleaned.add(RegexGuard.replaceAll(compiled, s, spec.replacement));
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

    private static String evalSingleString(RuleContext ctx, Object base, String rule) {
        if (rule == null || rule.isEmpty()) {
            return "";
        }
        String r = rule.trim();
        if (!isAtomicJs(r) && !isXPathRule(r)) {
            // @put 对 JSON 规则同样生效（吉站漫画 chapterList 即
            // $..chapters[*]@put:{...}）：此前 JSON 规则被整段排除在
            // @put/@get 预处理之外，@put 不执行、JSONPath 还被 @put
            // 后缀污染，目录恒为空。@get 前缀仍只认非 JSON 规则。
            r = extractPuts(ctx, base, r);
            if (!isJsonRule(r)) {
                if (hasInlineGet(r)) {
                    // URL 字面量中段的 @get:{key}：内嵌替换为变量值
                    // （Legado 文档语义，如 ...?m=@get:{bid}&c={{$..id}}），
                    // 不是链式取变量——链式处理会把 URL 前段整段吞掉
                    r = replaceInlineGets(ctx, r);
                    // v2.3.11：替换后若只剩纯 URL（无 @ 链、无模板），
                    // 它就是字面结果——此前继续按选择器求值恒为空，
                    // 看漫画 tocUrl（...comic_id=@get:{bid}）恒失效、
                    // 详情回退到详情页地址、目录整环断裂。
                    if (isUrlLiteral(r)) {
                        return r;
                    }
                } else {
                    GetRef g = splitGet(r);
                    if (g != null) {
                        Object stored = ctx.vars.get(g.key);
                        String value = stored == null ? "" : JsEngine.stringify(stored);
                        if (g.right.isEmpty()) {
                            return value;
                        }
                        return evalSingleString(ctx, value, g.right);
                    }
                }
            }
        }
        // 整段 {{...}} 表达式：求值结果即为字符串结果
        String wholeExpr = wholeTemplateExpr(r);
        if (wholeExpr != null) {
            String e = wholeExpr.trim();
            if (e.startsWith("@@")) {
                // {{@@规则}}：内层按规则求值（同 substituteTemplates 的嵌规则处理）
                return evalSingleString(ctx, base, e);
            }
            if (isJsonRule(e)) {
                // {{$..id}}：模板内嵌 JSONPath（Legado 语义，吉站漫画
                // chapterUrl 的 {{$..id}} 即此形态），走 JSON 求值而非 JS
                return evalPlainString(ctx, base, e);
            }
            return JsEngine.stringify(ctx.js().evalExpr(wholeExpr, base));
        }
        // JS 段（整段 @js:/<js>，或普通规则 + 尾部 <js> / 尾部 @js:）
        JsParts js = splitJs(r);
        if (js != null) {
            Object result;
            if (js.prefix.isEmpty()) {
                result = base;
            } else {
                // v2.3.11：前缀替换后是字面量（如 URL 模板
                // 「https://…/chapter/?comic_id={{$.data.comic_id}}」+ @js:）时，
                // result 应是字面文本本身——此前一律按选择器规则求值，
                // URL 被当 CSS 选择器恒得空串，脚本里 z=result 随之为空，
                // tocUrl 整条失效（漫客栈实证）。
                TemplateResult ptr = substituteTemplates(ctx, base, js.prefix);
                result = ptr.literal ? ptr.text : evalJsPrefixString(ctx, base, ptr.text);
            }
            Object value = ctx.js().eval(prepareJsCode(ctx, result, js.code), result);
            if (!js.suffix.isEmpty()) {
                return evalSingleString(ctx, value, js.suffix);
            }
            return JsEngine.stringify(value);
        }
        // 内嵌 {{...}} 替换（URL 构造类规则可能整体变为字面量）
        TemplateResult tr = substituteTemplates(ctx, base, r);
        if (tr.literal) {
            return tr.text;
        }
        return evalPlainString(ctx, base, tr.text);
    }

    /**
     * 裸键名判定（v2.3.11，MangaDex 收尾）：单个标识符 token（字母/数字/
     * 下划线/连字符），无选择器/路径/提取器语法。Legado 对 JSON 元素写
     * 裸键名即取该键（MangaDex chapterName=title、chapterUrl=url、
     * isVolume=volume 全是此形态）；本引擎此前把裸键名落到 HTML 路径，
     * Map 基底恒返回空，目录条目有名无名全灭。
     */
    private static boolean isBareJsonKey(String r) {
        if (r == null || r.isEmpty() || r.length() > 64) {
            return false;
        }
        for (int i = 0; i < r.length(); i++) {
            char c = r.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '_' || c == '-')) {
                return false;
            }
        }
        return true;
    }

    /** 不含 JS 的单段字符串求值：XPath / JSON / 正则 / HTML 分发。 */
    private static String evalPlainString(RuleContext ctx, Object base, String rule) {
        if (rule == null || rule.isEmpty()) {
            return "";
        }
        String r = rule.trim();
        if (isXPathRule(r)) {
            return evalXPathString(base, r);
        }
        if ((base instanceof Map || base instanceof List) && isBareJsonKey(r)) {
            r = "$." + r; // JSON 基底 + 裸键名 → 按键取（见 isBareJsonKey）
        }
        if (isJsonRule(r)) {
            List<Object> nodes = evalJsonPath(base, r);
            for (Object node : nodes) {
                String s = scalarString(node);
                if (!s.isEmpty()) {
                    return s;
                }
            }
            return "";
        }
        if (r.startsWith(":")) {
            return evalRegex(base, r.substring(1));
        }
        Element el = asElement(base);
        if (el == null) {
            return "";
        }
        HtmlResult hr = evalHtml(el, r);
        if (hr.elements.isEmpty()) {
            return "";
        }
        String value = extract(hr.elements.get(0), hr.extractor);
        return value == null ? "" : value;
    }

    private static List<Object> evalSingleElements(RuleContext ctx, Object base, String rule) {
        List<Object> out = new ArrayList<>();
        if (rule == null || rule.isEmpty()) {
            return out;
        }
        String r = rule.trim();
        if (!isAtomicJs(r) && !isXPathRule(r)) {
            // @put 对 JSON 规则同样生效（见 evalSingleString 处注释）
            r = extractPuts(ctx, base, r);
            if (!isJsonRule(r)) {
                if (hasInlineGet(r)) {
                    r = replaceInlineGets(ctx, r);
                    if (isUrlLiteral(r)) {
                        out.add(r);
                        return out;
                    }
                } else {
                    GetRef g = splitGet(r);
                    if (g != null) {
                        Object stored = ctx.vars.get(g.key);
                        if (g.right.isEmpty()) {
                            return jsToElements(stored);
                        }
                        return evalSingleElements(ctx, stored, g.right);
                    }
                }
            }
        }
        String wholeExpr = wholeTemplateExpr(r);
        if (wholeExpr != null) {
            String e = wholeExpr.trim();
            if (e.startsWith("@@")) {
                return evalSingleElements(ctx, base, e);
            }
            if (isJsonRule(e)) {
                return evalPlainElements(ctx, base, e);
            }
            return jsToElements(ctx.js().evalExpr(wholeExpr, base));
        }
        JsParts js = splitJs(r);
        if (js != null) {
            Object result;
            if (js.prefix.isEmpty()) {
                result = base;
            } else {
                TemplateResult ptr = substituteTemplates(ctx, base, js.prefix);
                String prefixRule = ptr.text;
                // 前缀以文本提取器结尾时 JS 入参应是字符串（与 getString 语义一致），
                // 否则给元素列表（脚本可继续 select 等）；字面量前缀同
                // evalSingleString 口径直接给文本（v2.3.11）
                result = ptr.literal ? ptr.text
                        : prefixEndsWithExtractor(prefixRule)
                        ? evalJsPrefixString(ctx, base, prefixRule)
                        : evalPlainElements(ctx, base, prefixRule);
            }
            Object value = ctx.js().eval(prepareJsCode(ctx, result, js.code), result);
            if (!js.suffix.isEmpty()) {
                return evalSingleElements(ctx, value, js.suffix);
            }
            return jsToElements(value);
        }
        TemplateResult tr = substituteTemplates(ctx, base, r);
        if (tr.literal) {
            if (!tr.text.isEmpty()) {
                out.add(tr.text);
            }
            return out;
        }
        return evalPlainElements(ctx, base, tr.text);
    }

    /** 不含 JS 的单段元素求值：XPath / JSON / HTML 分发。 */
    private static List<Object> evalPlainElements(RuleContext ctx, Object base, String rule) {
        List<Object> out = new ArrayList<>();
        if (rule == null || rule.isEmpty()) {
            return out;
        }
        String r = rule.trim();
        if (isXPathRule(r)) {
            out.addAll(evalXPathNodes(base, r).nodes);
            return out;
        }
        if ((base instanceof Map || base instanceof List) && isBareJsonKey(r)) {
            r = "$." + r; // 同 evalPlainString 的裸键名口径
        }
        if (isJsonRule(r)) {
            // v2.3.11：JSON 路径命中数组节点时逐元素展开（Legado/Jayway
            // 口径）——此前数组本身被当作 1 个伪元素，字段求值只能取到
            // 首元素的标量（武芊目录 $.data 塌成 1 章、全免搜索
            // $.data.data 实际 5 条只出 1 条）。
            for (Object node : evalJsonPath(base, r)) {
                if (node instanceof List) {
                    for (Object item : (List<?>) node) {
                        if (item != null) {
                            out.add(item);
                        }
                    }
                } else if (node != null) {
                    out.add(node);
                }
            }
            return out;
        }
        if (r.startsWith(":")) {
            // 正则规则不产生元素列表
            return out;
        }
        Element el = asElement(base);
        if (el == null) {
            return out;
        }
        HtmlResult hr = evalHtml(el, r);
        out.addAll(hr.elements);
        return out;
    }

    private static List<String> evalSingleStrings(RuleContext ctx, Object base, String rule) {
        List<String> out = new ArrayList<>();
        if (rule == null || rule.isEmpty()) {
            return out;
        }
        String r = rule.trim();
        if (!isAtomicJs(r) && !isXPathRule(r)) {
            // @put 对 JSON 规则同样生效（见 evalSingleString 处注释）
            r = extractPuts(ctx, base, r);
            if (!isJsonRule(r)) {
                if (hasInlineGet(r)) {
                    r = replaceInlineGets(ctx, r);
                    if (isUrlLiteral(r)) {
                        out.add(r);
                        return out;
                    }
                } else {
                    GetRef g = splitGet(r);
                    if (g != null) {
                        Object stored = ctx.vars.get(g.key);
                        if (g.right.isEmpty()) {
                            return jsToStrings(stored);
                        }
                        return evalSingleStrings(ctx, stored, g.right);
                    }
                }
            }
        }
        String wholeExpr = wholeTemplateExpr(r);
        if (wholeExpr != null) {
            String e = wholeExpr.trim();
            if (isJsonRule(e)) {
                return evalPlainStrings(ctx, base, e);
            }
            return jsToStrings(ctx.js().evalExpr(wholeExpr, base));
        }
        JsParts js = splitJs(r);
        if (js != null) {
            Object result;
            if (js.prefix.isEmpty()) {
                result = base;
            } else {
                TemplateResult ptr = substituteTemplates(ctx, base, js.prefix);
                // 字面量前缀直接给文本（v2.3.11，同 evalSingleString 口径）
                result = ptr.literal ? ptr.text
                        : evalPlainElements(ctx, base, ptr.text);
            }
            Object value = ctx.js().eval(prepareJsCode(ctx, result, js.code), result);
            if (!js.suffix.isEmpty()) {
                return evalSingleStrings(ctx, value, js.suffix);
            }
            return jsToStrings(value);
        }
        TemplateResult tr = substituteTemplates(ctx, base, r);
        if (tr.literal) {
            if (!tr.text.isEmpty()) {
                out.add(tr.text);
            }
            return out;
        }
        return evalPlainStrings(ctx, base, tr.text);
    }

    /** 不含 JS 的单段字符串列表求值：XPath / JSON / 正则 / HTML 分发。 */
    private static List<String> evalPlainStrings(RuleContext ctx, Object base, String rule) {
        List<String> out = new ArrayList<>();
        if (rule == null || rule.isEmpty()) {
            return out;
        }
        String r = rule.trim();
        if (isXPathRule(r)) {
            XPathOutcome xo = evalXPathNodes(base, r);
            for (Object node : xo.nodes) {
                String s = xpathNodeString(node, xo.extractor);
                if (!s.isEmpty()) {
                    out.add(s);
                }
            }
            return out;
        }
        if (isJsonRule(r)) {
            for (Object node : evalJsonPath(base, r)) {
                if (node instanceof List) {
                    // v2.3.11：数组节点在字符串列表口径下逐元素展开
                    // （看漫画正文 chapter_img_list 是 21 张图的数组，
                    // 此前 scalarString 只取首元素、每章只出 1 图；
                    // 与 getElements 的数组展开同一 Legado 口径）
                    for (Object item : (List<?>) node) {
                        String s = scalarString(item);
                        if (!s.isEmpty()) {
                            out.add(s);
                        }
                    }
                } else {
                    String s = scalarString(node);
                    if (!s.isEmpty()) {
                        out.add(s);
                    }
                }
            }
            return out;
        }
        if (r.startsWith(":")) {
            String s = evalRegex(base, r.substring(1));
            if (!s.isEmpty()) {
                out.add(s);
            }
            return out;
        }
        Element el = asElement(base);
        if (el == null) {
            return out;
        }
        HtmlResult hr = evalHtml(el, r);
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
            // v1.5.1：编译走共享缓存（flags 含 DOTALL，与无 flags 版本分开缓存）
            Pattern compiled = ReplaceRules.compileCached(regex, Pattern.DOTALL);
            if (compiled == null) {
                return "";
            }
            Matcher m = RegexGuard.matcher(compiled, text);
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

    // ------------------------------------------------------------------
    // @put / @get 变量规则
    // ------------------------------------------------------------------

    /** @get 拆分结果：key 为变量名，right 为 @get 之后剩余的链（原样作为新规则对变量值求值）。 */
    private static class GetRef {
        String key = "";
        String right = "";
    }

    /**
     * 执行规则中全部 {@code @put:{k:rule,...}} 并把 @put 段从规则文本中剥除。
     * 每项的 value 以当前 base 按字符串规则求值（可含 {@code ##}、JS、{{}}），
     * 结果存入 {@code ctx.vars}；value 被成对引号包裹时按字面量存。
     * put 的 value 规则以 base 求值（而非链中前段结果），与 Legado 中
     * 「字段规则对条目元素 @put」的常见用法一致。括号不配对时保留原文退出。
     */
    private static String extractPuts(RuleContext ctx, Object base, String rule) {
        String r = rule;
        for (int guard = 0; guard < 16; guard++) {
            int idx = r.indexOf("@put:{");
            if (idx < 0) {
                break;
            }
            int braceStart = idx + 5; // '{' 的下标
            int end = matchBrace(r, braceStart);
            if (end < 0) {
                break; // 语法不完整：保留原文，不再处理
            }
            applyPutMap(ctx, base, r.substring(braceStart + 1, end));
            r = (r.substring(0, idx) + r.substring(end + 1)).trim();
        }
        return r;
    }

    /** 逐项执行 @put 的映射体（顶层逗号切分、首个顶层冒号分 key/value）。 */
    private static void applyPutMap(RuleContext ctx, Object base, String inner) {
        for (String pair : splitTopLevel(inner, ',')) {
            int colon = indexOfTopLevel(pair, ':');
            if (colon <= 0) {
                continue;
            }
            String key = unquote(pair.substring(0, colon).trim());
            String valueRule = pair.substring(colon + 1).trim();
            if (key.isEmpty() || valueRule.isEmpty()) {
                continue;
            }
            String literal = unquoteOrNull(valueRule);
            String value = literal != null ? literal
                    : evalRuleString(ctx, base, valueRule);
            ctx.vars.put(key, value);
        }
    }

    /**
     * 完整字符串规则求值（{@code ||} 回退 + {@code ##} 净化 + 组合 + 单段），
     * 与 {@link #getString(RuleContext, Object, String)} 同一管线，供 @put 的
     * value 规则使用——value 本身可带 {@code ##}、{@code ||} 等完整语法。
     */
    private static String evalRuleString(RuleContext ctx, Object base, String rule) {
        try {
            for (String segment : splitOrSegments(rule)) {
                String v = evalStringSegment(ctx, base, segment);
                if (v != null && !v.trim().isEmpty()) {
                    return v.trim();
                }
            }
        } catch (Exception ignored) {
            // 与引擎对外契约一致：永不抛
        }
        return "";
    }

    /**
     * 找规则中的首个 {@code @get:{key}} 并拆分。@get 之前的前段结果按链语义被
     * 变量值替换（其 @put 已在 extractPuts 阶段执行）；之后剩余链对变量值继续求值。
     * 无 @get 或括号不配对返回 null。
     */
    private static GetRef splitGet(String rule) {
        int idx = rule.indexOf("@get:{");
        if (idx < 0) {
            return null;
        }
        int braceStart = idx + 5;
        int end = matchBrace(rule, braceStart);
        if (end < 0) {
            return null;
        }
        GetRef g = new GetRef();
        g.key = unquote(rule.substring(braceStart + 1, end).trim());
        g.right = rule.substring(end + 1).trim();
        return g;
    }

    /**
     * 规则中段的 {@code @get:{key}} 是否属于「字面量内嵌替换」：@get 不在
     * 开头、且其前段含 {@code ://}（URL 字面量）时，按 Legado 文档语义把
     * {@code @get:{key}} 直接替换为变量值；选择器链中段的 @get 仍走
     * {@link #splitGet} 的链式语义，不受影响。
     */
    private static boolean hasInlineGet(String rule) {
        int idx = rule.indexOf("@get:{");
        return idx > 0 && rule.substring(0, idx).contains("://");
    }

    /** @get 内嵌替换后的纯 URL 字面量判定：http(s) 开头且不再含规则链符号/模板。 */
    private static boolean isUrlLiteral(String rule) {
        String t = rule.trim();
        return (t.startsWith("http://") || t.startsWith("https://"))
                && !t.contains("@") && !t.contains("{{") && !t.contains("{$");
    }

    /** 把规则中全部 {@code @get:{key}} 替换为变量值的字符串形式（无此变量替换为空串）。 */
    private static String replaceInlineGets(RuleContext ctx, String rule) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < rule.length()) {
            int idx = rule.indexOf("@get:{", i);
            if (idx < 0) {
                sb.append(rule.substring(i));
                break;
            }
            int braceStart = idx + 5;
            int end = matchBrace(rule, braceStart);
            if (end < 0) {
                sb.append(rule.substring(i));
                break;
            }
            sb.append(rule, i, idx);
            String key = unquote(rule.substring(braceStart + 1, end).trim());
            Object stored = ctx.vars.get(key);
            sb.append(stored == null ? "" : JsEngine.stringify(stored));
            i = end + 1;
        }
        return sb.toString();
    }

    /** 从 open（'{' 下标）找配对的 '}' 下标，引号内不计深度；找不到返回 -1。 */
    private static int matchBrace(String s, int open) {
        int depth = 0;
        boolean inSingle = false;
        boolean inDouble = false;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inSingle) {
                if (c == '\'') inSingle = false;
                continue;
            }
            if (inDouble) {
                if (c == '"') inDouble = false;
                continue;
            }
            if (c == '\'') {
                inSingle = true;
            } else if (c == '"') {
                inDouble = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    /** 按深度 0（{}、[]、() 与引号之外）的分隔符切分。 */
    private static List<String> splitTopLevel(String s, char sep) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        boolean inSingle = false;
        boolean inDouble = false;
        int start = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inSingle) {
                if (c == '\'') inSingle = false;
                continue;
            }
            if (inDouble) {
                if (c == '"') inDouble = false;
                continue;
            }
            switch (c) {
                case '\'':
                    inSingle = true;
                    break;
                case '"':
                    inDouble = true;
                    break;
                case '{':
                case '[':
                case '(':
                    depth++;
                    break;
                case '}':
                case ']':
                case ')':
                    depth--;
                    break;
                default:
                    if (c == sep && depth == 0) {
                        out.add(s.substring(start, i));
                        start = i + 1;
                    }
                    break;
            }
        }
        out.add(s.substring(start));
        return out;
    }

    /** 找深度 0 的目标字符下标，找不到返回 -1。 */
    private static int indexOfTopLevel(String s, char target) {
        int depth = 0;
        boolean inSingle = false;
        boolean inDouble = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inSingle) {
                if (c == '\'') inSingle = false;
                continue;
            }
            if (inDouble) {
                if (c == '"') inDouble = false;
                continue;
            }
            switch (c) {
                case '\'':
                    inSingle = true;
                    break;
                case '"':
                    inDouble = true;
                    break;
                case '{':
                case '[':
                case '(':
                    depth++;
                    break;
                case '}':
                case ']':
                case ')':
                    depth--;
                    break;
                default:
                    if (c == target && depth == 0) {
                        return i;
                    }
                    break;
            }
        }
        return -1;
    }

    /**
     * 按字面分隔符在深度 0（{}、[]、() 与引号之外）切分，至少返回一段。
     * 用于 {@code ||} / {@code &&} / {@code %%} 组合切分，保护
     * {@code @put:{...}} 等花括号块内部的同名符号不被误切。
     */
    private static List<String> splitTopLevelStr(String s, String sep) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        boolean inSingle = false;
        boolean inDouble = false;
        int start = 0;
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (inSingle) {
                if (c == '\'') inSingle = false;
                i++;
                continue;
            }
            if (inDouble) {
                if (c == '"') inDouble = false;
                i++;
                continue;
            }
            switch (c) {
                case '\'':
                    inSingle = true;
                    i++;
                    break;
                case '"':
                    inDouble = true;
                    i++;
                    break;
                case '{':
                case '[':
                case '(':
                    depth++;
                    i++;
                    break;
                case '}':
                case ']':
                case ')':
                    depth--;
                    i++;
                    break;
                default:
                    if (depth == 0 && s.startsWith(sep, i)) {
                        out.add(s.substring(start, i));
                        i += sep.length();
                        start = i;
                    } else {
                        i++;
                    }
                    break;
            }
        }
        out.add(s.substring(start));
        return out;
    }

    /** 找字面子串在深度 0 的首个下标（规则同 splitTopLevelStr），找不到返回 -1。 */
    private static int indexOfTopLevelStr(String s, String sub) {
        int depth = 0;
        boolean inSingle = false;
        boolean inDouble = false;
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (inSingle) {
                if (c == '\'') inSingle = false;
                i++;
                continue;
            }
            if (inDouble) {
                if (c == '"') inDouble = false;
                i++;
                continue;
            }
            switch (c) {
                case '\'':
                    inSingle = true;
                    i++;
                    break;
                case '"':
                    inDouble = true;
                    i++;
                    break;
                case '{':
                case '[':
                case '(':
                    depth++;
                    i++;
                    break;
                case '}':
                case ']':
                case ')':
                    depth--;
                    i++;
                    break;
                default:
                    if (depth == 0 && s.startsWith(sub, i)) {
                        return i;
                    }
                    i++;
                    break;
            }
        }
        return -1;
    }

    /** 去掉成对引号；无成对引号时原样返回。 */
    private static String unquote(String s) {
        String lit = unquoteOrNull(s);
        return lit != null ? lit : s;
    }

    /** 被成对单/双引号包裹则返回去引号内容，否则返回 null。 */
    private static String unquoteOrNull(String s) {
        if (s != null && s.length() >= 2) {
            char a = s.charAt(0);
            char b = s.charAt(s.length() - 1);
            if ((a == '\'' && b == '\'') || (a == '"' && b == '"')) {
                return s.substring(1, s.length() - 1);
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // JS 规则处理（@js: / <js> / {{...}}）
    // ------------------------------------------------------------------

    /** JS 拆分结果：prefix 为 JS 之前的普通规则（可为空），code 为 JS 代码，
     * suffix 为 {@code </js>} 之后剩余的规则链（可为空，继续对 JS 结果求值）。 */
    private static class JsParts {
        String prefix = "";
        String code = "";
        String suffix = "";
    }

    /**
     * 判断规则是否为「原子 JS 单元」：整段 {@code @js:} / {@code <js>...</js>}
     * / {@code {{...}}}，或带尾部 {@code <js>} 的规则。原子单元在组合切分
     * （{@code ||} / {@code &&} / {@code %%}）时不被拆开。
     */
    private static boolean isAtomicJs(String rule) {
        if (rule == null) {
            return false;
        }
        String r = rule.trim();
        return wholeTemplateExpr(r) != null || splitJs(r) != null;
    }

    /**
     * 若规则整体就是一个 {@code {{...}}} 表达式，返回其中的表达式文本，
     * 否则返回 null。嵌套大括号的表达式（如含对象字面量）按首尾配对判断。
     */
    private static String wholeTemplateExpr(String rule) {
        if (rule == null) {
            return null;
        }
        String r = rule.trim();
        if (!r.startsWith("{{") || !r.endsWith("}}") || r.length() < 5) {
            return null;
        }
        // 确认首个 {{ 与末尾 }} 配对（中间没有提前闭合的 }}）
        int depth = 0;
        for (int i = 0; i < r.length(); i++) {
            if (r.startsWith("{{", i)) {
                depth++;
                i++;
            } else if (r.startsWith("}}", i)) {
                depth--;
                if (depth == 0 && i != r.length() - 2) {
                    return null; // 提前闭合：不是整段表达式
                }
                i++;
            }
        }
        return depth == 0 ? r.substring(2, r.length() - 2) : null;
    }

    /**
     * 拆分 JS 段：{@code @js:code}、{@code <js>code</js>}、
     * {@code prefix<js>code</js>}，以及 Legado 常见的「前段规则 + 尾部
     * {@code @js:}」形态——{@code @js:} 可跟在前段规则之后（以换行分隔，
     * 如 {@code id.article@p@html\n@js:...多行脚本}，或直接作为链步
     * {@code ...@html@js:...}），其后全部文本（含多行）都是 JS 代码，
     * 入参为前段规则的结果。无 JS 段返回 null。
     */
    private static JsParts splitJs(String rule) {
        if (rule == null) {
            return null;
        }
        String r = rule.trim();
        String lower = r.toLowerCase(Locale.ROOT);
        if (lower.startsWith("@js:")) {
            JsParts parts = new JsParts();
            parts.code = r.substring(4);
            return parts;
        }
        int lt = lower.indexOf("<js>");
        int at = indexOfTrailingJs(r, lower);
        if (lt >= 0 && (at < 0 || lt < at)) {
            int end = lower.indexOf("</js>", lt);
            if (end < 0) {
                return null;
            }
            JsParts parts = new JsParts();
            parts.prefix = r.substring(0, lt).trim();
            parts.code = r.substring(lt + 4, end);
            parts.suffix = r.substring(end + 5).trim();
            return parts;
        }
        if (at >= 0) {
            JsParts parts = new JsParts();
            parts.prefix = r.substring(0, at).trim();
            parts.code = r.substring(at + 4);
            return parts;
        }
        return null;
    }

    /**
     * 找尾部 {@code @js:} 段的起始下标（不含规则开头位置）。接受条件：
     * 前缀 trim 后非空、引号成对（避免误伤字符串内容）、{@code @} 前一字符
     * 不是 {@code /} 或引号（避免误伤 URL / 属性值）。找不到返回 -1。
     */
    private static int indexOfTrailingJs(String r, String lower) {
        int idx = lower.indexOf("@js:", 1);
        while (idx > 0) {
            String prefix = r.substring(0, idx);
            char prev = r.charAt(idx - 1);
            if (!prefix.trim().isEmpty() && prev != '/' && prev != '"' && prev != '\''
                    && quotesBalanced(prefix)) {
                return idx;
            }
            idx = lower.indexOf("@js:", idx + 1);
        }
        return -1;
    }

    /** 规则最后一个 {@code @} 步骤是否为文本类提取器（text/html/textNodes/ownText）。 */
    private static boolean prefixEndsWithExtractor(String rule) {
        if (rule == null) {
            return false;
        }
        String p = rule.trim();
        int at = p.lastIndexOf('@');
        if (at < 0) {
            return false;
        }
        return TEXT_EXTRACTORS.contains(
                p.substring(at + 1).trim().toLowerCase(Locale.ROOT));
    }

    /** 前缀最后一步是否为多命中属性提取器（href/src/data-* 等）。 */
    private static boolean prefixEndsWithAttr(String rule) {
        if (rule == null) {
            return false;
        }
        String p = rule.trim();
        int at = p.lastIndexOf('@');
        if (at < 0) {
            return false;
        }
        String last = p.substring(at + 1).trim();
        String lower = last.toLowerCase(Locale.ROOT);
        return SINGLE_WORD.matcher(last).matches()
                && (KNOWN_ATTRS.contains(lower) || lower.startsWith("data-"));
    }

    /**
     * JS 段前缀规则的字符串求值：前缀以文本提取器结尾时（如正文规则
     * {@code id.article@p@html}），把全部命中元素提取后以换行拼接为一个
     * 字符串作为 JS 入参——只取首个元素会让多段正文在 @js 加工时丢段；
     * 其余形态与普通单值字符串求值一致（取首个非空）。
     */
    private static Object evalJsPrefixString(RuleContext ctx, Object base, String prefixRule) {
        if (prefixEndsWithExtractor(prefixRule) || prefixEndsWithAttr(prefixRule)) {
            List<String> parts = evalPlainStrings(ctx, base, prefixRule);
            return String.join("\n", parts);
        }
        if (isJsonRule(prefixRule)) {
            // v2.2.9：JSONPath 前缀同理须全量拼接——Legado 里多命中
            // 结果以换行拼成一个字符串交给 <js> 的 result，吉站漫画
            // 正文规则正是 result.split("\n") 逐行拼 CDN 前缀；此前
            // 走 evalPlainString 只取首个命中，JS 永远只拿到第一张图
            // 的路径（旧接口存活时表现为每章只有 1 图）。
            List<String> parts = evalPlainStrings(ctx, base, prefixRule);
            return String.join("\n", parts);
        }
        return evalPlainString(ctx, base, prefixRule);
    }

    /**
     * @js 代码执行前预处理（v2.3.11）：先做 {{...}} / {$...} 模板替换
     * （以当前条目为 base——全免 bookUrl 的 @js 里 {{$.comic_id}} 此前
     * 原样残留、md5 sign 必然算错），再替换代码内嵌的 @get:{key}
     * （全免 chapterUrl 的 cid='@get:{cid}' 即此形态；atomic JS 规则
     * 在外层预处理被跳过，只能在这里补）。均为 Legado 既有语义。
     */
    private static String prepareJsCode(RuleContext ctx, Object result, String code) {
        String text = substituteTemplates(ctx, result, code).text;
        if (text.contains("@get:{")) {
            text = replaceInlineGets(ctx, text);
        }
        return text;
    }

    /** 粗略判断文本中单/双引号是否成对（忽略转义，仅用于 @js: 边界启发）。 */
    private static boolean quotesBalanced(String s) {
        int single = 0;
        int dbl = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\'') {
                single++;
            } else if (c == '"') {
                dbl++;
            }
        }
        return single % 2 == 0 && dbl % 2 == 0;
    }

    /** {{...}} 替换结果：literal=true 表示整条规则应按字面量字符串返回。 */
    static class TemplateResult {
        String text = "";
        boolean literal = false;
    }

    /**
     * 替换规则文本中内嵌的 {@code {{expr}}}：逐个求值（result=base）并拼回。
     * 若替换后剩余文本不构成任何已知规则形态（典型为 URL 构造：
     * {@code /book/{{result.id}}.html}），标记 literal，调用方直接返回文本。
     * 求值失败的表达式替换为空串（与旧版跳过行为一致，不中断其余部分）。
     */
    static TemplateResult substituteTemplates(RuleContext ctx, Object base, String rule) {
        TemplateResult out = new TemplateResult();
        if (rule == null || (!rule.contains("{{") && !rule.contains("{$"))) {
            out.text = rule == null ? "" : rule;
            return out;
        }
        StringBuilder sb = new StringBuilder();
        StringBuilder outside = new StringBuilder(); // {{}} 之外的原文（判断字面量用）
        boolean any = false;
        int i = 0;
        while (i < rule.length()) {
            int start = rule.indexOf("{{", i);
            int single = rule.indexOf("{$", i);
            if (single >= 0 && (start < 0 || single < start)) {
                // v2.3.11：单括号 JSONPath 模板 {$.id} / {$..fileName}
                // （Legado URL 字段常用形态，MangaDex bookUrl/coverUrl
                // 即此写法）——此前只认 {{}}，单括号原样残留导致 URL
                // 拼装失败、整源搜索结果被过滤。仅处理 $ 开头的
                // JSONPath 形态，不碰 JS 代码里的普通花括号。
                int close = rule.indexOf('}', single + 2);
                if (close < 0) {
                    sb.append(rule.substring(i));
                    outside.append(rule.substring(i));
                    break;
                }
                sb.append(rule, i, single);
                outside.append(rule, i, single);
                String expr = rule.substring(single + 1, close).trim();
                List<Object> nodes = evalJsonPath(base, expr);
                sb.append(nodes.isEmpty() ? "" : scalarString(nodes.get(0)));
                any = true;
                i = close + 1;
                continue;
            }
            if (start < 0) {
                sb.append(rule.substring(i));
                outside.append(rule.substring(i));
                break;
            }
            int end = rule.indexOf("}}", start + 2);
            if (end < 0) {
                sb.append(rule.substring(i));
                outside.append(rule.substring(i));
                break;
            }
            sb.append(rule, i, start);
            outside.append(rule, i, start);
            String expr = rule.substring(start + 2, end);
            if (expr.trim().startsWith("@@")) {
                // Legado 模板嵌规则：{{@@选择器@提取器}} 表示把内层文本当规则
                // 对 base 求值，而不是 JS 表达式。旧实现一律走 JS 求值，
                // 这类表达式必然语法错误被吞成空串——书源用模板拼 intro 时
                // （如「🔔 更新时间：{{@@…}}」）只剩字面标签、值全空
                // （v1.0.7 修复：笔趣阁132《活着》详情简介为空）。
                sb.append(evalSingleString(ctx, base, expr.trim()));
            } else if (isJsonRule(expr.trim())) {
                // 模板内嵌 JSONPath：{{$..id}}（吉站漫画 chapterUrl）——
                // $ 开头的表达式按 JSONPath 对 base 求值，取首个标量
                List<Object> nodes = evalJsonPath(base, expr.trim());
                sb.append(nodes.isEmpty() ? "" : scalarString(nodes.get(0)));
            } else {
                Object value = null;
                try {
                    value = ctx.js().evalExpr(expr, base);
                } catch (Throwable ignored) {
                    // JsEngine 内部已吞异常，这里仅兜底
                }
                sb.append(JsEngine.stringify(value));
            }
            any = true;
            i = end + 2;
        }
        out.text = sb.toString();
        if (any) {
            String rest = outside.toString();
            // {{}} 之外若不含规则链符号 @、不以已知规则前缀开头、且不是选择器形态，
            // 视为字面量（如 URL 拼接）。选择器形态的粗略特征：含 '.'/'#' 且不含 "://" 与 '/'
            boolean hasChain = rest.contains("@");
            boolean selectorLike = !rest.contains("://") && !rest.contains("/")
                    && (rest.contains(".") || rest.contains("#") || rest.contains("["));
            String restTrim = rest.trim();
            boolean knownPrefix = restTrim.startsWith("@css:") || restTrim.startsWith("@xpath:")
                    || restTrim.startsWith("$.") || restTrim.startsWith("$[")
                    || restTrim.startsWith(":") || restTrim.startsWith("//")
                    || restTrim.startsWith("class.") || restTrim.startsWith("id.")
                    || restTrim.startsWith("tag.");
            out.literal = !hasChain && !knownPrefix && !selectorLike;
        }
        return out;
    }

    /** JS 返回值转元素列表：List 原样、Elements 展开、Element/标量/Map 单元素包装。 */
    private static List<Object> jsToElements(Object value) {
        List<Object> out = new ArrayList<>();
        if (value == null) {
            return out;
        }
        if (value instanceof List) {
            for (Object item : (List<?>) value) {
                if (item != null) {
                    out.add(item);
                }
            }
            return out;
        }
        if (value instanceof Elements) {
            out.addAll((Elements) value);
            return out;
        }
        out.add(value);
        return out;
    }

    /** JS 返回值转字符串列表。 */
    private static List<String> jsToStrings(Object value) {
        List<String> out = new ArrayList<>();
        if (value == null) {
            return out;
        }
        if (value instanceof List) {
            for (Object item : (List<?>) value) {
                String s = JsEngine.stringify(item);
                if (!s.isEmpty()) {
                    out.add(s);
                }
            }
            return out;
        }
        String s = JsEngine.stringify(value);
        if (!s.isEmpty()) {
            out.add(s);
        }
        return out;
    }

    // ------------------------------------------------------------------
    // XPath 规则（JsoupXpath）
    // ------------------------------------------------------------------

    /** XPath 规则判定：{@code @xpath:} 前缀（大小写不敏感）或以 {@code //} 开头。 */
    static boolean isXPathRule(String rule) {
        if (rule == null) {
            return false;
        }
        String r = rule.trim();
        return r.toLowerCase(Locale.ROOT).startsWith("@xpath:") || r.startsWith("//");
    }

    /** XPath 求值产物：节点列表（Element 或 String）+ 尾部提取器（可为 null）。 */
    private static class XPathOutcome {
        final List<Object> nodes = new ArrayList<>();
        String extractor;
    }

    private static String evalXPathString(Object base, String rule) {
        XPathOutcome xo = evalXPathNodes(base, rule);
        if (xo.nodes.isEmpty()) {
            return "";
        }
        return xpathNodeString(xo.nodes.get(0), xo.extractor);
    }

    /** XPath 节点转字符串：字符串节点直用；元素节点按提取器（缺省 text）。 */
    private static String xpathNodeString(Object node, String extractor) {
        if (node == null) {
            return "";
        }
        if (node instanceof String) {
            return (String) node;
        }
        if (node instanceof Element) {
            Element el = (Element) node;
            return extract(el, extractor == null ? "text" : extractor);
        }
        return scalarString(node);
    }

    /**
     * 执行 XPath 并归一化节点。base 为 Document 时用 JXDocument 全文求值；
     * 为 Element 时以该元素为上下文相对求值（{@code //}、{@code .//}、{@code /}
     * 均限定在其子树内，与 Legado 的元素级 XPath 语义一致）。
     * 规则尾部可带一个 {@code @提取器} 步骤（如 {@code @text}、{@code @href}），
     * 仅当该 {@code @} 位于括号 / 引号之外时才拆分，避免误伤谓词中的 {@code @attr}。
     */
    private static XPathOutcome evalXPathNodes(Object base, String rule) {
        XPathOutcome out = new XPathOutcome();
        String r = rule.trim();
        if (r.toLowerCase(Locale.ROOT).startsWith("@xpath:")) {
            r = r.substring(7).trim();
        }
        // 拆尾部提取器
        int at = findTrailingExtractorAt(r);
        if (at > 0) {
            out.extractor = canonicalExtractor(
                    r.substring(at + 1).toLowerCase(Locale.ROOT));
            if (!TEXT_EXTRACTORS.contains(out.extractor.toLowerCase(Locale.ROOT))) {
                out.extractor = r.substring(at + 1); // 属性名保留原样
            }
            r = r.substring(0, at);
            // 提取器以 /@href 形式书写时，拆分后会残留尾部斜杠，需去掉
            if (r.endsWith("/")) {
                r = r.substring(0, r.length() - 1);
            }
        }
        if (r.isEmpty()) {
            return out;
        }
        Element el = asElement(base);
        if (el == null) {
            return out;
        }
        try {
            List<JXNode> jxNodes;
            if (el instanceof Document) {
                jxNodes = JXDocument.create((Document) el).selN(r);
            } else {
                jxNodes = JXNode.create(el).sel(r);
            }
            if (jxNodes == null) {
                return out;
            }
            for (JXNode node : jxNodes) {
                if (node == null) {
                    continue;
                }
                if (node.isString()) {
                    out.nodes.add(node.asString());
                } else if (node.isElement()) {
                    out.nodes.add(node.asElement());
                } else if (node.isNumber()) {
                    out.nodes.add(node.asDouble());
                } else if (node.isBoolean()) {
                    out.nodes.add(String.valueOf(node.asBoolean()));
                } else {
                    String s = node.asString();
                    if (s != null) {
                        out.nodes.add(s);
                    }
                }
            }
        } catch (Throwable ignored) {
            // XPath 语法 / 求值异常：返回已收集部分（通常为空）
        }
        return out;
    }

    /**
     * 找尾部提取器步骤的 {@code @} 位置：要求 @ 在 [] 与引号之外，
     * 且其后是已知提取器名或任意属性名单词。找不到返回 -1。
     */
    private static int findTrailingExtractorAt(String xpath) {
        int depth = 0;
        boolean inSingle = false;
        boolean inDouble = false;
        int lastAt = -1;
        for (int i = 0; i < xpath.length(); i++) {
            char c = xpath.charAt(i);
            if (inSingle) {
                if (c == '\'') inSingle = false;
                continue;
            }
            if (inDouble) {
                if (c == '"') inDouble = false;
                continue;
            }
            switch (c) {
                case '\'':
                    inSingle = true;
                    break;
                case '"':
                    inDouble = true;
                    break;
                case '[':
                    depth++;
                    break;
                case ']':
                    depth--;
                    break;
                case '@':
                    if (depth == 0) {
                        lastAt = i;
                    }
                    break;
                default:
                    break;
            }
        }
        if (lastAt <= 0) {
            return -1;
        }
        String suffix = xpath.substring(lastAt + 1);
        String lower = suffix.toLowerCase(Locale.ROOT);
        if (TEXT_EXTRACTORS.contains(lower) || KNOWN_ATTRS.contains(lower)
                || lower.startsWith("data-")) {
            return lastAt;
        }
        return -1;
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
        } else if (r.toLowerCase(Locale.ROOT).startsWith("@css:")) {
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
        // 单步规则且该步本身就是提取器：直接作用于 base 元素自身。
        // Legado 里 chapterName=text、chapterUrl=href 这类写法极常见（列表项
        // 本身就是 <a>），旧实现把 "text"/"href" 当标签选择器去 select，
        // 必然落空，导致整表目录/字段被判空（v1.0.2 修复：速读谷目录为空）。
        if (steps.size() == 1) {
            String only = steps.get(0);
            String onlyLower = only.toLowerCase(Locale.ROOT);
            if (TEXT_EXTRACTORS.contains(onlyLower)) {
                result.extractor = canonicalExtractor(onlyLower);
                result.elements.add(base);
                return result;
            }
            if (SINGLE_WORD.matcher(only).matches()
                    && (KNOWN_ATTRS.contains(onlyLower) || onlyLower.startsWith("data-"))
                    && base.hasAttr(only)) {
                result.extractor = only;
                result.elements.add(base);
                return result;
            }
        }
        String last = steps.get(steps.size() - 1);
        String lastLower = last.toLowerCase(Locale.ROOT);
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
            Integer excludeIndex = null;
            String selectorPart = step;
            Matcher m = TRAILING_INDEX.matcher(step);
            if (m.matches() && !m.group(1).isEmpty()) {
                selectorPart = m.group(1);
                index = parseIndex(m.group(2));
            } else {
                Matcher ex = TRAILING_EXCLUDE.matcher(step);
                if (ex.matches() && !ex.group(1).isEmpty()) {
                    selectorPart = ex.group(1);
                    excludeIndex = parseIndex(ex.group(2));
                }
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
            } else if (excludeIndex != null && excludeIndex >= 0
                    && excludeIndex < next.size()) {
                next.remove((int) excludeIndex);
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
            // Legado 语义：class. 后的内容照抄 HTML 的 class 属性值，多类名以
            // 空格分隔、同挂在一个元素上（如 class.stui-content__playlist
            // clearfix），须转成 .a.b 复合类选择器。旧实现原样拼成 ".a b"，
            // 被 jsoup 当后代选择器（找 <b> 标签）恒落空——用 stui/Maccms 等
            // 模板的书源目录/搜索/正文恒为空（v2.3.0 修复；尾部 .N 索引已在
            // evalSteps 里先行剥离，不受影响）。已带 ./ # 前缀的 token 原样保留。
            String rest = step.substring(6).trim();
            if (rest.isEmpty()) {
                return step;
            }
            StringBuilder sb = new StringBuilder();
            for (String tok : rest.split("\\s+")) {
                if (tok.isEmpty()) {
                    continue;
                }
                if (tok.charAt(0) == '.' || tok.charAt(0) == '#') {
                    sb.append(tok);
                } else {
                    sb.append('.').append(tok);
                }
            }
            return sb.toString();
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
                    String lower = extractor.toLowerCase(Locale.ROOT);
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
                || r.toLowerCase(Locale.ROOT).startsWith("@json:");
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
        if (path.toLowerCase(Locale.ROOT).startsWith("@json:")) {
            path = path.substring(6).trim();
        }
        if (path.startsWith("$")) {
            path = path.substring(1);
        }
        List<Object> current = new ArrayList<>();
        current.add(root);
        boolean recurse = false;
        for (Object token : tokenizeJsonPath(path)) {
            if (token == RECURSE) {
                // `..` 递归下降标记：作用于紧随其后的一个 token
                recurse = true;
                continue;
            }
            List<Object> next = new ArrayList<>();
            if (token instanceof String) {
                String name = (String) token;
                for (Object node : current) {
                    if (recurse) {
                        collectRecursiveName(node, name, next);
                    } else {
                        applyJsonName(node, name, next);
                    }
                }
            } else if (token instanceof Integer) {
                int idx = (Integer) token;
                List<Object> lists = new ArrayList<>();
                for (Object node : current) {
                    if (recurse) {
                        collectLists(node, lists);
                    } else if (node instanceof List) {
                        lists.add(node);
                    }
                }
                for (Object ln : lists) {
                    List<?> list = (List<?>) ln;
                    int i = idx < 0 ? list.size() + idx : idx;
                    if (i >= 0 && i < list.size() && list.get(i) != null) {
                        next.add(list.get(i));
                    }
                }
            } else {
                // 通配 *
                for (Object node : current) {
                    if (recurse) {
                        collectRecursiveValues(node, next);
                    } else if (node instanceof List) {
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
            recurse = false;
            current = next;
            if (current.isEmpty()) {
                break;
            }
        }
        out.addAll(current);
        return out;
    }

    /**
     * 递归下降取字段（JSONPath {@code ..name}）：先序遍历节点及其全部后代，
     * 凡 Map 含该 key 就收其值（吉站漫画 {@code $..chapters[*]}、
     * {@code $..title}、{@code {{$..id}}} 依赖此语义；此前 {@code ..} 被当作
     * 单个 {@code .}，深层字段永远找不到）。
     */
    private static void collectRecursiveName(Object node, String name, List<Object> out) {
        if (node instanceof Map) {
            Map<?, ?> map = (Map<?, ?>) node;
            Object v = map.get(name);
            if (v != null) {
                out.add(v);
            }
            for (Object child : map.values()) {
                collectRecursiveName(child, name, out);
            }
        } else if (node instanceof List) {
            for (Object child : (List<?>) node) {
                collectRecursiveName(child, name, out);
            }
        }
    }

    /** 递归下降通配（{@code ..*}）：收集全部后代值（不含节点自身）。 */
    private static void collectRecursiveValues(Object node, List<Object> out) {
        if (node instanceof Map) {
            for (Object v : ((Map<?, ?>) node).values()) {
                if (v != null) {
                    out.add(v);
                    collectRecursiveValues(v, out);
                }
            }
        } else if (node instanceof List) {
            for (Object v : (List<?>) node) {
                if (v != null) {
                    out.add(v);
                    collectRecursiveValues(v, out);
                }
            }
        }
    }

    /** 收集节点自身及全部后代中的 List 节点（供 {@code ..[n]} 用）。 */
    private static void collectLists(Object node, List<Object> out) {
        if (node instanceof List) {
            out.add(node);
            for (Object child : (List<?>) node) {
                collectLists(child, out);
            }
        } else if (node instanceof Map) {
            for (Object child : ((Map<?, ?>) node).values()) {
                collectLists(child, out);
            }
        }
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
                if (i + 1 < n && path.charAt(i + 1) == '.') {
                    tokens.add(RECURSE);
                    i += 2;
                } else {
                    i++;
                }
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

    /** 递归下降（{@code ..}）token 哨兵。 */
    private static final Object RECURSE = new Object();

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
