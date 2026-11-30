package com.taotao.reading.source;

import com.taotao.reading.util.Http;
import com.taotao.reading.util.Json;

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
import java.util.Map;
import java.util.Set;

/**
 * 书源执行引擎：搜索 / 详情 / 目录 / 正文。
 *
 * <p>全部为同步阻塞方法，调用方负责放到后台线程。网络统一走 util.Http，
 * 响应按规则判断走 JSON（AnalyzeRule JSON 模式）还是 HTML（jsoup）路径。</p>
 */
public final class SourceEngine {

    private SourceEngine() {
    }

    private static final int TIMEOUT_MS = 15000;
    private static final int MAX_TOC_PAGES = 20;
    private static final int MAX_CONTENT_PAGES = 10;

    /** 块级标签集合：htmlToText 时在其前后产生换行。 */
    private static final Set<String> BLOCK_TAGS = new HashSet<>(Arrays.asList(
            "p", "div", "li", "tr", "h1", "h2", "h3", "h4", "h5", "h6",
            "blockquote", "section", "article", "header", "footer", "pre",
            "table", "ul", "ol", "dl", "dd", "dt", "figure", "figcaption",
            "main", "nav", "aside", "fieldset", "form", "hr", "td", "th"));

    // ------------------------------------------------------------------
    // 搜索
    // ------------------------------------------------------------------

    /**
     * 用关键字搜索单源。
     *
     * @throws Exception 请求或解析失败时抛出，消息带书源名
     */
    public static List<SearchBook> search(BookSource src, String keyword) throws Exception {
        try {
            RequestSpec spec = buildSearchRequest(src, keyword == null ? "" : keyword);
            Http.Response resp = doRequest(spec);
            String body = resp.body == null ? "" : resp.body;
            String baseUrl = resp.finalUrl != null && !resp.finalUrl.isEmpty()
                    ? resp.finalUrl : spec.url;

            Map<String, String> rule = src.ruleSearch;
            String bookListRule = rule.get("bookList");
            List<SearchBook> out = new ArrayList<>();
            if (bookListRule == null || bookListRule.trim().isEmpty()) {
                return out;
            }
            Object root = prepareRoot(body, baseUrl, bookListRule);
            if (root == null) {
                return out;
            }
            for (Object item : AnalyzeRule.getElements(root, bookListRule)) {
                SearchBook book = new SearchBook();
                book.name = AnalyzeRule.getString(item, rule.get("name"));
                book.author = AnalyzeRule.getString(item, rule.get("author"));
                book.intro = AnalyzeRule.getString(item, rule.get("intro"));
                book.coverUrl = resolve(baseUrl, AnalyzeRule.getString(item, rule.get("coverUrl")));
                book.bookUrl = resolve(baseUrl, AnalyzeRule.getString(item, rule.get("bookUrl")));
                book.lastChapter = AnalyzeRule.getString(item, rule.get("lastChapter"));
                book.kind = AnalyzeRule.getString(item, rule.get("kind"));
                book.sourceUrl = src.bookSourceUrl;
                book.sourceName = src.bookSourceName;
                if (book.name.isEmpty() || book.bookUrl.isEmpty()) {
                    continue;
                }
                out.add(book);
            }
            return out;
        } catch (Exception e) {
            throw new Exception("书源[" + srcName(src) + "]搜索失败: " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------
    // 详情
    // ------------------------------------------------------------------

    /** 抓取详情页，ruleBookInfo 为空时用搜索结果字段兜底。 */
    public static BookDetail fetchDetail(BookSource src, SearchBook book) throws Exception {
        BookDetail detail = new BookDetail();
        detail.name = safe(book.name);
        detail.author = safe(book.author);
        detail.intro = safe(book.intro);
        detail.coverUrl = safe(book.coverUrl);
        detail.bookUrl = safe(book.bookUrl);
        detail.lastChapter = safe(book.lastChapter);
        detail.kind = safe(book.kind);
        detail.sourceUrl = src != null ? src.bookSourceUrl : safe(book.sourceUrl);
        detail.sourceName = src != null ? src.bookSourceName : safe(book.sourceName);
        detail.tocUrl = !safe(book.tocUrl).isEmpty() ? book.tocUrl : detail.bookUrl;

        if (src == null || src.ruleBookInfo == null || src.ruleBookInfo.isEmpty()) {
            return detail;
        }
        try {
            Http.Response resp = Http.get(detail.bookUrl, parseHeader(src.header), TIMEOUT_MS);
            String body = resp.body == null ? "" : resp.body;
            String baseUrl = resp.finalUrl != null && !resp.finalUrl.isEmpty()
                    ? resp.finalUrl : detail.bookUrl;
            Map<String, String> rule = src.ruleBookInfo;
            // 以任一主要字段规则判断 JSON / HTML 路径
            String probe = firstNonEmpty(rule.get("name"), rule.get("tocUrl"), rule.get("intro"));
            Object root = prepareRoot(body, baseUrl, probe);
            if (root == null) {
                return detail;
            }
            String v;
            v = AnalyzeRule.getString(root, rule.get("name"));
            if (!v.isEmpty()) detail.name = v;
            v = AnalyzeRule.getString(root, rule.get("author"));
            if (!v.isEmpty()) detail.author = v;
            v = AnalyzeRule.getString(root, rule.get("intro"));
            if (!v.isEmpty()) detail.intro = v;
            v = AnalyzeRule.getString(root, rule.get("coverUrl"));
            if (!v.isEmpty()) detail.coverUrl = resolve(baseUrl, v);
            v = AnalyzeRule.getString(root, rule.get("lastChapter"));
            if (!v.isEmpty()) detail.lastChapter = v;
            v = AnalyzeRule.getString(root, rule.get("kind"));
            if (!v.isEmpty()) detail.kind = v;
            v = AnalyzeRule.getString(root, rule.get("tocUrl"));
            detail.tocUrl = v.isEmpty() ? detail.bookUrl : resolve(baseUrl, v);
            return detail;
        } catch (Exception e) {
            throw new Exception("书源[" + srcName(src) + "]详情抓取失败: " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------
    // 目录
    // ------------------------------------------------------------------

    /**
     * 抓取目录。chapterList 以 '-' 开头表示倒序（最后整体 reverse），
     * '+' 开头去掉即可。nextTocUrl 非空时循环抓取合并，最多 20 页。
     */
    public static List<TocItem> fetchToc(BookSource src, String tocUrl) throws Exception {
        Map<String, String> rule = src.ruleToc;
        String listRule = rule == null ? null : rule.get("chapterList");
        if (listRule == null || listRule.trim().isEmpty()) {
            throw new Exception("书源[" + srcName(src) + "]缺少目录列表规则 chapterList");
        }
        boolean reversed = false;
        String trimmed = listRule.trim();
        if (trimmed.startsWith("-")) {
            reversed = true;
            listRule = trimmed.substring(1).trim();
        } else if (trimmed.startsWith("+")) {
            listRule = trimmed.substring(1).trim();
        }
        String nameRule = rule.get("chapterName");
        String urlRule = rule.get("chapterUrl");
        String nextRule = rule.get("nextTocUrl");

        List<TocItem> out = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        String current = tocUrl;
        int pages = 0;
        try {
            while (current != null && !current.isEmpty() && pages < MAX_TOC_PAGES) {
                if (!visited.add(current)) {
                    break; // 已访问过，防死循环
                }
                pages++;
                Http.Response resp = Http.get(current, parseHeader(src.header), TIMEOUT_MS);
                String body = resp.body == null ? "" : resp.body;
                String baseUrl = resp.finalUrl != null && !resp.finalUrl.isEmpty()
                        ? resp.finalUrl : current;
                Object root = prepareRoot(body, baseUrl, listRule);
                if (root == null) {
                    break;
                }
                for (Object item : AnalyzeRule.getElements(root, listRule)) {
                    String title = AnalyzeRule.getString(item, nameRule);
                    String url = resolve(baseUrl, AnalyzeRule.getString(item, urlRule));
                    if (url.isEmpty()) {
                        continue;
                    }
                    out.add(new TocItem(title, url));
                }
                String next = "";
                if (nextRule != null && !nextRule.trim().isEmpty()) {
                    next = resolve(baseUrl, AnalyzeRule.getString(root, nextRule));
                }
                current = next;
            }
        } catch (IOException e) {
            throw new Exception("书源[" + srcName(src) + "]目录抓取失败: " + e.getMessage(), e);
        }
        if (reversed) {
            List<TocItem> rev = new ArrayList<>(out.size());
            for (int i = out.size() - 1; i >= 0; i--) {
                rev.add(out.get(i));
            }
            out = rev;
        }
        if (out.isEmpty()) {
            throw new Exception("书源[" + srcName(src) + "]目录为空: " + tocUrl);
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 正文
    // ------------------------------------------------------------------

    /**
     * 抓取章节正文并转纯文本。nextContentUrl 非空时循环拼接，最多 10 页，
     * 分页之间以换行连接。正文为空抛异常。
     */
    public static String fetchContent(BookSource src, String chapterUrl) throws Exception {
        Map<String, String> rule = src.ruleContent;
        String contentRule = rule == null ? null : rule.get("content");
        if (contentRule == null || contentRule.trim().isEmpty()) {
            throw new Exception("书源[" + srcName(src) + "]缺少正文规则 content");
        }
        String nextRule = rule.get("nextContentUrl");
        StringBuilder all = new StringBuilder();
        Set<String> visited = new HashSet<>();
        String current = chapterUrl;
        int pages = 0;
        try {
            while (current != null && !current.isEmpty() && pages < MAX_CONTENT_PAGES) {
                if (!visited.add(current)) {
                    break;
                }
                pages++;
                Http.Response resp = Http.get(current, parseHeader(src.header), TIMEOUT_MS);
                String body = resp.body == null ? "" : resp.body;
                String baseUrl = resp.finalUrl != null && !resp.finalUrl.isEmpty()
                        ? resp.finalUrl : current;
                String pageText = extractContent(body, baseUrl, contentRule);
                if (!pageText.isEmpty()) {
                    if (all.length() > 0) {
                        all.append('\n');
                    }
                    all.append(pageText);
                }
                String next = "";
                if (nextRule != null && !nextRule.trim().isEmpty()) {
                    Object root = prepareRoot(body, baseUrl, nextRule);
                    if (root != null) {
                        next = resolve(baseUrl, AnalyzeRule.getString(root, nextRule));
                    }
                }
                current = next;
            }
        } catch (IOException e) {
            throw new Exception("书源[" + srcName(src) + "]正文抓取失败: " + e.getMessage(), e);
        }
        String text = all.toString().trim();
        if (text.isEmpty()) {
            throw new Exception("书源[" + srcName(src) + "]正文为空: " + chapterUrl);
        }
        return text;
    }

    /** 单页正文提取：JSON 模式取字符串并还原字面 \n；HTML 模式取元素后转带换行纯文本。 */
    private static String extractContent(String body, String baseUrl, String contentRule) {
        boolean jsonRule = AnalyzeRule.isJsonRule(contentRule.trim());
        if (jsonRule || looksLikeJson(body)) {
            try {
                Object data = Json.parse(body);
                String s = AnalyzeRule.getString(data, contentRule);
                if (!s.isEmpty()) {
                    // JSON 正文里的字面转义换行还原为真实换行
                    return s.replace("\\r\\n", "\n").replace("\\n", "\n")
                            .replace("\\r", "\n").trim();
                }
                if (jsonRule) {
                    return "";
                }
            } catch (RuntimeException ignored) {
                // 不是 JSON 则落到 HTML 路径
                if (jsonRule) {
                    return "";
                }
            }
        }
        Document doc = Jsoup.parse(body, baseUrl);
        List<Object> elements = AnalyzeRule.getElements(doc, contentRule);
        StringBuilder sb = new StringBuilder();
        boolean anyElement = false;
        for (Object o : elements) {
            if (o instanceof Element) {
                anyElement = true;
                String t = htmlToText((Element) o);
                if (!t.isEmpty()) {
                    if (sb.length() > 0) {
                        sb.append('\n');
                    }
                    sb.append(t);
                }
            }
        }
        if (anyElement) {
            return sb.toString();
        }
        // 兜底：规则直接给出字符串（如以 text 提取或正则）
        return AnalyzeRule.getString(doc, contentRule);
    }

    /**
     * 元素转纯文本：递归遍历子 Node，块级标签与 br 产生换行，文本节点原样追加；
     * 最后逐行 trim、压缩 3+ 连续空行为至多 1 个空行、段首不加缩进（阅读器负责排版）。
     */
    static String htmlToText(Element el) {
        if (el == null) {
            return "";
        }
        StringBuilder raw = new StringBuilder();
        walkNode(el, raw);
        String[] lines = raw.toString().split("\n", -1);
        StringBuilder out = new StringBuilder();
        boolean prevEmpty = true; // 跳过开头空行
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

    private static void walkNode(Node node, StringBuilder sb) {
        if (node instanceof TextNode) {
            sb.append(((TextNode) node).getWholeText());
            return;
        }
        if (node instanceof Element) {
            Element el = (Element) node;
            String tag = el.tagName().toLowerCase();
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

    // ------------------------------------------------------------------
    // URL 与请求构建
    // ------------------------------------------------------------------

    /** 相对地址转绝对地址（处理 //、/、相对路径）。 */
    public static String resolve(String base, String rel) {
        if (rel == null) {
            return "";
        }
        String r = rel.trim();
        if (r.isEmpty()) {
            return "";
        }
        if (r.startsWith("http://") || r.startsWith("https://")) {
            return r;
        }
        if (base == null || base.isEmpty()) {
            return r;
        }
        try {
            return new URL(new URL(base), r).toString();
        } catch (Exception ignored) {
            // 手写兜底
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

    private static class RequestSpec {
        String url;
        String method = "GET";
        String body;
        String charset = "utf-8";
        Map<String, String> headers = new LinkedHashMap<>();
    }

    /**
     * 构建搜索请求：searchUrl 可带 {@code ,{选项JSON}} 后缀
     * （method / body / charset / headers），header 字段先合并、选项覆盖；
     * 替换 {{key}}（按 charset 编码）与 {{page}}→1。
     */
    private static RequestSpec buildSearchRequest(BookSource src, String keyword) {
        String raw = src.searchUrl == null ? "" : src.searchUrl.trim();
        if (raw.isEmpty()) {
            throw new IllegalArgumentException("书源缺少 searchUrl");
        }
        RequestSpec spec = new RequestSpec();
        spec.headers.putAll(parseHeader(src.header));
        String urlPart = raw;
        int optIdx = raw.indexOf(",{");
        if (optIdx > 0 && raw.endsWith("}")) {
            urlPart = raw.substring(0, optIdx);
            String optJson = raw.substring(optIdx + 1);
            try {
                Map<String, Object> opt = Json.asObject(Json.parse(optJson));
                String method = Json.getString(opt, "method", "");
                if (!method.isEmpty()) {
                    spec.method = method.toUpperCase();
                }
                String body = Json.getString(opt, "body", "");
                if (!body.isEmpty()) {
                    spec.body = body;
                }
                String charset = Json.getString(opt, "charset", "");
                if (!charset.isEmpty()) {
                    spec.charset = charset;
                }
                Object headers = opt.get("headers");
                if (headers instanceof Map) {
                    spec.headers.putAll(flattenStringMap(Json.asObject(headers)));
                } else if (headers instanceof String && !((String) headers).trim().isEmpty()) {
                    try {
                        spec.headers.putAll(flattenStringMap(
                                Json.asObject(Json.parse((String) headers))));
                    } catch (RuntimeException ignored) {
                        // headers 字符串非法则忽略
                    }
                }
            } catch (RuntimeException ignored) {
                // 选项 JSON 非法时按默认 GET 处理
            }
        }
        String encodedKey;
        try {
            encodedKey = URLEncoder.encode(keyword, spec.charset).replace("+", "%20");
        } catch (Exception e) {
            encodedKey = keyword;
        }
        spec.url = replacePlaceholders(urlPart, encodedKey);
        if (spec.body != null) {
            spec.body = replacePlaceholders(spec.body, encodedKey);
        }
        return spec;
    }

    private static String replacePlaceholders(String text, String encodedKey) {
        return text.replace("{{key}}", encodedKey)
                .replace("{{keyword}}", encodedKey)
                .replace("{{page}}", "1");
    }

    private static Http.Response doRequest(RequestSpec spec) throws IOException {
        if ("POST".equalsIgnoreCase(spec.method)) {
            return Http.request(spec.url, "POST", spec.headers, spec.body,
                    spec.charset, TIMEOUT_MS);
        }
        return Http.get(spec.url, spec.headers, TIMEOUT_MS);
    }

    /** 解析书源 header（JSON 字符串）为请求头 map；非法时返回空 map。 */
    static Map<String, String> parseHeader(String headerJson) {
        Map<String, String> out = new LinkedHashMap<>();
        if (headerJson == null || headerJson.trim().isEmpty()) {
            return out;
        }
        try {
            out.putAll(flattenStringMap(Json.asObject(Json.parse(headerJson))));
        } catch (RuntimeException ignored) {
            // header 不是合法 JSON 对象则忽略
        }
        return out;
    }

    private static Map<String, String> flattenStringMap(Map<String, Object> map) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (e.getKey() != null) {
                out.put(e.getKey(), Json.asString(e.getValue(), ""));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 响应根节点准备（JSON / HTML 分发）
    // ------------------------------------------------------------------

    /**
     * 按规则与内容判断响应类型：规则是 JSON 规则或正文看起来像 JSON 时
     * 解析为 Map/List，否则 Jsoup.parse 为 Document。
     */
    private static Object prepareRoot(String body, String baseUrl, String probeRule) {
        boolean jsonRule = probeRule != null && AnalyzeRule.isJsonRule(probeRule.trim());
        if (jsonRule || looksLikeJson(body)) {
            try {
                return Json.parse(body);
            } catch (RuntimeException e) {
                if (jsonRule) {
                    return null;
                }
                // 正文像 JSON 但解析失败，落到 HTML 路径
            }
        }
        return Jsoup.parse(body, baseUrl);
    }

    private static boolean looksLikeJson(String body) {
        if (body == null) {
            return false;
        }
        String t = body.trim();
        return t.startsWith("{") || t.startsWith("[");
    }

    private static String srcName(BookSource src) {
        if (src == null) {
            return "?";
        }
        return src.bookSourceName == null || src.bookSourceName.isEmpty()
                ? src.bookSourceUrl : src.bookSourceName;
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) {
                return v;
            }
        }
        return null;
    }
}
