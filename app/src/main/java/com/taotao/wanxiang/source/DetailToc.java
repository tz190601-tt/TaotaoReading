package com.taotao.wanxiang.source;

import com.taotao.wanxiang.util.FriendlyError;
import com.taotao.wanxiang.util.Http;
import com.taotao.wanxiang.util.IntroCleaner;
import com.taotao.wanxiang.util.Json;
import com.taotao.wanxiang.util.ReplaceRules;
import com.taotao.wanxiang.util.SourceCookies;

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

final class DetailToc {

    private static final java.util.regex.Pattern DIGITS_PATTERN =
            java.util.regex.Pattern.compile("\\d+");

    private DetailToc() {
    }

    static BookDetail fetchDetailInternal(BookSource src, SearchBook book)
            throws Exception {
        if (book == null) {
            throw new Exception("书籍为空，无法抓取详情");
        }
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

            if (src != null && src.ruleContent != null && !detail.intro.isEmpty()) {
                String rr = src.ruleContent.get("replaceRegex");
                if (rr != null && !rr.isEmpty()) {
                    detail.intro = applySourceReplace(detail.intro, rr);
                }
            }
            cleanDisplayFields(detail);
            return detail;
        }
        try {
            RuleContext ctx = bookContext(src, detail.name, detail.author, detail.bookUrl,
                    detail.tocUrl, detail.kind, detail.intro, detail.coverUrl,
                    detail.lastChapter);

            String detailStateKey = SourceRuleState.key(src, detail.bookUrl);
            SourceRuleState.loadInto(detailStateKey, ctx);
            if (book.ruleVars != null) {
                ctx.vars.putAll(SourceRuleState.deepCopyMap(book.ruleVars));
            }
            long fetchStart = System.currentTimeMillis();
            Http.Response resp = fetchPage(src, detail.bookUrl, "详情页");
            ctx.extendJsBudgetBy(System.currentTimeMillis() - fetchStart);
            String body = resp.body == null ? "" : resp.body;
            String baseUrl = resp.finalUrl != null && !resp.finalUrl.isEmpty()
                    ? resp.finalUrl : detail.bookUrl;
            ctx.baseUrl = baseUrl;
            Map<String, String> rule = src.ruleBookInfo;

            String probe = firstNonEmpty(rule.get("name"), rule.get("tocUrl"), rule.get("intro"));
            Object root = prepareRoot(body, baseUrl, probe);
            if (root == null) {

                throw invalidData("书源[" + srcName(src) + "]详情数据异常："
                        + "详情接口返回内容无法解析（可能被拦截或接口已变更）");
            }
            String v;
            String initRule = rule.get("init");
            v = AnalyzeRule.getString(ctx, root, initRule);

            SourceRuleState.saveFrom(SourceRuleState.key(src, detail.bookUrl), ctx.vars);

            if (!v.isEmpty()) {
                Object initRoot = prepareRoot(v, baseUrl, probe);
                if (initRoot != null) {
                    root = initRoot;
                }
            } else if (initRule != null && !initRule.trim().isEmpty()) {

                List<Object> initEls = AnalyzeRule.getElements(ctx, root, initRule);
                if (initEls.size() == 1
                        && (initEls.get(0) instanceof Map || initEls.get(0) instanceof List)) {
                    root = initEls.get(0);
                }
            }
            String nameBefore = detail.name;
            String authorBefore = detail.author;
            String introBefore = detail.intro;
            String coverBefore = detail.coverUrl;
            v = AnalyzeRule.getString(ctx, root, rule.get("name"));
            if (!v.isEmpty()) detail.name = v;
            v = AnalyzeRule.getString(ctx, root, rule.get("author"));
            if (!v.isEmpty()) detail.author = v;
            v = AnalyzeRule.getString(ctx, root, rule.get("intro"));
            if (!v.isEmpty()) detail.intro = v;
            v = AnalyzeRule.getString(ctx, root, rule.get("coverUrl"));
            if (!v.isEmpty()) detail.coverUrl = resolve(baseUrl, v);
            v = AnalyzeRule.getString(ctx, root, rule.get("lastChapter"));
            if (!v.isEmpty()) detail.lastChapter = v;
            v = AnalyzeRule.getString(ctx, root, rule.get("kind"));
            if (!v.isEmpty()) detail.kind = v;
            v = AnalyzeRule.getString(ctx, root, rule.get("tocUrl"));
            detail.tocUrl = v.isEmpty() ? detail.bookUrl : resolve(baseUrl, v);

            SourceRuleState.saveFrom(detailStateKey, ctx.vars);

            String replaceRegex = src.ruleContent == null
                    ? null : src.ruleContent.get("replaceRegex");
            if (replaceRegex != null && !replaceRegex.isEmpty() && !detail.intro.isEmpty()) {
                detail.intro = applySourceReplace(detail.intro, replaceRegex);
            }

            cleanDisplayFields(detail);

            if (detail.name.isEmpty()) {
                throw invalidData("书源[" + srcName(src) + "]详情数据异常："
                        + "详情页与搜索结果都未能给出书名（规则可能已过时）");
            }

            boolean anyExtracted = !detail.name.equals(nameBefore)
                    || !detail.author.equals(authorBefore)
                    || !detail.intro.equals(introBefore)
                    || !detail.coverUrl.equals(coverBefore)
                    || !detail.tocUrl.equals(detail.bookUrl)
                    || !ctx.vars.isEmpty();
            if (!anyExtracted) {
                log("fetchDetail 详情字段与搜索结果一致，按可用处理: "
                        + srcName(src) + " url=" + detail.bookUrl);
            }
            return detail;
        } catch (SourceEngine.SourceDataException e) {
            throw e;
        } catch (Exception e) {
            e.printStackTrace();
            throw new Exception("书源[" + srcName(src) + "]详情抓取失败: " + FriendlyError.of(e), e);
        }
    }

    static String resolveTocUrl(BookSource src, SearchBook book, String storedTocUrl) {
        if (!needsTocDerive(src, book == null ? null : book.bookUrl, storedTocUrl)) {
            return storedTocUrl;
        }
        try {
            BookDetail d = SourceEngine.fetchDetail(src, book);
            if (d != null && d.tocUrl != null && !d.tocUrl.trim().isEmpty()) {
                return d.tocUrl;
            }
        } catch (Exception ignored) {

        }
        return storedTocUrl;
    }

    static boolean needsTocDerive(BookSource src, String bookUrl, String storedTocUrl) {
        if (src == null || src.ruleBookInfo == null) {
            return false;
        }
        String rule = src.ruleBookInfo.get("tocUrl");
        if (rule == null || rule.trim().isEmpty()) {
            return false;
        }
        String toc = storedTocUrl == null ? "" : storedTocUrl.trim();
        if (toc.isEmpty()) {
            return true;
        }
        String bu = bookUrl == null ? "" : bookUrl.trim();
        return !bu.isEmpty() && toc.equals(bu);
    }

    static List<TocItem> fetchTocInternal(BookSource src, String bookUrl,
                                                  String tocUrl) throws Exception {
        if (src == null) {
            throw new Exception("书源为空，无法抓取目录");
        }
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

        Http.Response lastResp = null;

        String wvNote = null;
        RuleContext ctx = new RuleContext(src);
        String stateKey = SourceRuleState.key(src, bookUrl);
        if (!bookUrl.isEmpty() && !SourceRuleState.has(stateKey)
                && src.ruleBookInfo != null
                && !safe(src.ruleBookInfo.get("init")).isEmpty()) {
            SearchBook seed = new SearchBook();
            seed.bookUrl = bookUrl;
            seed.sourceUrl = src.bookSourceUrl;
            try {
                SourceEngine.fetchDetail(src, seed);
            } catch (Exception ignored) {

            }
        }
        SourceRuleState.loadInto(stateKey, ctx);

        ctx.jsBudgetEndMs = System.currentTimeMillis() + LIST_JS_BUDGET_MS;
        ctx.bookUrl = tocUrl == null ? "" : tocUrl;
        ctx.tocUrl = ctx.bookUrl;
        try {
            while (current != null && !current.isEmpty() && pages < MAX_TOC_PAGES) {
                if (!visited.add(current)) {
                    break;
                }
                pages++;
                long fetchStart = System.currentTimeMillis();
                boolean firstPage = pages == 1;

                CharsetDecider.UrlOptions pageOpt = firstPage
                        ? CharsetDecider.parseUrlOptions(current) : null;
                String body;
                String baseUrl;
                boolean viaWebView = false;
                if (firstPage && pageOpt.webView) {

                    WebViewFetcher.Outcome wvo = tryWebViewFetch(src, pageOpt);
                    wvNote = summarizeWebViewOutcome(wvo, WV_HEAD_CHARS);
                    WebViewFetcher.Result wv = wvo == null ? null : wvo.result;
                    if (wv != null) {
                        viaWebView = true;
                        body = wv.html;
                        baseUrl = wv.finalUrl != null && !wv.finalUrl.isEmpty()
                                ? wv.finalUrl : pageOpt.url;

                    } else {
                        Http.Response resp = fetchPage(src, current, "目录页");
                        lastResp = resp;
                        body = resp.body == null ? "" : resp.body;
                        baseUrl = resp.finalUrl != null && !resp.finalUrl.isEmpty()
                                ? resp.finalUrl : current;
                    }
                } else {
                    Http.Response resp = fetchPage(src, current, "目录页");
                    lastResp = resp;
                    body = resp.body == null ? "" : resp.body;
                    baseUrl = resp.finalUrl != null && !resp.finalUrl.isEmpty()
                            ? resp.finalUrl : current;
                }
                ctx.extendJsBudgetBy(System.currentTimeMillis() - fetchStart);
                ctx.baseUrl = baseUrl;
                Object root = prepareRoot(body, baseUrl, listRule);
                if (root == null) {

                    log("fetchToc 分页解析失败（已取 " + out.size() + " 章）: "
                            + srcName(src) + " url=" + current);
                    break;
                }
                int sizeBefore = out.size();
                SourceEngine.TocStats pageStats = new SourceEngine.TocStats();
                String next = parseTocPage(ctx, root, baseUrl, listRule,
                        nameRule, urlRule, nextRule, out, pageStats);
                if (shouldTryWebViewFallback(firstPage, viaWebView, sizeBefore, out.size())) {

                    WebViewFetcher.Outcome wvo = tryWebViewFetch(src, pageOpt);
                    wvNote = summarizeWebViewOutcome(wvo, WV_HEAD_CHARS);
                    WebViewFetcher.Result wv = wvo == null ? null : wvo.result;
                    if (wv != null) {
                        String wvBase = wv.finalUrl != null && !wv.finalUrl.isEmpty()
                                ? wv.finalUrl : pageOpt.url;
                        ctx.extendJsBudgetBy(System.currentTimeMillis() - fetchStart);
                        Object wvRoot = prepareRoot(wv.html, wvBase, listRule);
                        if (wvRoot != null) {
                            List<TocItem> wvItems = new ArrayList<>();
                            String wvNext = parseTocPage(ctx, wvRoot, wvBase, listRule,
                                    nameRule, urlRule, nextRule, wvItems, new SourceEngine.TocStats());
                            if (!wvItems.isEmpty()) {
                                log("fetchToc WebView 兜底成功（" + wvItems.size()
                                        + " 章）: " + srcName(src) + " url=" + current);
                                out.addAll(wvItems);
                                ctx.baseUrl = wvBase;
                                next = wvNext;
                            }
                        }
                    }
                }

                if (pageStats.raw > 0 && out.size() == sizeBefore) {
                    if (firstPage) {
                        throw invalidData("书源[" + srcName(src) + "]目录数据异常："
                                + "共解析到 " + pageStats.raw + " 条章节，但全部缺少"
                                + "章节名或有效链接（缺名 " + pageStats.droppedNoTitle
                                + " 条、缺链接 " + pageStats.droppedBadUrl
                                + " 条；sign 等参数获取失败或规则已过时）");
                    }
                    log("fetchToc 分页整页条目无效（raw=" + pageStats.raw
                            + "，已取 " + out.size() + " 章，继续翻页）: "
                            + srcName(src) + " url=" + current);
                } else if (pageStats.droppedNoTitle + pageStats.droppedBadUrl > 0) {
                    log("fetchToc 丢弃无效章节 " + (pageStats.droppedNoTitle
                            + pageStats.droppedBadUrl) + "/" + pageStats.raw
                            + "（缺名 " + pageStats.droppedNoTitle + "、缺链接 "
                            + pageStats.droppedBadUrl + "）: " + srcName(src));
                }
                if (out.size() >= MAX_TOC_ITEMS) {
                    log("fetchToc 章节数达上限截断: " + srcName(src));
                    break;
                }

                if (!firstPage && out.size() == sizeBefore) {
                    log("fetchToc 分页零新增停止翻页（已取 " + out.size()
                            + " 章）: " + srcName(src));
                    break;
                }
                if (pages >= MAX_TOC_PAGES && next != null && !next.isEmpty()) {
                    log("fetchToc 页数达上限 " + MAX_TOC_PAGES
                            + " 截断（目录可能不完整）: " + srcName(src));
                }
                if (firstPage && !viaWebView && next != null && !next.isEmpty()
                        && out.size() > sizeBefore
                        && fetchRemainingTocPagesParallel(src, ctx, body, baseUrl,
                                next, listRule, nameRule, urlRule, out, visited)) {
                    break;
                }
                current = next;
            }
        } catch (SourceEngine.SourceDataException e) {
            throw e;
        } catch (IOException e) {
            if (out.isEmpty()) {
                e.printStackTrace();
                throw new Exception("书源[" + srcName(src) + "]目录抓取失败: " + FriendlyError.of(e), e);
            }
            log("fetchToc 分页抓取失败，返回已取 " + out.size() + " 章: "
                    + srcName(src) + " err=" + FriendlyError.of(e));
        } catch (Exception e) {

            e.printStackTrace();
            throw new Exception("书源[" + srcName(src) + "]目录解析失败: " + FriendlyError.of(e), e);
        } finally {
            SourceRuleState.saveFrom(stateKey, ctx.vars);
        }
        if (reversed) {
            List<TocItem> rev = new ArrayList<>(out.size());
            for (int i = out.size() - 1; i >= 0; i--) {
                rev.add(out.get(i));
            }
            out = rev;
        }
        if (out.isEmpty()) {

            throw emptyData(buildEmptyTocMessage(
                    srcName(src), tocUrl, lastResp, wvNote));
        }
        return out;
    }

    static final int WV_HEAD_CHARS = 80;

    static final int EMPTY_TOC_MSG_MAX = 390;

    static String summarizeWebViewOutcome(WebViewFetcher.Outcome outcome, int headChars) {
        if (outcome == null) {
            return "｜WV:未触发";
        }
        if (outcome.result == null) {
            return "｜WV:" + (outcome.failure == null ? "null" : outcome.failure);
        }
        String html = outcome.result.html == null ? "" : outcome.result.html;
        int bytes = html.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        String head = html.length() > headChars ? html.substring(0, headChars) : html;
        head = head.replace('\r', ' ').replace('\n', ' ');
        String finalUrl = outcome.result.finalUrl == null ? "" : outcome.result.finalUrl;
        return "｜WV:最终地址 " + finalUrl + "，渲染 " + bytes + " 字节，含章节标记 "
                + (WebViewFetcher.containsTocMarker(html) ? "是" : "否")
                + "，开头: " + head;
    }

    static String buildEmptyTocMessage(String srcName, String tocUrl,
                                       Http.Response resp, String wvNote) {
        String prefix = "书源[" + srcName + "]目录为空: " + tocUrl;
        String wv = wvNote == null ? "｜WV:未触发" : wvNote;
        String msg = prefix + summarizeTocResponse(resp) + wv;
        if (msg.length() <= EMPTY_TOC_MSG_MAX) {
            return msg;
        }
        msg = prefix + summarizeTocResponse(resp, 60) + wv;
        if (msg.length() <= EMPTY_TOC_MSG_MAX) {
            return msg;
        }

        if (tocUrl != null) {
            int optIdx = tocUrl.indexOf(",{");
            if (optIdx > 0) {
                prefix = "书源[" + srcName + "]目录为空: "
                        + tocUrl.substring(0, optIdx + 2) + "…}";
                msg = prefix + summarizeTocResponse(resp, 60) + wv;
                if (msg.length() <= EMPTY_TOC_MSG_MAX) {
                    return msg;
                }
            }
        }

        int headIdx = wv.lastIndexOf("开头: ");
        if (headIdx >= 0 && wv.length() > headIdx + 34) {
            wv = wv.substring(0, headIdx + 34) + "…";
            msg = prefix + summarizeTocResponse(resp, 60) + wv;
        }
        if (msg.length() <= EMPTY_TOC_MSG_MAX) {
            return msg;
        }
        return msg.substring(0, EMPTY_TOC_MSG_MAX - 1) + "…";
    }

    static String parseTocPage(RuleContext ctx, Object root, String baseUrl,
                                       String listRule, String nameRule, String urlRule,
                                       String nextRule, List<TocItem> out, SourceEngine.TocStats stats) {
        boolean checkTitle = nameRule != null && !nameRule.trim().isEmpty();

        Set<String> seenUrls = new HashSet<>();
        for (TocItem t : out) {
            seenUrls.add(t.url);
        }
        for (Object item : AnalyzeRule.getElements(ctx, root, listRule)) {
            if (stats != null) {
                stats.raw++;
            }
            String title = AnalyzeRule.getString(ctx, item, nameRule);
            String url = resolve(baseUrl, AnalyzeRule.getString(ctx, item, urlRule));
            if (url.isEmpty() || !isNavigableChapterUrl(url)) {
                if (stats != null) {
                    stats.droppedBadUrl++;
                }
                continue;
            }
            if (checkTitle && title.trim().isEmpty()) {
                if (stats != null) {
                    stats.droppedNoTitle++;
                }
                continue;
            }
            if (!seenUrls.add(url)) {
                continue;
            }
            out.add(new TocItem(title, url));
        }
        String next = "";
        if (nextRule != null && !nextRule.trim().isEmpty()) {
            next = resolve(baseUrl, AnalyzeRule.getString(ctx, root, nextRule));
        }
        return next;
    }

    static String parseTocPage(RuleContext ctx, Object root, String baseUrl,
                                       String listRule, String nameRule, String urlRule,
                                       String nextRule, List<TocItem> out) {
        return parseTocPage(ctx, root, baseUrl, listRule, nameRule, urlRule,
                nextRule, out, new SourceEngine.TocStats());
    }

    static boolean fetchRemainingTocPagesParallel(BookSource src, RuleContext ctx,
                                                  String firstBody, String baseUrl,
                                                  String nextUrl, String listRule,
                                                  String nameRule, String urlRule,
                                                  List<TocItem> out, Set<String> visited) {
        try {
            java.util.regex.Matcher num = DIGITS_PATTERN.matcher(nextUrl);
            String bestPrefix = null;
            String bestSuffix = null;
            int bestMax = 0;
            while (num.find()) {
                String prefix = nextUrl.substring(0, num.start());
                String suffix = nextUrl.substring(num.end());
                int nextPage;
                try {
                    nextPage = Integer.parseInt(num.group());
                } catch (NumberFormatException e) {
                    continue;
                }
                if (nextPage < 2 || nextPage > 20) {
                    continue;
                }
                java.util.regex.Pattern hrefPat = java.util.regex.Pattern.compile(
                        "href=[\"']" + java.util.regex.Pattern.quote(
                                stripOrigin(prefix)) + "(\\d+)"
                                + java.util.regex.Pattern.quote(suffix) + "[\"']");
                java.util.regex.Matcher hm = hrefPat.matcher(firstBody);
                Set<Integer> found = new HashSet<>();
                int max = 0;
                while (hm.find()) {
                    int p = Integer.parseInt(hm.group(1));
                    found.add(p);
                    if (p > max) {
                        max = p;
                    }
                }
                if (found.contains(nextPage) && found.size() >= 3 && max >= 4
                        && max > bestMax) {
                    bestPrefix = prefix;
                    bestSuffix = suffix;
                    bestMax = max;
                }
            }
            if (bestPrefix == null) {
                return false;
            }
            int lastPage = Math.min(bestMax, MAX_TOC_PAGES);
            List<String> urls = new ArrayList<>();
            for (int p = 2; p <= lastPage; p++) {
                String u = bestPrefix + p + bestSuffix;
                if (visited.add(u)) {
                    urls.add(u);
                }
            }
            if (urls.size() < 3) {
                return false;
            }
            log("fetchToc 目录分页并发抓取 " + urls.size() + " 页: " + srcName(src));
            Http.Response[] resps = new Http.Response[urls.size()];
            java.util.concurrent.ExecutorService pool =
                    java.util.concurrent.Executors.newFixedThreadPool(6);
            try {
                List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
                for (int i = 0; i < urls.size(); i++) {
                    final int idx = i;
                    futures.add(pool.submit(() -> {
                        try {
                            resps[idx] = fetchPage(src, urls.get(idx), "目录页");
                        } catch (Exception e) {
                            resps[idx] = null;
                        }
                    }));
                }
                for (java.util.concurrent.Future<?> f : futures) {
                    f.get();
                }
            } finally {
                pool.shutdownNow();
            }
            if (resps[0] == null) {
                visited.removeAll(urls);
                return false;
            }
            for (int i = 0; i < urls.size(); i++) {
                if (resps[i] == null) {
                    try {
                        resps[i] = fetchPage(src, urls.get(i), "目录页");
                    } catch (Exception e) {
                        resps[i] = null;
                    }
                }
            }
            for (int i = 0; i < urls.size(); i++) {
                Http.Response resp = resps[i];
                if (resp == null) {
                    log("fetchToc 并发分页第 " + (i + 2) + " 页重试仍失败，跳过: "
                            + srcName(src));
                    continue;
                }
                String pageBase = resp.finalUrl != null && !resp.finalUrl.isEmpty()
                        ? resp.finalUrl : urls.get(i);
                ctx.baseUrl = pageBase;
                Object root = prepareRoot(resp.body == null ? "" : resp.body,
                        pageBase, listRule);
                if (root == null) {
                    break;
                }
                int before = out.size();
                parseTocPage(ctx, root, pageBase, listRule, nameRule, urlRule,
                        null, out, new SourceEngine.TocStats());
                if (out.size() == before) {
                    log("fetchToc 并发分页第 " + (i + 2) + " 页零新增，继续: "
                            + srcName(src));
                }
                if (out.size() >= MAX_TOC_ITEMS) {
                    break;
                }
            }
            return true;
        } catch (Exception e) {
            log("fetchToc 并发分页异常，回退串行: " + e);
            return false;
        }
    }

    private static String stripOrigin(String url) {
        int scheme = url.indexOf("://");
        if (scheme < 0) {
            return url;
        }
        int slash = url.indexOf('/', scheme + 3);
        return slash < 0 ? url : url.substring(slash);
    }

    static boolean shouldTryWebViewFallback(boolean firstPage, boolean viaWebView,
                                            int sizeBefore, int sizeAfter) {
        return firstPage && !viaWebView && sizeBefore == sizeAfter;
    }

    static boolean shouldFetchComicViaWebView(CharsetDecider.UrlOptions opt) {
        return opt != null && opt.webView;
    }

    static Map<String, String> tocWebViewHeaders(BookSource src,
                                                 CharsetDecider.UrlOptions opt) {
        Map<String, String> headers = parseHeader(src == null ? null : src.header);
        if (opt != null) {
            headers.putAll(opt.headers);
        }
        return headers;
    }

    static WebViewFetcher.Outcome tryWebViewFetch(
            BookSource src, CharsetDecider.UrlOptions opt) {
        if (opt == null || opt.url == null || opt.url.isEmpty()) {
            return null;
        }
        if (src == null || !SourceCookies.isRelatedHost(src.bookSourceUrl, opt.url)) {
            return new WebViewFetcher.Outcome(null, "blocked:origin");
        }
        try {

            return WebViewFetcher.fetchOutcome(opt.url, tocWebViewHeaders(src, opt),
                    WebViewFetcher.DEFAULT_TIMEOUT_MS,
                    src == null ? null : src.bookSourceUrl);
        } catch (Throwable t) {
            log("fetchToc WebView 兜底异常（已回退原流程）: " + t);
            return new WebViewFetcher.Outcome(null,
                    "error:" + t.getClass().getSimpleName());
        }
    }

    static String summarizeTocResponse(Http.Response resp) {
        return summarizeTocResponse(resp, 200);
    }

    static String summarizeTocResponse(Http.Response resp, int headChars) {
        if (resp == null) {
            return "（无响应记录）";
        }
        String body = resp.body == null ? "" : resp.body;
        int bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        String head = body.length() > headChars ? body.substring(0, headChars) : body;
        head = head.replace('\r', ' ').replace('\n', ' ');
        String finalUrl = resp.finalUrl == null ? "" : resp.finalUrl;
        return "（HTTP " + resp.code + "，最终地址: " + finalUrl
                + "，响应 " + bytes + " 字节，开头: " + head + "）";
    }

    static boolean isNavigableChapterUrl(String url) {
        if (url == null) {
            return false;
        }
        String u = url.trim().toLowerCase(java.util.Locale.ROOT);
        return !u.startsWith("javascript:") && !u.startsWith("data:")
                && !u.equals("#") && !u.isEmpty();
    }
}
