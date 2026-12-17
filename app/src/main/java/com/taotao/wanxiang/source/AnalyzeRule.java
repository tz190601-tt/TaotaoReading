package com.taotao.wanxiang.source;

import com.taotao.wanxiang.util.Json;
import com.taotao.wanxiang.util.RegexGuard;
import com.taotao.wanxiang.util.ReplaceRules;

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

public final class AnalyzeRule {

    private AnalyzeRule() {
    }

    private static final Set<String> TEXT_EXTRACTORS = new HashSet<>(Arrays.asList(
            "text", "owntext", "html", "textnodes"));

    private static final Set<String> KNOWN_ATTRS = new HashSet<>(Arrays.asList(
            "href", "src", "alt", "title", "content", "value", "action", "poster",
            "data-src", "data-original", "data-url", "data-href", "data-link"));

    private static final Pattern TRAILING_INDEX = Pattern.compile("^(.*)\\.(-?\\d+)$");

    private static final Pattern TRAILING_EXCLUDE = Pattern.compile("^(.*)!(\\d+)$");

    private static final Pattern PURE_INDEX = Pattern.compile("^-?\\d+$");

    private static final Pattern SINGLE_WORD = Pattern.compile("^[A-Za-z][\\w-]*$");

    public static List<Object> getElements(Object base, String rule) {
        return getElements(new RuleContext(null), base, rule);
    }

    public static String getString(Object base, String rule) {
        return getString(new RuleContext(null), base, rule);
    }

    public static List<String> getStrings(Object base, String rule) {
        return getStrings(new RuleContext(null), base, rule);
    }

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

                    if (result.size() > 50000) {
                        return new ArrayList<>(result.subList(0, 50000));
                    }
                    return result;
                }
            }
        } catch (Exception | StackOverflowError ignored) {

        }
        return empty;
    }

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

        }
        return "";
    }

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

        }
        return empty;
    }

    private static final Pattern HTML_TAG_LIKE = Pattern.compile(
            "</?[A-Za-z][A-Za-z0-9-]*"
                    + "(\\s+[A-Za-z_:][\\w:.-]*(\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s\"'=<>`]+))?)*"
                    + "\\s*/?>");

    public static String stripHtml(String s) {
        if (s == null) {
            return "";
        }

        boolean hasTag;
        try {
            hasTag = com.taotao.wanxiang.util.RegexGuard.matcher(HTML_TAG_LIKE, s).find();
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

    private static String[] splitOrSegments(String rule) {
        if (isAtomicJs(rule.trim())) {
            return new String[]{rule};
        }
        List<String> parts = splitTopLevelStr(rule, "||");
        return parts.toArray(new String[0]);
    }

    private static class ReplaceSpec {
        String body;
        String pattern;
        String replacement = "";
    }

    private static ReplaceSpec splitReplace(String segment) {
        ReplaceSpec spec = new ReplaceSpec();
        String seg = segment == null ? "" : segment.trim();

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

            result = evalSingleString(ctx, base, body);
        } else {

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

                Pattern compiled = spec.pattern.length() > RegexGuard.MAX_PATTERN_CHARS
                        ? null : ReplaceRules.compileCached(spec.pattern, 0);
                if (compiled != null) {

                    result = RegexGuard.replaceAllUntil(compiled, result,
                            spec.replacement, ctx.regexDeadlineNanos());
                }
            } catch (Exception ignored) {

            }
        }
        return result;
    }

    private static List<Object> evalElementsSegment(RuleContext ctx, Object base, String segment) {
        List<Object> out = new ArrayList<>();
        if (segment == null) {
            return out;
        }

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

            Pattern compiled = spec.pattern.length() > RegexGuard.MAX_PATTERN_CHARS
                    ? null : ReplaceRules.compileCached(spec.pattern, 0);
            for (String s : result) {
                if (compiled == null) {
                    cleaned.add(s);
                    continue;
                }
                try {
                    cleaned.add(RegexGuard.replaceAllUntil(compiled, s,
                            spec.replacement, ctx.regexDeadlineNanos()));
                } catch (Exception ignored) {
                    cleaned.add(s);
                }
            }
            result = cleaned;
        }
        return result;
    }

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

    private static String evalSingleString(RuleContext ctx, Object base, String rule) {
        if (rule == null || rule.isEmpty()) {
            return "";
        }
        String r = rule.trim();
        if (!isAtomicJs(r) && !isXPathRule(r)) {

            r = extractPuts(ctx, base, r);
            if (!isJsonRule(r)) {
                if (hasInlineGet(r)) {

                    r = replaceInlineGets(ctx, r);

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

        String wholeExpr = wholeTemplateExpr(r);
        if (wholeExpr != null) {
            String e = wholeExpr.trim();
            if (e.startsWith("@@")) {

                return evalSingleString(ctx, base, e);
            }
            if (isJsonRule(e)) {

                return evalPlainString(ctx, base, e);
            }
            return JsEngine.stringify(ctx.js().evalExpr(wholeExpr, base));
        }

        JsParts js = splitJs(r);
        if (js != null) {
            Object result;
            if (js.prefix.isEmpty()) {
                result = base;
            } else {

                TemplateResult ptr = substituteTemplates(ctx, base, js.prefix);
                result = ptr.literal ? ptr.text : evalJsPrefixString(ctx, base, ptr.text);
            }
            Object value = ctx.js().eval(prepareJsCode(ctx, result, js.code), result);
            if (!js.suffix.isEmpty()) {
                return evalSingleString(ctx, value, js.suffix);
            }
            return JsEngine.stringify(value);
        }

        TemplateResult tr = substituteTemplates(ctx, base, r);
        if (tr.literal) {
            return tr.text;
        }
        return evalPlainString(ctx, base, tr.text);
    }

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

    private static String evalPlainString(RuleContext ctx, Object base, String rule) {
        if (rule == null || rule.isEmpty()) {
            return "";
        }
        String r = rule.trim();
        if (isXPathRule(r)) {
            return evalXPathString(base, r);
        }
        if ((base instanceof Map || base instanceof List) && isBareJsonKey(r)) {
            r = "$." + r;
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
            return evalRegex(ctx, base, r.substring(1));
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
            r = "$." + r;
        }
        if (isJsonRule(r)) {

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
            String s = evalRegex(ctx, base, r.substring(1));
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

    private static String evalRegex(RuleContext ctx, Object base, String regex) {
        if (regex == null || regex.isEmpty()
                || regex.length() > RegexGuard.MAX_PATTERN_CHARS) {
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

            Pattern compiled = ReplaceRules.compileCached(regex, Pattern.DOTALL);
            if (compiled == null) {
                return "";
            }
            Matcher m = RegexGuard.matcherUntil(compiled, text, ctx.regexDeadlineNanos());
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

    private static class GetRef {
        String key = "";
        String right = "";
    }

    private static String extractPuts(RuleContext ctx, Object base, String rule) {
        String r = rule;
        for (int guard = 0; guard < 16; guard++) {
            int idx = r.indexOf("@put:{");
            if (idx < 0) {
                break;
            }
            int braceStart = idx + 5;
            int end = matchBrace(r, braceStart);
            if (end < 0) {
                break;
            }
            applyPutMap(ctx, base, r.substring(braceStart + 1, end));
            r = (r.substring(0, idx) + r.substring(end + 1)).trim();
        }
        return r;
    }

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

    private static String evalRuleString(RuleContext ctx, Object base, String rule) {
        try {
            for (String segment : splitOrSegments(rule)) {
                String v = evalStringSegment(ctx, base, segment);
                if (v != null && !v.trim().isEmpty()) {
                    return v.trim();
                }
            }
        } catch (Exception ignored) {

        }
        return "";
    }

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

    private static boolean hasInlineGet(String rule) {
        int idx = rule.indexOf("@get:{");
        return idx > 0 && rule.substring(0, idx).contains("://");
    }

    private static boolean isUrlLiteral(String rule) {
        String t = rule.trim();
        return (t.startsWith("http://") || t.startsWith("https://"))
                && !t.contains("@") && !t.contains("{{") && !t.contains("{$");
    }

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

    private static String unquote(String s) {
        String lit = unquoteOrNull(s);
        return lit != null ? lit : s;
    }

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

    private static class JsParts {
        String prefix = "";
        String code = "";
        String suffix = "";
    }

    private static boolean isAtomicJs(String rule) {
        if (rule == null) {
            return false;
        }
        String r = rule.trim();
        return wholeTemplateExpr(r) != null || splitJs(r) != null;
    }

    private static String wholeTemplateExpr(String rule) {
        if (rule == null) {
            return null;
        }
        String r = rule.trim();
        if (!r.startsWith("{{") || !r.endsWith("}}") || r.length() < 5) {
            return null;
        }

        int depth = 0;
        for (int i = 0; i < r.length(); i++) {
            if (r.startsWith("{{", i)) {
                depth++;
                i++;
            } else if (r.startsWith("}}", i)) {
                depth--;
                if (depth == 0 && i != r.length() - 2) {
                    return null;
                }
                i++;
            }
        }
        return depth == 0 ? r.substring(2, r.length() - 2) : null;
    }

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

    private static Object evalJsPrefixString(RuleContext ctx, Object base, String prefixRule) {
        if (prefixEndsWithExtractor(prefixRule) || prefixEndsWithAttr(prefixRule)) {
            List<String> parts = evalPlainStrings(ctx, base, prefixRule);
            return String.join("\n", parts);
        }
        if (isJsonRule(prefixRule)) {

            List<String> parts = evalPlainStrings(ctx, base, prefixRule);
            return String.join("\n", parts);
        }
        return evalPlainString(ctx, base, prefixRule);
    }

    private static String prepareJsCode(RuleContext ctx, Object result, String code) {
        if (code == null) {
            return "";
        }
        if (!code.contains("{{") && !code.contains("{$") && !code.contains("@get:{")) {
            return code;
        }

        StringBuilder sb = new StringBuilder(code.length() + 32);
        char quote = 0;
        int i = 0;
        while (i < code.length()) {
            char c = code.charAt(i);
            if (quote != 0 && c == '\\' && i + 1 < code.length()) {
                sb.append(c).append(code.charAt(i + 1));
                i += 2;
                continue;
            }

            String value = null;
            int consumed = 0;
            if (code.startsWith("{{", i)) {
                int end = code.indexOf("}}", i + 2);
                if (end >= 0) {
                    value = templateValue(ctx, result, code.substring(i + 2, end));
                    consumed = end + 2 - i;
                }
            } else if (code.startsWith("{$", i)) {
                int close = code.indexOf('}', i + 2);
                if (close >= 0) {
                    List<Object> nodes = evalJsonPath(result,
                            code.substring(i + 1, close).trim());
                    value = nodes.isEmpty() ? "" : scalarString(nodes.get(0));
                    consumed = close + 1 - i;
                }
            } else if (code.startsWith("@get:{", i)) {
                int braceStart = i + 5;
                int end = matchBrace(code, braceStart);
                if (end >= 0) {
                    String key = unquote(code.substring(braceStart + 1, end).trim());
                    Object stored = ctx.vars.get(key);
                    value = stored == null ? "" : JsEngine.stringify(stored);
                    consumed = end + 1 - i;
                }
            }
            if (value != null) {
                sb.append(quote != 0 ? escapeJsStringContent(value, quote) : value);
                i += consumed;
                continue;
            }
            if (c == '\'' || c == '"' || c == '`') {
                if (quote == 0) {
                    quote = c;
                } else if (quote == c) {
                    quote = 0;
                }
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    private static String templateValue(RuleContext ctx, Object base, String expr) {
        String e = expr.trim();
        if (e.startsWith("@@")) {
            return evalSingleString(ctx, base, e);
        }
        if (isJsonRule(e)) {
            List<Object> nodes = evalJsonPath(base, e);
            return nodes.isEmpty() ? "" : scalarString(nodes.get(0));
        }
        try {
            return JsEngine.stringify(ctx.js().evalExpr(expr, base));
        } catch (Throwable ignored) {
            return "";
        }
    }

    static String escapeJsStringContent(String value, char quote) {
        StringBuilder sb = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                default:
                    if (c == quote) {
                        sb.append('\\').append(c);
                    } else if (quote == '`' && c == '$'
                            && i + 1 < value.length() && value.charAt(i + 1) == '{') {
                        sb.append("\\$");
                    } else if (c < 0x20 || c == '\u2028' || c == '\u2029') {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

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

    static class TemplateResult {
        String text = "";
        boolean literal = false;
    }

    static TemplateResult substituteTemplates(RuleContext ctx, Object base, String rule) {
        TemplateResult out = new TemplateResult();
        if (rule == null || (!rule.contains("{{") && !rule.contains("{$"))) {
            out.text = rule == null ? "" : rule;
            return out;
        }
        StringBuilder sb = new StringBuilder();
        StringBuilder outside = new StringBuilder();
        boolean any = false;
        int i = 0;
        while (i < rule.length()) {
            int start = rule.indexOf("{{", i);
            int single = rule.indexOf("{$", i);
            if (single >= 0 && (start < 0 || single < start)) {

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

                sb.append(evalSingleString(ctx, base, expr.trim()));
            } else if (isJsonRule(expr.trim())) {

                List<Object> nodes = evalJsonPath(base, expr.trim());
                sb.append(nodes.isEmpty() ? "" : scalarString(nodes.get(0)));
            } else {
                Object value = null;
                try {
                    value = ctx.js().evalExpr(expr, base);
                } catch (Throwable ignored) {

                }
                sb.append(JsEngine.stringify(value));
            }
            any = true;
            i = end + 2;
        }
        out.text = sb.toString();
        if (any) {
            String rest = outside.toString();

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

    static boolean isXPathRule(String rule) {
        if (rule == null) {
            return false;
        }
        String r = rule.trim();
        return r.toLowerCase(Locale.ROOT).startsWith("@xpath:") || r.startsWith("//");
    }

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

    private static XPathOutcome evalXPathNodes(Object base, String rule) {
        XPathOutcome out = new XPathOutcome();
        String r = rule.trim();
        if (r.toLowerCase(Locale.ROOT).startsWith("@xpath:")) {
            r = r.substring(7).trim();
        }

        int at = findTrailingExtractorAt(r);
        if (at > 0) {
            out.extractor = canonicalExtractor(
                    r.substring(at + 1).toLowerCase(Locale.ROOT));
            if (!TEXT_EXTRACTORS.contains(out.extractor.toLowerCase(Locale.ROOT))) {
                out.extractor = r.substring(at + 1);
            }
            r = r.substring(0, at);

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

        }
        return out;
    }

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

    private static class HtmlResult {
        final List<Element> elements = new ArrayList<>();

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
                return lower;
        }
    }

    private static List<Element> evalSteps(Element base, List<String> steps, boolean css) {
        List<Element> current = new ArrayList<>();
        current.add(base);
        for (String rawStep : steps) {
            if (current.isEmpty()) {
                break;
            }
            String step = rawStep.trim();

            if (!css && step.equals("children")) {
                List<Element> next = new ArrayList<>();
                for (Element e : current) {
                    next.addAll(e.children());
                }
                current = next;
                continue;
            }

            if (PURE_INDEX.matcher(step).matches()) {
                current = pickIndex(current, parseIndex(step));
                continue;
            }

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

    private static String convertShorthand(String step) {
        if (step.startsWith("class.")) {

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
        if (step.startsWith("text.")) {
            String rest = step.substring(5).trim();
            if (!rest.isEmpty()) {
                return ":containsOwn(" + rest.replace(")", "\\)") + ")";
            }
        }
        return step;
    }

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

    static boolean isJsonRule(String rule) {
        if (rule == null) {
            return false;
        }
        String r = rule.trim();
        return r.startsWith("$.") || r.startsWith("$[")
                || r.toLowerCase(Locale.ROOT).startsWith("@json:");
    }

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

    private static final Object WILDCARD = new Object();

    private static final Object RECURSE = new Object();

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
