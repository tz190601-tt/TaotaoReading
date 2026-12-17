package com.taotao.wanxiang.video;

import com.taotao.wanxiang.source.WebViewFetcher;
import com.taotao.wanxiang.util.GuardedFetch;
import com.taotao.wanxiang.util.Http;
import com.taotao.wanxiang.util.Json;
import com.taotao.wanxiang.util.SsrfGuard;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

public final class ParseFallback {

    public static class Resolved {
        public String mediaUrl;
        public String referer = "";
        public String via = "";
    }

    private ParseFallback() {
    }

    public static Resolved resolve(String pageUrl, List<ParseService> parses,
                                   Map<String, String> siteHeaders) {
        List<Resolved> statics = resolveStaticCandidates(pageUrl, parses, siteHeaders);
        if (!statics.isEmpty()) {
            return statics.get(0);
        }
        return resolveSniff(pageUrl, siteHeaders, 15000);
    }

    public static List<Resolved> resolveStaticCandidates(String pageUrl,
                                                         List<ParseService> parses,
                                                         Map<String, String> siteHeaders) {
        List<Resolved> out = new ArrayList<>();
        if (pageUrl == null || pageUrl.trim().isEmpty()) {
            return out;
        }
        String page = pageUrl.trim();
        out.addAll(extractStaticCandidates(page, siteHeaders));
        if (parses != null && !parses.isEmpty()) {
            Resolved viaParse = resolveViaParseServices(page, parses);
            if (viaParse != null) {
                addUnique(out, viaParse);
            }
        }
        return out;
    }

    public static Resolved resolveSniff(String pageUrl, Map<String, String> siteHeaders,
                                        int timeoutMs) {
        if (pageUrl == null || pageUrl.trim().isEmpty()) {
            return null;
        }
        String page = pageUrl.trim();
        WebViewFetcher.SniffResult sniff =
                WebViewFetcher.sniffVideoUrl(page, siteHeaders,
                        timeoutMs > 0 ? timeoutMs : 15000);
        if (sniff != null && sniff.mediaUrl != null && !sniff.mediaUrl.isEmpty()
                && guarded(sniff.mediaUrl)) {
            Resolved r = new Resolved();
            r.mediaUrl = sniff.mediaUrl;
            r.referer = sniff.pageUrl == null ? "" : sniff.pageUrl;
            r.via = "sniff";
            return r;
        }
        return null;
    }

    static List<Resolved> extractStaticCandidates(String pageUrl,
                                                  Map<String, String> siteHeaders) {
        String https = GuardedHttpLogic.enforceHttps(pageUrl);
        if (https == null) {
            return new ArrayList<>();
        }
        try {
            byte[] body = GuardedFetch.fetchHead(https, siteHeaders, true, false,
                    524288, 3000, 4000);
            if (body == null || body.length == 0) {
                return new ArrayList<>();
            }
            return extractStaticCandidatesFromHtml(
                    new String(body, StandardCharsets.UTF_8), https);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    static List<Resolved> extractStaticCandidatesFromHtml(String html, String pageUrl) {
        List<Resolved> out = new ArrayList<>();
        if (html == null || html.isEmpty()) {
            return out;
        }
        String text = html.replace("\\/", "/").replace("&amp;", "&");
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        Pattern absolute = Pattern.compile(
                "(?i)(https?://[^\"'\\s<>\\\\]+?\\.(?:m3u8|mp4)(?:\\?[^\"'\\s<>\\\\]*)?)");
        Matcher matcher = absolute.matcher(text);
        while (matcher.find() && out.size() < 8) {
            addCandidate(out, seen, matcher.group(1), pageUrl);
        }
        Pattern relative = Pattern.compile(
                "(?i)(?<![\\w:/.-])(/[^\"'\\s<>\\\\]+?\\.(?:m3u8|mp4)(?:\\?[^\"'\\s<>\\\\]*)?)");
        matcher = relative.matcher(text);
        while (matcher.find() && out.size() < 8) {
            addCandidate(out, seen, matcher.group(1), pageUrl);
        }
        return out;
    }

    private static void addCandidate(List<Resolved> out, LinkedHashSet<String> seen,
                                     String candidate, String pageUrl) {
        if (candidate == null) {
            return;
        }
        String value = candidate.trim();
        while (!value.isEmpty() && ")]};,".indexOf(value.charAt(value.length() - 1)) >= 0) {
            value = value.substring(0, value.length() - 1);
        }
        String resolved = value;
        if (value.startsWith("/")) {
            try {
                resolved = new java.net.URL(new java.net.URL(pageUrl), value)
                        .toExternalForm();
            } catch (Exception e) {
                return;
            }
        }
        String https = GuardedHttpLogic.enforceHttps(resolved);
        if (https == null || !guarded(https) || !seen.add(https)) {
            return;
        }
        Resolved r = new Resolved();
        r.mediaUrl = https;
        r.referer = pageUrl;
        r.via = "static";
        out.add(r);
    }

    private static void addUnique(List<Resolved> out, Resolved candidate) {
        if (candidate == null || candidate.mediaUrl == null) {
            return;
        }
        for (Resolved existing : out) {
            if (candidate.mediaUrl.equals(existing.mediaUrl)) {
                return;
            }
        }
        out.add(candidate);
    }

    static Resolved resolveViaParseServices(String pageUrl, List<ParseService> parses) {
        List<ParseService> usable = new ArrayList<>();
        for (ParseService p : parses) {
            if (p != null && p.usable() && HttpsUpgrade.isHttps(p.url.trim())) {
                usable.add(p);
            }
        }
        if (usable.isEmpty()) {
            return null;
        }
        ExecutorService pool = Executors.newFixedThreadPool(
                Math.min(usable.size(), 4));
        try {
            java.util.concurrent.ExecutorCompletionService<Resolved> completion =
                    new java.util.concurrent.ExecutorCompletionService<>(pool);
            for (ParseService p : usable) {
                final ParseService service = p;
                completion.submit(new Callable<Resolved>() {
                    @Override
                    public Resolved call() {
                        return callParseService(service, pageUrl);
                    }
                });
            }
            long deadline = System.currentTimeMillis() + 8000;
            for (int done = 0; done < usable.size(); done++) {
                long wait = deadline - System.currentTimeMillis();
                if (wait <= 0) {
                    break;
                }
                try {
                    Future<Resolved> f = completion.poll(wait, TimeUnit.MILLISECONDS);
                    if (f == null) {
                        break;
                    }
                    Resolved r = f.get();
                    if (r != null) {
                        return r;
                    }
                } catch (Exception ignored) {
                }
            }
            return null;
        } finally {
            pool.shutdownNow();
        }
    }

    static Resolved callParseService(ParseService service, String pageUrl) {
        String base = service.url.trim();
        String url = base + CmsUrlBuilder.encode(pageUrl);
        try {
            SsrfGuard.checkUrl(url);
        } catch (Exception e) {
            return null;
        }
        Http.Response resp;
        try {
            resp = Http.requestStrict(url, "GET", null, null, "UTF-8", 6000);
        } catch (IOException e) {
            return null;
        }
        if (resp.code != 200 || resp.body == null) {
            return null;
        }
        String media = extractMediaUrl(resp.body);
        if (media == null) {
            return null;
        }
        try {
            SsrfGuard.checkUrl(media);
        } catch (Exception e) {
            return null;
        }
        Resolved r = new Resolved();
        r.mediaUrl = media;
        r.referer = pageUrl;
        r.via = service.name == null || service.name.isEmpty() ? "parse" : service.name;
        return r;
    }

    static String extractMediaUrl(String body) {
        if (body == null) {
            return null;
        }
        String trimmed = body.trim();
        if (trimmed.startsWith("{")) {
            try {
                Map<String, Object> map = Json.asObject(Json.parse(trimmed));
                if (map != null) {
                    String url = findUrlField(map, 0);
                    if (url != null) {
                        return url;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        int idx = trimmed.indexOf(".m3u8");
        if (idx >= 0) {
            String found = scanUrlAround(trimmed, idx);
            if (found != null) {
                return found;
            }
        }
        idx = trimmed.indexOf(".mp4");
        if (idx >= 0) {
            return scanUrlAround(trimmed, idx);
        }
        return null;
    }

    private static String findUrlField(Map<String, Object> map, int depth) {
        if (depth > 3) {
            return null;
        }
        String direct = Json.getString(map, "url", "");
        if (isMediaUrl(direct)) {
            return direct.trim();
        }
        for (Object value : map.values()) {
            Map<String, Object> nested = Json.asObject(value);
            if (nested != null) {
                String found = findUrlField(nested, depth + 1);
                if (found != null) {
                    return found;
                }
            }
            String s = Json.asString(value, "");
            if (isMediaUrl(s)) {
                return s.trim();
            }
        }
        return null;
    }

    private static boolean guarded(String url) {
        try {
            SsrfGuard.checkUrl(url);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isMediaUrl(String s) {
        if (s == null) {
            return false;
        }
        String t = s.trim();
        if (!HttpsUpgrade.isHttps(t)) {
            return false;
        }
        return EpisodeParser.isDirectUrl(t);
    }

    private static String scanUrlAround(String text, int extIndex) {
        int start = extIndex;
        while (start > 0) {
            char c = text.charAt(start - 1);
            if (Character.isWhitespace(c) || c == '"' || c == '\'' || c == '<'
                    || c == '>' || c == '(' || c == ')') {
                break;
            }
            start--;
        }
        int end = extIndex;
        while (end < text.length()) {
            char c = text.charAt(end);
            if (Character.isWhitespace(c) || c == '"' || c == '\'' || c == '<'
                    || c == '>' || c == ')' || c == '\\') {
                break;
            }
            end++;
        }
        String candidate = text.substring(start, end).replace("\\/", "/");
        return isMediaUrl(candidate) ? candidate : null;
    }
}
