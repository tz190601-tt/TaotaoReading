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

final class RequestBuilder {

    private RequestBuilder() {
    }

    static SourceEngine.RequestSpec buildSearchRequest(RuleContext ctx, BookSource src, String keyword) {
        String raw = src.searchUrl == null ? "" : src.searchUrl.trim();
        if (raw.isEmpty()) {
            throw new IllegalArgumentException("书源缺少 searchUrl");
        }

        String base = src.bookSourceUrl == null ? "" : src.bookSourceUrl;
        return buildListRequest(ctx, src, resolveKindUrl(base, stripLeadingTemplate(ctx, raw)),
                keyword, 1);
    }

    static String stripLeadingTemplate(RuleContext ctx, String raw) {
        if (raw == null) {
            return "";
        }
        String t = raw.trim();
        if (!t.startsWith("{{")) {
            return raw;
        }
        int end = t.indexOf("}}");
        if (end < 0 || end + 2 >= t.length()) {
            return raw;
        }
        String expr = t.substring(2, end);
        try {
            ctx.js().evalExpr(expr, null);
        } catch (Throwable ignored) {

        }
        return t.substring(end + 2).trim();
    }

    static SourceEngine.RequestSpec buildListRequest(RuleContext ctx, BookSource src,
                                        String rawTemplate, String keyword, int page) {
        ctx.page = Math.max(1, page);
        SourceEngine.RequestSpec spec = new SourceEngine.RequestSpec();
        spec.cookieKey = src == null ? null : src.bookSourceUrl;
        spec.headers.putAll(parseHeader(src.header));
        String raw = rawTemplate == null ? "" : rawTemplate.trim();
        String urlPart = applyUrlOptions(spec, raw);
        urlPart = evalUrlJs(ctx, urlPart);
        urlPart = applyUrlOptions(spec, urlPart == null ? "" : urlPart.trim());
        if (src != null && urlPart != null && urlPart.trim().startsWith("/")) {
            urlPart = resolveKindUrl(src.bookSourceUrl, urlPart.trim());
        }

        String encodedKey = CharsetDecider.encodeFormValue(keyword, spec.charset);
        spec.url = AnalyzeRule.substituteTemplates(ctx, null,
                replacePlaceholders(urlPart, encodedKey, page)).text;
        if (spec.body != null) {
            spec.body = AnalyzeRule.substituteTemplates(ctx, null,
                    replacePlaceholders(spec.body, encodedKey, page)).text;
        }
        return spec;
    }

    static String applyUrlOptions(SourceEngine.RequestSpec spec, String raw) {
        if (raw == null) {
            return "";
        }
        int optIdx = raw.indexOf(",{");
        if (optIdx <= 0 || !raw.endsWith("}")) {
            return raw;
        }
        String optJson = raw.substring(optIdx + 1);
        try {
            Map<String, Object> opt = Json.asObject(Json.parse(optJson));
            String method = Json.getString(opt, "method", "");
            if (!method.isEmpty()) {
                spec.method = method.toUpperCase(Locale.ROOT);
            }
            String body = Json.getString(opt, "body", "");
            if (!body.isEmpty()) {
                spec.body = body;
                if (method.isEmpty()) {
                    spec.method = "POST";
                }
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

                }
            }
            return raw.substring(0, optIdx);
        } catch (RuntimeException ignored) {
            return raw;
        }
    }

    static String evalUrlJs(RuleContext ctx, String urlPart) {
        if (urlPart == null) {
            return "";
        }
        String t = urlPart.trim();
        String lower = t.toLowerCase(Locale.ROOT);
        try {
            if (lower.startsWith("@js:")) {
                return JsEngine.stringify(ctx.js().eval(t.substring(4), null));
            }
            if (lower.startsWith("<js>")) {
                int end = lower.indexOf("</js>");
                if (end >= 0) {
                    String evaluated = JsEngine.stringify(
                            ctx.js().eval(t.substring(4, end), null));
                    String rest = t.substring(end + 5);
                    if (rest.trim().isEmpty()) {
                        return evaluated;
                    }
                    return (evaluated == null ? "" : evaluated) + rest;
                }
            }
        } catch (Throwable ignored) {

        }
        return urlPart;
    }

    static String replacePlaceholders(String text, String encodedKey, int page) {
        return text.replace("{{key}}", encodedKey)
                .replace("{{keyword}}", encodedKey)
                .replace("{{page}}", String.valueOf(Math.max(1, page)));
    }

    static Http.Response doRequest(SourceEngine.RequestSpec spec) throws IOException {

        String method = spec.method == null || spec.method.isEmpty()
                ? "GET" : spec.method.toUpperCase(Locale.ROOT);
        return Http.request(spec.url, method, spec.headers,
                "GET".equals(method) || "HEAD".equals(method) ? null : spec.body,
                spec.charset, spec.timeoutMs, spec.cookieKey);
    }
}
