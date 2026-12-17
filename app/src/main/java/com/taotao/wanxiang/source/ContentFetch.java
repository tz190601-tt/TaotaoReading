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

import static com.taotao.wanxiang.source.EngineSupport.*;

final class ContentFetch {

    private ContentFetch() {
    }

    static String fetchContentInternal(BookSource src, String bookUrl,
                                               String chapterUrl) throws Exception {
        if (src == null) {
            throw new Exception("书源为空，无法抓取正文");
        }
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
        RuleContext ctx = new RuleContext(src);
        String stateKey = SourceRuleState.key(src, bookUrl);
        SourceRuleState.loadInto(stateKey, ctx);

        ctx.jsBudgetEndMs = System.currentTimeMillis() + LIST_JS_BUDGET_MS;
        ctx.chapterUrl = chapterUrl == null ? "" : chapterUrl;
        ctx.bookUrl = bookUrl == null ? "" : bookUrl;
        try {
            while (current != null && !current.isEmpty() && pages < MAX_CONTENT_PAGES) {
                if (!visited.add(current)) {
                    break;
                }
                pages++;
                long fetchStart = System.currentTimeMillis();
                Http.Response resp = fetchPage(src, current, "正文页");
                ctx.extendJsBudgetBy(System.currentTimeMillis() - fetchStart);
                String body = resp.body == null ? "" : resp.body;
                String baseUrl = resp.finalUrl != null && !resp.finalUrl.isEmpty()
                        ? resp.finalUrl : current;
                ctx.baseUrl = baseUrl;
                ctx.chapterUrl = current;
                String pageText = extractContent(ctx, body, baseUrl, contentRule);

                if (!pageText.isEmpty()) {
                    if (all.length() > 0) {
                        all.append('\n');
                    }
                    all.append(pageText);
                    if (all.length() > MAX_CONTENT_CHARS) {
                        all.setLength(MAX_CONTENT_CHARS);
                        log("fetchContent 正文达上限截断: " + srcName(src));
                        break;
                    }
                }
                String next = "";
                if (nextRule != null && !nextRule.trim().isEmpty()) {
                    Object root = prepareRoot(body, baseUrl, nextRule);
                    if (root != null) {
                        next = resolve(baseUrl, AnalyzeRule.getString(ctx, root, nextRule));
                    }
                }
                current = next;
            }
        } catch (SourceEngine.SourceDataException e) {
            throw e;
        } catch (IOException e) {
            e.printStackTrace();
            throw new Exception("书源[" + srcName(src) + "]正文抓取失败: " + FriendlyError.of(e), e);
        } catch (Exception e) {
            e.printStackTrace();
            throw new Exception("书源[" + srcName(src) + "]正文解析失败: " + FriendlyError.of(e), e);
        } finally {
            SourceRuleState.saveFrom(stateKey, ctx.vars);
        }
        String text = all.toString().trim();

        String replaceRegex = rule == null ? null : rule.get("replaceRegex");
        if (replaceRegex != null && !replaceRegex.isEmpty()) {
            text = applySourceReplace(text, replaceRegex);
        }
        if (text.isEmpty()) {

            throw emptyData("书源[" + srcName(src) + "]正文为空（源站没数据："
                    + "请求已通，但没有取到正文内容）: " + chapterUrl);
        }
        return text;
    }

    static List<String> fetchComicImagesInternal(BookSource src, String bookUrl,
                                                         String chapterUrl) throws Exception {
        if (src == null) {
            throw new Exception("书源为空，无法抓取漫画");
        }
        Map<String, String> rule = src.ruleContent;
        String contentRule = rule == null ? null : rule.get("content");
        if (contentRule == null || contentRule.trim().isEmpty()) {
            throw new Exception("书源[" + srcName(src) + "]缺少正文规则 content");
        }
        String nextRule = rule.get("nextContentUrl");
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Set<String> visited = new HashSet<>();
        String current = chapterUrl;
        int pages = 0;

        Map<String, String> srcHeaders = parseHeader(src.header);
        RuleContext ctx = new RuleContext(src);
        String stateKey = SourceRuleState.key(src, bookUrl);
        SourceRuleState.loadInto(stateKey, ctx);
        ctx.jsBudgetEndMs = System.currentTimeMillis() + LIST_JS_BUDGET_MS;
        ctx.chapterUrl = chapterUrl == null ? "" : chapterUrl;
        ctx.bookUrl = bookUrl == null ? "" : bookUrl;
        int lastHttpCode = 0;
        try {
            while (current != null && !current.isEmpty() && pages < MAX_CONTENT_PAGES) {
                if (!visited.add(current)) {
                    break;
                }
                pages++;
                long fetchStart = System.currentTimeMillis();

                CharsetDecider.UrlOptions pageOpt = CharsetDecider.parseUrlOptions(current);
                String body;
                String baseUrl;
                WebViewFetcher.Result wv = null;
                if (DetailToc.shouldFetchComicViaWebView(pageOpt)) {
                    WebViewFetcher.Outcome wvo = DetailToc.tryWebViewFetch(src, pageOpt);
                    wv = wvo == null ? null : wvo.result;
                }
                if (wv != null) {
                    body = wv.html;
                    baseUrl = wv.finalUrl != null && !wv.finalUrl.isEmpty()
                            ? wv.finalUrl : pageOpt.url;

                    ctx.extendJsBudgetBy(System.currentTimeMillis() - fetchStart);
                } else {
                    Http.Response resp = fetchPage(src, current, "漫画页");
                    ctx.extendJsBudgetBy(System.currentTimeMillis() - fetchStart);
                    lastHttpCode = resp.code;
                    body = resp.body == null ? "" : resp.body;
                    baseUrl = resp.finalUrl != null && !resp.finalUrl.isEmpty()
                            ? resp.finalUrl : current;
                }
                ctx.baseUrl = baseUrl;
                ctx.chapterUrl = current;
                for (String u : extractComicImages(ctx, body, baseUrl, contentRule)) {
                    if (out.size() >= MAX_COMIC_IMAGES) break;
                    String withOpt = ComicPages.withRequestHeaders(u, baseUrl, srcHeaders);
                    if (seen.add(withOpt)) {
                        out.add(withOpt);
                    }
                }
                if (out.size() >= MAX_COMIC_IMAGES) break;
                String next = "";
                if (nextRule != null && !nextRule.trim().isEmpty()) {
                    Object root = prepareRoot(body, baseUrl, nextRule);
                    if (root != null) {
                        next = resolve(baseUrl, AnalyzeRule.getString(ctx, root, nextRule));
                    }
                }
                current = next;
            }
        } catch (SourceEngine.SourceDataException e) {
            throw e;
        } catch (IOException e) {
            e.printStackTrace();
            throw new Exception("书源[" + srcName(src) + "]漫画抓取失败: " + FriendlyError.of(e), e);
        } catch (Exception e) {
            e.printStackTrace();
            throw new Exception("书源[" + srcName(src) + "]漫画解析失败: " + FriendlyError.of(e), e);
        } finally {
            SourceRuleState.saveFrom(stateKey, ctx.vars);
        }

        ComicPages.Validation v = ComicPages.validateImageUrls(out);
        if (v.droppedPlaceholder + v.droppedPageUrl > 0) {
            log("fetchComicImages 正文校验剔除 " + (v.droppedPlaceholder + v.droppedPageUrl)
                    + "/" + out.size() + "（占位图 " + v.droppedPlaceholder
                    + "、分页页 " + v.droppedPageUrl + "）: " + srcName(src));
        }
        if (!out.isEmpty() && v.kept.isEmpty()) {
            throw invalidData("书源[" + srcName(src) + "]漫画正文数据异常："
                    + "共取到 " + out.size() + " 条结果，但全部是占位图或分页页"
                    + "（占位图 " + v.droppedPlaceholder + " 条、分页页 "
                    + v.droppedPageUrl + " 条），没有真实图片（规则可能已过时）");
        }
        out = v.kept;
        if (out.isEmpty()) {

            throw emptyData("书源[" + srcName(src) + "]漫画图片为空（源站没数据："
                    + "请求已通，但该章节没有图片数据"
                    + (lastHttpCode > 0 ? "，HTTP " + lastHttpCode : "") + "）: " + chapterUrl);
        }
        return out;
    }

    static boolean ruleHasJs(String rule) {
        return rule != null && (rule.contains("@js:") || rule.contains("<js>"));
    }

    static List<String> extractComicImages(RuleContext ctx, String body,
                                                   String baseUrl, String contentRule)
            throws SourceEngine.SourceDataException {
        boolean jsonRule = AnalyzeRule.isJsonRule(contentRule.trim());
        if (jsonRule || looksLikeJson(body)) {
            try {
                Object data = Json.parse(body);
                String s = AnalyzeRule.getString(ctx, data, contentRule);
                if (s.isEmpty() && ruleHasJs(contentRule)) {

                    s = AnalyzeRule.getString(ctx, body, contentRule);
                }
                if (!s.isEmpty()) {
                    return ComicPages.extractUrlsFromText(s, baseUrl);
                }
                if (jsonRule) {
                    return new ArrayList<>();
                }
            } catch (RuntimeException e) {

                if (jsonRule) {
                    throw invalidData("书源[" + srcName(ctx.source) + "]漫画正文数据异常："
                            + "JSON 正文解析或规则求值失败（接口可能已变更或被拦截）: "
                            + FriendlyError.of(e));
                }
            }
        }
        Document doc = Jsoup.parse(body, baseUrl);
        List<Object> elements = AnalyzeRule.getElements(ctx, doc, contentRule);
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        boolean anyElement = false;
        for (Object o : elements) {
            if (!(o instanceof Element)) {
                continue;
            }
            anyElement = true;
            Element el = (Element) o;
            List<Element> imgs = new ArrayList<>();
            if ("img".equalsIgnoreCase(el.tagName())) {
                imgs.add(el);
            }
            imgs.addAll(el.getElementsByTag("img"));
            for (Element img : imgs) {
                String u = firstNonEmpty(img.absUrl("data-src"), img.absUrl("data-original"),
                        img.absUrl("src"));

                if (u == null || u.isEmpty()) {
                    u = ComicPages.resolveUrl(baseUrl, firstNonEmpty(
                            img.attr("data-src"), img.attr("data-original"), img.attr("src")));
                }
                if (!u.isEmpty() && seen.add(u)) {
                    out.add(u);
                }
            }
            if (imgs.isEmpty()) {

                for (String u : ComicPages.extractUrlsFromText(el.html(), baseUrl)) {
                    if (seen.add(u)) {
                        out.add(u);
                    }
                }
            }
        }
        if (anyElement && !out.isEmpty()) {
            return out;
        }

        return ComicPages.extractUrlsFromText(
                AnalyzeRule.getString(ctx, doc, contentRule), baseUrl);
    }

    static String extractContent(RuleContext ctx, String body, String baseUrl,
                                         String contentRule) throws SourceEngine.SourceDataException {
        boolean jsonRule = AnalyzeRule.isJsonRule(contentRule.trim());
        if (jsonRule || looksLikeJson(body)) {
            try {
                Object data = Json.parse(body);
                String s = AnalyzeRule.getString(ctx, data, contentRule);
                if (s.isEmpty() && ruleHasJs(contentRule)) {

                    s = AnalyzeRule.getString(ctx, body, contentRule);
                }
                if (!s.isEmpty()) {

                    return s.replace("\\r\\n", "\n").replace("\\n", "\n")
                            .replace("\\r", "\n").trim();
                }
                if (jsonRule) {
                    return "";
                }
            } catch (RuntimeException e) {

                if (jsonRule) {
                    throw invalidData("书源[" + srcName(ctx.source) + "]正文数据异常："
                            + "JSON 正文解析或规则求值失败（接口可能已变更或被拦截）: "
                            + FriendlyError.of(e));
                }
            }
        }
        Document doc = Jsoup.parse(body, baseUrl);
        List<Object> elements = AnalyzeRule.getElements(ctx, doc, contentRule);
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

        return AnalyzeRule.getString(ctx, doc, contentRule);
    }
}
