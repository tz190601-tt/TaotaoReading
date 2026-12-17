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

public final class SourceEngine {

    static {

        JsEngine.installIntoReplaceRules();
    }

    private SourceEngine() {
    }

    static void log(String msg) {
        System.out.println("[TaotaoSource] " + msg);
    }

    public static class LoginRequiredException extends Exception {
        public LoginRequiredException(BookSource src, String what, int code) {
            super("书源[" + EngineSupport.srcName(src) + "]" + what + "被拦截（HTTP " + code
                    + "）：该源需要登录，请到「书源」页对该源点『登录』，登录后再试");
        }
    }

    public static class SourceDataException extends Exception {
        public enum Kind {

            EMPTY,

            INVALID
        }

        public final Kind kind;

        public SourceDataException(Kind kind, String message) {
            super(message);
            this.kind = kind;
        }
    }

    static SourceDataException emptyData(String message) {
        return EngineSupport.emptyData(message);
    }

    static SourceDataException invalidData(String message) {
        return EngineSupport.invalidData(message);
    }

    public interface FetchObserver extends EngineSupport.FetchObserver {
    }

    public static void setFetchObserver(FetchObserver observer) {
        EngineSupport.setFetchObserver(observer);
    }

    static void notifyFetch(BookSource src, SourceStats.Ring ring, boolean success,
                            Throwable error) {
        EngineSupport.notifyFetch(src, ring, success, error);
    }

    static boolean looksLikeLoginBlock(Http.Response resp, String requestUrl) {
        return EngineSupport.looksLikeLoginBlock(resp, requestUrl);
    }

    static Http.Response fetchPage(BookSource src, String rawUrl, String what)
            throws Exception {
        return EngineSupport.fetchPage(src, rawUrl, what);
    }

    public static List<SearchBook> search(BookSource src, String keyword) throws Exception {
        return search(src, keyword, 0L);
    }

    public static List<SearchBook> search(BookSource src, String keyword, long deadlineMs)
            throws Exception {
        try {
            List<SearchBook> r = ListSearch.searchInternal(src, keyword, deadlineMs);
            notifyFetch(src, SourceStats.Ring.SEARCH, true, null);
            return r;
        } catch (Exception e) {
            notifyFetch(src, SourceStats.Ring.SEARCH, false, e);
            throw e;
        }
    }

    static void cleanDisplayFields(SearchBook book) {
        EngineSupport.cleanDisplayFields(book);
    }

    static void cleanDisplayFields(BookDetail detail) {
        EngineSupport.cleanDisplayFields(detail);
    }

    public static class ExploreKind {
        public String title = "";
        public String url = "";

        public ExploreKind() {
        }

        public ExploreKind(String title, String url) {
            this.title = title == null ? "" : title;
            this.url = url == null ? "" : url;
        }
    }

    public static List<ExploreKind> exploreKinds(BookSource src) {
        return ExploreKindsParser.cleanKinds(ExploreKindsParser.exploreKindsRaw(src));
    }

    static List<ExploreKind> parseKindsText(String text) {
        return ExploreKindsParser.parseKindsText(text);
    }

    static List<ExploreKind> cleanKinds(List<ExploreKind> in) {
        return ExploreKindsParser.cleanKinds(in);
    }

    static String cleanKindTitle(String title) {
        return ExploreKindsParser.cleanKindTitle(title);
    }

    static Map<String, String> effectiveExploreRule(BookSource src) {
        return EngineSupport.effectiveExploreRule(src);
    }

    static String resolveKindUrl(String baseUrl, String kindUrl) {
        return EngineSupport.resolveKindUrl(baseUrl, kindUrl);
    }

    public static List<SearchBook> explore(BookSource src, ExploreKind kind, int page)
            throws Exception {
        return ListSearch.exploreInternal(src, kind, page);
    }

    public static BookDetail fetchDetail(BookSource src, SearchBook book) throws Exception {
        try {
            BookDetail r = DetailToc.fetchDetailInternal(src, book);
            notifyFetch(src, SourceStats.Ring.DETAIL, true, null);
            return r;
        } catch (Exception e) {
            notifyFetch(src, SourceStats.Ring.DETAIL, false, e);
            throw e;
        }
    }

    public static String resolveTocUrl(BookSource src, SearchBook book, String storedTocUrl) {
        return DetailToc.resolveTocUrl(src, book, storedTocUrl);
    }

    static boolean needsTocDerive(BookSource src, String bookUrl, String storedTocUrl) {
        return DetailToc.needsTocDerive(src, bookUrl, storedTocUrl);
    }

    public static List<TocItem> fetchToc(BookSource src, String tocUrl) throws Exception {
        return fetchToc(src, "", tocUrl);
    }

    public static List<TocItem> fetchToc(BookSource src, String bookUrl, String tocUrl)
            throws Exception {
        try {
            List<TocItem> r = DetailToc.fetchTocInternal(src, bookUrl, tocUrl);
            notifyFetch(src, SourceStats.Ring.TOC, true, null);
            return r;
        } catch (Exception e) {
            notifyFetch(src, SourceStats.Ring.TOC, false, e);
            throw e;
        }
    }

    static final int EMPTY_TOC_MSG_MAX = DetailToc.EMPTY_TOC_MSG_MAX;

    static String summarizeWebViewOutcome(WebViewFetcher.Outcome outcome, int headChars) {
        return DetailToc.summarizeWebViewOutcome(outcome, headChars);
    }

    static String buildEmptyTocMessage(String srcName, String tocUrl,
                                       Http.Response resp, String wvNote) {
        return DetailToc.buildEmptyTocMessage(srcName, tocUrl, resp, wvNote);
    }

    static final class TocStats {
        int raw;
        int droppedBadUrl;
        int droppedNoTitle;
    }

    private static String parseTocPage(RuleContext ctx, Object root, String baseUrl,
                                       String listRule, String nameRule, String urlRule,
                                       String nextRule, List<TocItem> out, TocStats stats) {
        return DetailToc.parseTocPage(ctx, root, baseUrl, listRule, nameRule,
                urlRule, nextRule, out, stats);
    }

    private static String parseTocPage(RuleContext ctx, Object root, String baseUrl,
                                       String listRule, String nameRule, String urlRule,
                                       String nextRule, List<TocItem> out) {
        return DetailToc.parseTocPage(ctx, root, baseUrl, listRule, nameRule,
                urlRule, nextRule, out);
    }

    static boolean shouldTryWebViewFallback(boolean firstPage, boolean viaWebView,
                                            int sizeBefore, int sizeAfter) {
        return DetailToc.shouldTryWebViewFallback(firstPage, viaWebView, sizeBefore, sizeAfter);
    }

    static boolean shouldFetchComicViaWebView(CharsetDecider.UrlOptions opt) {
        return DetailToc.shouldFetchComicViaWebView(opt);
    }

    static Map<String, String> tocWebViewHeaders(BookSource src,
                                                 CharsetDecider.UrlOptions opt) {
        return DetailToc.tocWebViewHeaders(src, opt);
    }

    static String summarizeTocResponse(Http.Response resp) {
        return DetailToc.summarizeTocResponse(resp);
    }

    static String summarizeTocResponse(Http.Response resp, int headChars) {
        return DetailToc.summarizeTocResponse(resp, headChars);
    }

    static boolean isNavigableChapterUrl(String url) {
        return DetailToc.isNavigableChapterUrl(url);
    }

    public static String fetchContent(BookSource src, String chapterUrl) throws Exception {
        return fetchContent(src, "", chapterUrl);
    }

    public static String fetchContent(BookSource src, String bookUrl, String chapterUrl)
            throws Exception {
        try {
            String r = ContentFetch.fetchContentInternal(src, bookUrl, chapterUrl);
            notifyFetch(src, SourceStats.Ring.CONTENT, true, null);
            return r;
        } catch (Exception e) {
            notifyFetch(src, SourceStats.Ring.CONTENT, false, e);
            throw e;
        }
    }

    public static List<String> fetchComicImages(BookSource src, String chapterUrl)
            throws Exception {
        return fetchComicImages(src, "", chapterUrl);
    }

    public static List<String> fetchComicImages(BookSource src, String bookUrl,
                                                String chapterUrl) throws Exception {
        try {
            List<String> r = ContentFetch.fetchComicImagesInternal(src, bookUrl, chapterUrl);
            notifyFetch(src, SourceStats.Ring.CONTENT, true, null);
            return r;
        } catch (Exception e) {
            notifyFetch(src, SourceStats.Ring.CONTENT, false, e);
            throw e;
        }
    }

    private static List<String> extractComicImages(RuleContext ctx, String body,
                                                   String baseUrl, String contentRule)
            throws SourceDataException {
        return ContentFetch.extractComicImages(ctx, body, baseUrl, contentRule);
    }

    private static String extractContent(RuleContext ctx, String body, String baseUrl,
                                         String contentRule) throws SourceDataException {
        return ContentFetch.extractContent(ctx, body, baseUrl, contentRule);
    }

    public static String applySourceReplace(String text, String replaceRegex) {
        return EngineSupport.applySourceReplace(text, replaceRegex);
    }

    static String htmlToText(Element el) {
        return EngineSupport.htmlToText(el);
    }

    public static String resolve(String base, String rel) {
        return EngineSupport.resolve(base, rel);
    }

    static class RequestSpec {
        String url;
        String method = "GET";
        String body;

        String charset;
        String cookieKey;

        int timeoutMs = EngineSupport.TIMEOUT_MS;
        Map<String, String> headers = new LinkedHashMap<>();
    }

    static RequestSpec buildSearchRequest(RuleContext ctx, BookSource src, String keyword) {
        return RequestBuilder.buildSearchRequest(ctx, src, keyword);
    }

    static String stripLeadingTemplate(RuleContext ctx, String raw) {
        return RequestBuilder.stripLeadingTemplate(ctx, raw);
    }

    static RequestSpec buildListRequest(RuleContext ctx, BookSource src,
                                        String rawTemplate, String keyword, int page) {
        return RequestBuilder.buildListRequest(ctx, src, rawTemplate, keyword, page);
    }

    static Map<String, String> parseHeader(String headerJson) {
        return EngineSupport.parseHeader(headerJson);
    }
}
