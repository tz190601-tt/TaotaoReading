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

final class ListSearch {

    private ListSearch() {
    }

    static List<SearchBook> searchInternal(BookSource src, String keyword,
                                                   long deadlineMs)
            throws Exception {
        try {
            RuleContext ctx = new RuleContext(src);

            ctx.jsBudgetEndMs = System.currentTimeMillis() + LIST_JS_BUDGET_MS;
            if (deadlineMs > 0) {
                ctx.jsBudgetEndMs = Math.min(ctx.jsBudgetEndMs, deadlineMs);
            }
            ctx.key = keyword == null ? "" : keyword;
            ctx.page = 1;
            ctx.baseUrl = src.bookSourceUrl == null ? "" : src.bookSourceUrl;
            SourceEngine.RequestSpec spec = RequestBuilder.buildSearchRequest(ctx, src, ctx.key);
            spec.timeoutMs = SEARCH_TIMEOUT_MS;
            if (deadlineMs > 0) {
                long remain = deadlineMs - System.currentTimeMillis();
                if (remain <= 0) {
                    throw new IOException("书源[" + srcName(src) + "]搜索总时长超时");
                }
                spec.timeoutMs = (int) Math.max(1L, Math.min(SEARCH_TIMEOUT_MS, remain));
            }
            long fetchStart = System.currentTimeMillis();
            Http.Response resp = RequestBuilder.doRequest(spec);

            if (deadlineMs <= 0) {
                ctx.extendJsBudgetBy(System.currentTimeMillis() - fetchStart);
            }
            if (looksLikeLoginBlock(resp, spec.url)
                    || (resp.code == 403 && LoginUrlResolver.hasLogin(src))) {
                throw new SourceEngine.LoginRequiredException(src, "搜索", resp.code);
            }
            if (resp.code >= 400) {
                throw new IOException("书源[" + srcName(src) + "]搜索请求失败：HTTP "
                        + resp.code);
            }
            String body = resp.body == null ? "" : resp.body;
            String baseUrl = resp.finalUrl != null && !resp.finalUrl.isEmpty()
                    ? resp.finalUrl : spec.url;
            ctx.baseUrl = baseUrl;

            Map<String, String> rule = src.ruleSearch;
            String bookListRule = rule.get("bookList");
            List<SearchBook> out = new ArrayList<>();
            if (bookListRule == null || bookListRule.trim().isEmpty()) {
                return out;
            }
            Object root = prepareRoot(body, baseUrl, bookListRule);
            if (root == null) {

                throw invalidData("书源[" + srcName(src) + "]搜索数据异常："
                        + "接口返回内容无法按 JSON 解析（可能被拦截或接口已变更）");
            }
            int rawCount = 0;
            int droppedCount = 0;
            for (Object item : AnalyzeRule.getElements(ctx, root, bookListRule)) {
                rawCount++;
                Map<String, Object> varsBefore = SourceRuleState.deepCopyMap(ctx.vars);
                SearchBook book = new SearchBook();
                book.name = AnalyzeRule.getString(ctx, item, rule.get("name"));
                book.author = AnalyzeRule.getString(ctx, item, rule.get("author"));
                book.intro = AnalyzeRule.getString(ctx, item, rule.get("intro"));
                book.coverUrl = resolve(baseUrl, AnalyzeRule.getString(ctx, item, rule.get("coverUrl")));
                book.bookUrl = resolve(baseUrl, AnalyzeRule.getString(ctx, item, rule.get("bookUrl")));
                book.lastChapter = AnalyzeRule.getString(ctx, item, rule.get("lastChapter"));
                book.kind = AnalyzeRule.getString(ctx, item, rule.get("kind"));
                book.sourceUrl = src.bookSourceUrl;
                book.sourceName = src.bookSourceName;
                book.sourceType = src.bookSourceType;
                cleanDisplayFields(book);
                if (book.name.isEmpty() || book.bookUrl.isEmpty()) {
                    droppedCount++;
                    continue;
                }
                captureItemVars(src, book, varsBefore, ctx);
                out.add(book);
                if (out.size() >= MAX_SEARCH_RESULTS_PER_SOURCE) {
                    break;
                }
            }

            if (rawCount == 0 && out.isEmpty() && !baseUrl.equals(spec.url)
                    && src.ruleBookInfo != null) {
                String name = AnalyzeRule.getString(ctx, root,
                        src.ruleBookInfo.get("name"));
                String kw = ctx.key == null ? "" : ctx.key.trim();
                if (name != null && !name.trim().isEmpty() && !kw.isEmpty()
                        && (name.contains(kw) || kw.contains(name.trim()))) {
                    SearchBook book = new SearchBook();
                    book.name = name.trim();
                    book.author = AnalyzeRule.getString(ctx, root,
                            src.ruleBookInfo.get("author"));
                    book.coverUrl = resolve(baseUrl, AnalyzeRule.getString(ctx, root,
                            src.ruleBookInfo.get("coverUrl")));
                    book.bookUrl = baseUrl;
                    book.sourceUrl = src.bookSourceUrl;
                    book.sourceName = src.bookSourceName;
                    book.sourceType = src.bookSourceType;
                    cleanDisplayFields(book);
                    out.add(book);
                }
            }
            if (rawCount > 0 && out.isEmpty()) {
                throw invalidData("书源[" + srcName(src) + "]搜索数据异常："
                        + "共解析到 " + rawCount + " 条结果，但全部缺少书名或链接"
                        + "（规则可能已过时）");
            }
            if (droppedCount > 0) {
                log("search 丢弃缺书名/链接条目 " + droppedCount + "/" + rawCount
                        + ": " + srcName(src));
            }
            return out;
        } catch (SourceEngine.SourceDataException e) {
            throw e;
        } catch (Exception e) {
            e.printStackTrace();
            throw new Exception("书源[" + srcName(src) + "]搜索失败: " + FriendlyError.of(e), e);
        }
    }

    static List<SearchBook> exploreInternal(BookSource src, SourceEngine.ExploreKind kind, int page)
            throws Exception {
        try {
            Map<String, String> rule = effectiveExploreRule(src);
            String bookListRule = rule == null ? null : rule.get("bookList");
            List<SearchBook> out = new ArrayList<>();
            if (kind == null || kind.url == null || kind.url.trim().isEmpty()
                    || bookListRule == null || bookListRule.trim().isEmpty()) {
                return out;
            }
            RuleContext ctx = new RuleContext(src);

            ctx.jsBudgetEndMs = System.currentTimeMillis() + LIST_JS_BUDGET_MS;
            ctx.page = Math.max(1, page);
            ctx.baseUrl = src.bookSourceUrl == null ? "" : src.bookSourceUrl;
            String template = resolveKindUrl(ctx.baseUrl, kind.url);
            SourceEngine.RequestSpec spec = RequestBuilder.buildListRequest(ctx, src, template, "", ctx.page);
            long fetchStart = System.currentTimeMillis();
            Http.Response resp = RequestBuilder.doRequest(spec);
            ctx.extendJsBudgetBy(System.currentTimeMillis() - fetchStart);
            if (looksLikeLoginBlock(resp, spec.url)
                    || (resp.code == 403 && LoginUrlResolver.hasLogin(src))) {
                throw new SourceEngine.LoginRequiredException(src, "发现页", resp.code);
            }
            if (resp.code >= 400) {
                throw new IOException("书源[" + srcName(src) + "]发现页请求失败：HTTP "
                        + resp.code);
            }
            String body = resp.body == null ? "" : resp.body;
            String baseUrl = resp.finalUrl != null && !resp.finalUrl.isEmpty()
                    ? resp.finalUrl : spec.url;
            ctx.baseUrl = baseUrl;
            Object root = prepareRoot(body, baseUrl, bookListRule);
            if (root == null) {

                throw invalidData("书源[" + srcName(src) + "]发现数据异常："
                        + "接口返回内容无法按 JSON 解析（可能被拦截或接口已变更）");
            }
            int rawCount = 0;
            int droppedCount = 0;
            for (Object item : AnalyzeRule.getElements(ctx, root, bookListRule)) {
                rawCount++;
                Map<String, Object> varsBefore = SourceRuleState.deepCopyMap(ctx.vars);
                SearchBook book = new SearchBook();
                book.name = AnalyzeRule.getString(ctx, item, rule.get("name"));
                book.author = AnalyzeRule.getString(ctx, item, rule.get("author"));
                book.intro = AnalyzeRule.getString(ctx, item, rule.get("intro"));
                book.coverUrl = resolve(baseUrl, AnalyzeRule.getString(ctx, item, rule.get("coverUrl")));
                book.bookUrl = resolve(baseUrl, AnalyzeRule.getString(ctx, item, rule.get("bookUrl")));
                book.lastChapter = AnalyzeRule.getString(ctx, item, rule.get("lastChapter"));
                book.kind = AnalyzeRule.getString(ctx, item, rule.get("kind"));
                book.sourceUrl = src.bookSourceUrl;
                book.sourceName = src.bookSourceName;
                book.sourceType = src.bookSourceType;
                cleanDisplayFields(book);
                if (book.name.isEmpty() || book.bookUrl.isEmpty()) {
                    droppedCount++;
                    continue;
                }
                captureItemVars(src, book, varsBefore, ctx);
                out.add(book);
                if (out.size() >= MAX_EXPLORE_RESULTS_PER_SOURCE) break;
            }
            if (rawCount > 0 && out.isEmpty()) {
                throw invalidData("书源[" + srcName(src) + "]发现数据异常："
                        + "共解析到 " + rawCount + " 条结果，但全部缺少书名或链接"
                        + "（规则可能已过时）");
            }
            if (droppedCount > 0) {
                log("explore 丢弃缺书名/链接条目 " + droppedCount + "/" + rawCount
                        + ": " + srcName(src));
            }
            return out;
        } catch (SourceEngine.SourceDataException e) {
            throw e;
        } catch (Exception e) {
            e.printStackTrace();
            throw new Exception("书源[" + srcName(src) + "]发现加载失败: " + FriendlyError.of(e), e);
        }
    }
}
