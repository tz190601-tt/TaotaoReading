package com.taotao.wanxiang.source;

import com.taotao.wanxiang.util.FriendlyError;
import com.taotao.wanxiang.util.Http;
import com.taotao.wanxiang.util.IntroCleaner;
import com.taotao.wanxiang.util.Json;
import com.taotao.wanxiang.util.ReplaceRules;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

import java.io.IOException;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

final class EngineSupport {

    private EngineSupport() {
    }

    static final int TIMEOUT_MS = 15000;

    static final int SEARCH_TIMEOUT_MS = 8000;

    static final long LIST_JS_BUDGET_MS = 12_000L;
    static final int MAX_SEARCH_RESULTS_PER_SOURCE = 60;
    static final int MAX_TOC_PAGES = 150;
    static final int MAX_CONTENT_PAGES = 10;
    static final int MAX_EXPLORE_RESULTS_PER_SOURCE = 300;
    static final int MAX_TOC_ITEMS = 30000;
    static final int MAX_CONTENT_CHARS = 4_000_000;
    static final int MAX_COMIC_IMAGES = 2000;

    static void log(String msg) {
        System.out.println("[TaotaoSource] " + msg);
    }

    static SourceEngine.SourceDataException emptyData(String message) {
        return new SourceEngine.SourceDataException(
                SourceEngine.SourceDataException.Kind.EMPTY, message);
    }

    static SourceEngine.SourceDataException invalidData(String message) {
        return new SourceEngine.SourceDataException(
                SourceEngine.SourceDataException.Kind.INVALID, message);
    }

    interface FetchObserver {
        void onFetch(String sourceUrl, SourceStats.Ring ring, boolean success,
                     SourceStats.FailKind kind);
    }

    static volatile FetchObserver fetchObserver;

    static void setFetchObserver(FetchObserver observer) {
        fetchObserver = observer;
    }

    static void notifyFetch(BookSource src, SourceStats.Ring ring, boolean success,
                            Throwable error) {
        FetchObserver o = fetchObserver;
        if (o == null || src == null || src.bookSourceUrl == null
                || src.bookSourceUrl.isEmpty()) {
            return;
        }
        try {
            o.onFetch(src.bookSourceUrl, ring, success,
                    success ? SourceStats.FailKind.NONE : SourceStats.classify(error));
        } catch (Throwable ignored) {

        }
    }

    static boolean looksLikeLoginBlock(Http.Response resp, String requestUrl) {
        if (resp == null) {
            return false;
        }
        if (resp.code == 401) {
            return true;
        }
        String f = resp.finalUrl == null ? "" : resp.finalUrl.toLowerCase(Locale.ROOT);
        return !f.isEmpty() && !f.equals(requestUrl == null ? "" : requestUrl.toLowerCase(Locale.ROOT))
                && (f.contains("/login") || f.contains("passport") || f.contains("signin")
                || f.contains("user/login") || f.contains("account/login"));
    }

    static Http.Response fetchPage(BookSource src, String rawUrl, String what)
            throws Exception {
        CharsetDecider.UrlOptions opt = CharsetDecider.parseUrlOptions(rawUrl);
        Map<String, String> headers = parseHeader(src == null ? null : src.header);
        headers.putAll(opt.headers);
        Http.Response resp;
        try {

            if (opt.body != null
                    || (opt.method != null && !"GET".equalsIgnoreCase(opt.method))) {
                resp = Http.request(opt.url,
                        opt.method == null ? "POST" : opt.method,
                        headers, opt.body, opt.charset, TIMEOUT_MS,
                        src == null ? null : src.bookSourceUrl);
            } else {
                resp = Http.get(opt.url, headers, TIMEOUT_MS, opt.charset,
                        src == null ? null : src.bookSourceUrl);
            }
        } catch (IOException e) {
            throw e;
        }
        if (looksLikeLoginBlock(resp, opt.url)) {
            throw new SourceEngine.LoginRequiredException(src, what, resp.code);
        }
        if (resp.code == 403 && src != null && LoginUrlResolver.hasLogin(src)) {

            throw new SourceEngine.LoginRequiredException(src, what, resp.code);
        }

        if (resp.code >= 400) {
            log("fetchPage HTTP " + resp.code + " 仍尝试解析响应体: "
                    + srcName(src) + " " + what + " url=" + opt.url);
        }
        return resp;
    }

    private static final Set<String> BLOCK_TAGS = new HashSet<>(Arrays.asList(
            "p", "div", "li", "tr", "h1", "h2", "h3", "h4", "h5", "h6",
            "blockquote", "section", "article", "header", "footer", "pre",
            "table", "ul", "ol", "dl", "dd", "dt", "figure", "figcaption",
            "main", "nav", "aside", "fieldset", "form", "hr", "td", "th"));

    static void cleanDisplayFields(SearchBook book) {
        if (book == null) {
            return;
        }
        book.name = AnalyzeRule.stripHtml(book.name);
        book.author = AnalyzeRule.stripHtml(book.author);
        book.intro = IntroCleaner.clean(AnalyzeRule.stripHtml(book.intro));
        book.lastChapter = AnalyzeRule.stripHtml(book.lastChapter);
        book.kind = AnalyzeRule.stripHtml(book.kind);
    }

    static void captureItemVars(BookSource src, SearchBook book,
                                        Map<String, Object> varsBefore, RuleContext ctx) {
        Map<String, Object> changed = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : ctx.vars.entrySet()) {
            if (!varsBefore.containsKey(e.getKey())
                    || !Objects.equals(varsBefore.get(e.getKey()), e.getValue())) {
                changed.put(e.getKey(), e.getValue());
            }
        }
        if (changed.isEmpty()) {
            return;
        }

        changed = SourceRuleState.deepCopyMap(changed);
        book.ruleVars = changed;
        String stateKey = SourceRuleState.key(src, book.bookUrl);
        if (stateKey != null) {
            Map<String, Object> merged = SourceRuleState.snapshot(stateKey);
            merged.putAll(changed);
            SourceRuleState.saveFrom(stateKey, merged);
        }
    }

    static void cleanDisplayFields(BookDetail detail) {
        if (detail == null) {
            return;
        }
        detail.name = AnalyzeRule.stripHtml(detail.name);
        detail.author = AnalyzeRule.stripHtml(detail.author);
        detail.intro = IntroCleaner.clean(AnalyzeRule.stripHtml(detail.intro));
        detail.lastChapter = AnalyzeRule.stripHtml(detail.lastChapter);
        detail.kind = AnalyzeRule.stripHtml(detail.kind);
    }

    static Map<String, String> effectiveExploreRule(BookSource src) {
        if (src == null) {
            return null;
        }
        Map<String, String> rule = src.ruleExplore;
        String bookList = rule == null ? null : rule.get("bookList");
        if (bookList == null || bookList.trim().isEmpty()) {
            return src.ruleSearch;
        }
        return rule;
    }

    static String resolveKindUrl(String baseUrl, String kindUrl) {
        if (kindUrl == null) {
            return "";
        }
        String t = kindUrl.trim();
        if (t.isEmpty()) {
            return "";
        }
        String lower = t.toLowerCase(Locale.ROOT);
        if (lower.startsWith("@js:") || lower.contains("<js>")) {
            return t;
        }
        int optIdx = t.indexOf(",{");
        if (optIdx > 0 && t.endsWith("}")) {
            return resolve(baseUrl, t.substring(0, optIdx)) + t.substring(optIdx);
        }
        return resolve(baseUrl, t);
    }

    static String applySourceReplace(String text, String replaceRegex) {
        return ReplaceRules.applySourceStyle(text, replaceRegex);
    }

    static RuleContext bookContext(BookSource src, String name, String author,
                                           String bookUrl, String tocUrl, String kind,
                                           String intro, String cover, String lastChapter) {
        RuleContext ctx = new RuleContext(src);

        ctx.jsBudgetEndMs = System.currentTimeMillis() + LIST_JS_BUDGET_MS;
        ctx.bookName = safe(name);
        ctx.bookAuthor = safe(author);
        ctx.bookUrl = safe(bookUrl);
        ctx.tocUrl = safe(tocUrl);
        ctx.bookKind = safe(kind);
        ctx.bookIntro = safe(intro);
        ctx.bookCover = safe(cover);
        ctx.lastChapter = safe(lastChapter);
        return ctx;
    }

    static String htmlToText(Element el) {
        if (el == null) {
            return "";
        }
        StringBuilder raw = new StringBuilder();
        walkNode(el, raw);
        String[] lines = raw.toString().split("\n", -1);
        StringBuilder out = new StringBuilder();
        boolean prevEmpty = true;
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty()) {
                if (!prevEmpty) {
                    out.append('\n');
                    prevEmpty = true;
                }
            } else {
                if (out.length() > 0 && !prevEmpty) {
                    out.append('\n');
                } else if (out.length() > 0 && prevEmpty && out.charAt(out.length() - 1) != '\n') {
                    out.append('\n');
                }
                out.append(t);
                prevEmpty = false;
            }
        }
        return out.toString().trim();
    }

    static void walkNode(Node node, StringBuilder sb) {
        if (node instanceof TextNode) {
            sb.append(((TextNode) node).getWholeText());
            return;
        }
        if (node instanceof Element) {
            Element el = (Element) node;
            String tag = el.tagName().toLowerCase(Locale.ROOT);
            if (tag.equals("script") || tag.equals("style")) {
                return;
            }
            if (tag.equals("br")) {
                sb.append('\n');
                return;
            }
            boolean block = BLOCK_TAGS.contains(tag);
            if (block) {
                sb.append('\n');
            }
            for (Node child : el.childNodes()) {
                walkNode(child, sb);
            }
            if (block) {
                sb.append('\n');
            }
        }
    }

    static String resolve(String base, String rel) {
        if (rel == null) {
            return "";
        }
        String r = rel.trim();
        if (r.isEmpty()) {
            return "";
        }
        if (r.regionMatches(true, 0, "http://", 0, 7)
                || r.regionMatches(true, 0, "https://", 0, 8)) {
            return r;
        }

        if (hasNonHttpScheme(r)) {
            return "";
        }
        if (base == null || base.isEmpty()) {
            return r;
        }
        try {
            return new URL(new URL(base), r).toString();
        } catch (Exception ignored) {

        }
        try {
            URL b = new URL(base);
            String authority = b.getProtocol() + "://" + b.getHost()
                    + (b.getPort() > 0 ? ":" + b.getPort() : "");
            if (r.startsWith("//")) {
                return b.getProtocol() + ":" + r;
            }
            if (r.startsWith("/")) {
                return authority + r;
            }
            String path = b.getPath() == null ? "" : b.getPath();
            int slash = path.lastIndexOf('/');
            String dir = slash >= 0 ? path.substring(0, slash + 1) : "/";
            return authority + dir + r;
        } catch (Exception e) {
            return r;
        }
    }

    static boolean hasNonHttpScheme(String r) {
        int colon = r.indexOf(':');
        if (colon <= 0) {
            return false;
        }
        for (int i = 0; i < colon; i++) {
            char c = r.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (i > 0 && ((c >= '0' && c <= '9') || c == '+' || c == '-' || c == '.'));
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    static Map<String, String> parseHeader(String headerJson) {
        Map<String, String> out = new LinkedHashMap<>();
        if (headerJson == null || headerJson.trim().isEmpty()) {
            return out;
        }
        try {
            out.putAll(flattenStringMap(Json.asObject(Json.parse(headerJson))));
            return out;
        } catch (RuntimeException ignored) {

        }
        parseHeaderLenient(headerJson, out);
        return out;
    }

    static void parseHeaderLenient(String text, Map<String, String> out) {
        int i = 0;
        int n = text.length();
        while (i < n) {

            while (i < n && text.charAt(i) != '\'' && text.charAt(i) != '"') {
                i++;
            }
            if (i >= n) {
                return;
            }
            StringBuilder key = new StringBuilder();
            i = readQuoted(text, i, key);
            if (i < 0) {
                return;
            }

            while (i < n && (Character.isWhitespace(text.charAt(i)) || text.charAt(i) == ':')) {
                i++;
            }
            if (i >= n) {
                return;
            }
            String value;
            char c = text.charAt(i);
            if (c == '\'' || c == '"') {
                StringBuilder val = new StringBuilder();
                i = readQuoted(text, i, val);
                if (i < 0) {
                    return;
                }
                value = val.toString();
            } else {
                int j = i;
                while (j < n && text.charAt(j) != ',' && text.charAt(j) != '}') {
                    j++;
                }
                value = text.substring(i, j).trim();
                i = j;
            }
            if (key.length() > 0) {
                out.put(key.toString(), value);
            }
        }
    }

    static int readQuoted(String text, int start, StringBuilder out) {
        char quote = text.charAt(start);
        int i = start + 1;
        int n = text.length();
        while (i < n) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < n) {
                char e = text.charAt(i + 1);
                if (e == 'n') {
                    out.append('\n');
                } else if (e == 't') {
                    out.append('\t');
                } else if (e == 'r') {
                    out.append('\r');
                } else {
                    out.append(e);
                }
                i += 2;
            } else if (c == quote) {
                return i + 1;
            } else {
                out.append(c);
                i++;
            }
        }
        return -1;
    }

    static Map<String, String> flattenStringMap(Map<String, Object> map) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (e.getKey() != null) {
                out.put(e.getKey(), Json.asString(e.getValue(), ""));
            }
        }
        return out;
    }

    static Object prepareRoot(String body, String baseUrl, String probeRule) {
        boolean jsonRule = probeRule != null && AnalyzeRule.isJsonRule(probeRule.trim());
        if (jsonRule || looksLikeJson(body)) {
            try {
                return Json.parse(body);
            } catch (RuntimeException e) {
                if (jsonRule) {
                    return null;
                }

            }
        }
        return Jsoup.parse(body, baseUrl);
    }

    static boolean looksLikeJson(String body) {
        if (body == null) {
            return false;
        }
        String t = body.trim();
        return t.startsWith("{") || t.startsWith("[");
    }

    static String srcName(BookSource src) {
        if (src == null) {
            return "?";
        }
        return src.bookSourceName == null || src.bookSourceName.isEmpty()
                ? src.bookSourceUrl : src.bookSourceName;
    }

    static String safe(String s) {
        return s == null ? "" : s;
    }

    static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) {
                return v;
            }
        }
        return null;
    }

}
