package com.taotao.wanxiang.source;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ComicPages {

    private static final Pattern IMG_TAG =
            Pattern.compile("(?i)<img\\b[^>]*>");
    private static final Pattern ABSOLUTE_URL =
            Pattern.compile("https?://[^\\s\"'<>\\\\\\]]+");
    private static final String[] IMG_ATTRS = {"data-src", "data-original", "data-lazy-src", "src"};

    private ComicPages() {
    }

    public static String joinImages(List<String> urls) {
        if (urls == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String u : urls) {
            if (u == null) {
                continue;
            }
            String t = u.trim();
            if (t.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(t);
        }
        return sb.toString();
    }

    public static List<String> splitImages(String cachedText) {
        List<String> out = new ArrayList<>();
        if (cachedText == null || cachedText.isEmpty()) {
            return out;
        }
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (String line : cachedText.split("\n")) {
            String t = line.trim();
            if (!t.isEmpty() && seen.add(t)) {
                out.add(t);
            }
        }
        return out;
    }

    public static List<String> extractUrlsFromText(String text, String baseUrl) {
        List<String> out = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) {
            return out;
        }
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("<img")) {
            for (String tag : imgTags(text)) {
                String url = imgUrlFromTag(tag);
                if (url != null && !url.isEmpty()) {
                    String abs = resolveUrl(baseUrl, url);
                    if (!abs.isEmpty() && !isBareOrigin(abs) && seen.add(abs)) {
                        out.add(abs);
                    }
                }
            }

            return out;
        }

        Matcher um = ABSOLUTE_URL.matcher(text);
        while (um.find()) {
            String u = um.group();
            if (!isBareOrigin(u) && seen.add(u)) {
                out.add(u);
            }
        }
        if (!out.isEmpty()) {
            return out;
        }

        for (String line : text.split("\n")) {
            String t = stripQuotes(line.trim());
            if (t.isEmpty() || t.contains(" ") || t.contains("<")
                    || !looksLikeImagePath(t)) {
                continue;
            }
            String abs = resolveUrl(baseUrl, t);
            if (!abs.isEmpty() && seen.add(abs)) {
                out.add(abs);
            }
        }
        return out;
    }

    static List<String> imgTags(String text) {
        List<String> out = new ArrayList<>();
        String lower = text.toLowerCase(Locale.ROOT);
        int i = 0;
        while (true) {
            int start = lower.indexOf("<img", i);
            if (start < 0) {
                break;
            }
            int after = start + 4;
            if (after < text.length()) {
                char c = text.charAt(after);
                if (Character.isLetterOrDigit(c) || c == '-') {
                    i = after;
                    continue;
                }
            }
            char quote = 0;
            int j = after;
            while (j < text.length()) {
                char c = text.charAt(j);
                if (quote != 0) {
                    if (c == quote) {
                        quote = 0;
                    }
                } else if (c == '"' || c == '\'') {
                    quote = c;
                } else if (c == '>') {
                    break;
                }
                j++;
            }
            if (j >= text.length()) {
                break;
            }
            out.add(text.substring(start, j + 1));
            i = j + 1;
        }
        return out;
    }

    private static final Pattern IMAGE_EXT =
            Pattern.compile("(?i)\\.(jpg|jpeg|png|gif|webp|bmp|avif)(\\?|$)");

    static boolean looksLikeImagePath(String s) {
        return s.contains("/") || IMAGE_EXT.matcher(s).find();
    }

    static String imgUrlFromTag(String tag) {
        if (tag == null) {
            return null;
        }
        String placeholder = null;
        for (String attr : IMG_ATTRS) {
            String v = attrValue(tag, attr, '"');
            if (v == null) {
                v = attrValue(tag, attr, '\'');
            }
            if (v == null) {
                v = attrValueUnquoted(tag, attr);
            }
            if (v == null) {
                continue;
            }
            if (isPlaceholderUrl(v)) {
                if (placeholder == null) {
                    placeholder = v;
                }
                continue;
            }
            return v;
        }
        String srcset = attrValue(tag, "srcset", '"');
        if (srcset == null) {
            srcset = attrValue(tag, "srcset", '\'');
        }
        if (srcset != null) {
            String first = srcset.trim().split("\\s+")[0].replaceAll(",$", "");
            if (!first.isEmpty() && !isPlaceholderUrl(first)) {
                return first;
            }
        }
        return placeholder;
    }

    private static boolean isPlaceholderUrl(String url) {
        String bare = url.trim();
        int q = bare.indexOf('?');
        if (q >= 0) {
            bare = bare.substring(0, q);
        }
        int slash = bare.lastIndexOf('/');
        String base = (slash >= 0 ? bare.substring(slash + 1) : bare)
                .toLowerCase(Locale.ROOT);
        return PLACEHOLDER_BASENAMES.contains(base);
    }

    private static String attrValueUnquoted(String tag, String attr) {
        java.util.regex.Matcher m = Pattern.compile(
                "(?i)(?<![-\\w])" + attr + "\\s*=\\s*([^\\s>]+)").matcher(tag);
        if (!m.find()) {
            return null;
        }
        String v = m.group(1).trim();
        if (v.startsWith("\"") || v.startsWith("'")) {
            return null;
        }
        return v.isEmpty() ? null : v;
    }

    private static String attrValue(String tag, String attr, char quote) {
        Matcher m = Pattern.compile("(?i)(?<![-\\w])" + attr + "\\s*=\\s*" + quote).matcher(tag);
        if (!m.find()) {
            return null;
        }
        int start = m.end();
        int optIdx = tag.indexOf(",{", start);
        int endQuote = tag.indexOf(quote, start);
        if (optIdx >= 0 && (endQuote < 0 || optIdx < endQuote)) {

            int depth = 0;
            for (int i = optIdx + 1; i < tag.length(); i++) {
                char c = tag.charAt(i);
                if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    depth--;
                    if (depth == 0) {
                        return tag.substring(start, i + 1).trim();
                    }
                }
            }
            return null;
        }
        if (endQuote < 0) {
            return null;
        }
        String v = tag.substring(start, endQuote).trim();
        return v.isEmpty() ? null : v;
    }

    static boolean isBareOrigin(String url) {
        if (url == null) {
            return true;
        }
        String u = url.trim();
        int optIdx = u.indexOf(",{");
        if (optIdx > 0) {
            u = u.substring(0, optIdx);
        }
        int scheme = u.indexOf("://");
        if (scheme < 0) {
            return false;
        }
        String rest = u.substring(scheme + 3);
        int slash = rest.indexOf('/');
        if (slash < 0) {
            return true;
        }
        String path = rest.substring(slash);
        int q = path.indexOf('?');
        if (q >= 0) {
            path = path.substring(0, q);
        }
        return path.length() <= 1;
    }

    public static String resolveUrl(String base, String rel) {
        if (rel == null) {
            return "";
        }
        String r = rel.trim();
        if (r.isEmpty()) {
            return "";
        }
        if (r.startsWith("data:")) {
            return r;
        }
        String suffix = "";
        int optIdx = r.indexOf(",{");
        if (optIdx > 0 && r.endsWith("}")) {
            suffix = r.substring(optIdx);
            r = r.substring(0, optIdx);
        }
        String lower = r.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return r + suffix;
        }
        if (base == null || base.isEmpty()) {
            return r + suffix;
        }
        String b = base;
        int bOpt = b.indexOf(",{");
        if (bOpt > 0) {
            b = b.substring(0, bOpt);
        }
        if (r.startsWith("//")) {
            int colon = b.indexOf(':');
            String scheme = colon > 0 ? b.substring(0, colon) : "https";
            return scheme + ":" + r + suffix;
        }
        if (r.startsWith("/")) {
            int authStart = b.indexOf("://");
            if (authStart < 0) {
                return r + suffix;
            }
            int pathStart = b.indexOf('/', authStart + 3);
            String origin = pathStart < 0 ? b : b.substring(0, pathStart);
            return origin + r + suffix;
        }

        int lastSlash = b.lastIndexOf('/');
        int authStart = b.indexOf("://");
        if (lastSlash <= (authStart < 0 ? -1 : authStart + 2)) {
            return b + "/" + r + suffix;
        }
        return b.substring(0, lastSlash + 1) + r + suffix;
    }

    public static final class Validation {
        public final List<String> kept;
        public final int droppedPlaceholder;
        public final int droppedPageUrl;

        Validation(List<String> kept, int droppedPlaceholder, int droppedPageUrl) {
            this.kept = kept;
            this.droppedPlaceholder = droppedPlaceholder;
            this.droppedPageUrl = droppedPageUrl;
        }
    }

    private static final java.util.Set<String> PLACEHOLDER_BASENAMES =
            new java.util.HashSet<>(java.util.Arrays.asList(
                    "load.gif", "loading.gif", "loading.png", "loading.jpg",
                    "placeholder.gif", "placeholder.png", "placeholder.jpg",
                    "blank.gif", "blank.png",
                    "nopic.gif", "nopic.png", "nopic.jpg",
                    "noimage.gif", "noimage.png", "no_image.png",
                    "picloading.gif", "imgloading.gif"));

    public static Validation validateImageUrls(List<String> urls) {
        List<String> kept = new ArrayList<>();
        int droppedPlaceholder = 0;
        int droppedPageUrl = 0;
        if (urls != null) {
            for (String u : urls) {
                if (u == null) {
                    continue;
                }
                String bare = u.trim();
                if (bare.isEmpty()) {
                    droppedPlaceholder++;
                    continue;
                }
                if (bare.startsWith("data:")) {
                    kept.add(u);
                    continue;
                }

                String lowerBare = bare.toLowerCase(Locale.ROOT);
                if (!lowerBare.startsWith("http://") && !lowerBare.startsWith("https://")
                        && !lowerBare.startsWith("file://")
                        && lowerBare.contains(":")) {
                    droppedPlaceholder++;
                    continue;
                }
                int optIdx = bare.indexOf(",{");
                if (optIdx > 0) {
                    bare = bare.substring(0, optIdx);
                }
                String path = bare;
                int q = path.indexOf('?');
                if (q >= 0) {
                    path = path.substring(0, q);
                }
                int h = path.indexOf('#');
                if (h >= 0) {
                    path = path.substring(0, h);
                }
                String lower = path.toLowerCase(Locale.ROOT);
                if (lower.endsWith(".htm") || lower.endsWith(".html")) {
                    droppedPageUrl++;
                    continue;
                }
                String base = lower;
                int slash = base.lastIndexOf('/');
                if (slash >= 0) {
                    base = base.substring(slash + 1);
                }
                if (PLACEHOLDER_BASENAMES.contains(base)) {
                    droppedPlaceholder++;
                    continue;
                }
                kept.add(u);
            }
        }
        return new Validation(kept, droppedPlaceholder, droppedPageUrl);
    }

    public static String withRequestHeaders(String url, String referer,
                                            Map<String, String> sourceHeaders) {
        if (url == null) {
            return null;
        }
        String u = url.trim();
        if (u.isEmpty() || u.startsWith("data:") || u.startsWith("file://")) {
            return url;
        }
        CharsetDecider.UrlOptions opt = CharsetDecider.parseUrlOptions(u);
        Map<String, String> merged = new LinkedHashMap<>();
        if (sourceHeaders != null) {
            for (Map.Entry<String, String> e : sourceHeaders.entrySet()) {

                if (e.getKey() != null && e.getValue() != null
                        && !"Authorization".equalsIgnoreCase(e.getKey())) {
                    merged.put(e.getKey(), e.getValue());
                }
            }
        }
        merged.putAll(opt.headers);
        if (referer != null && !referer.trim().isEmpty()
                && !hasHeader(merged, "Referer")) {
            merged.put("Referer", referer.trim());
        }
        if (merged.isEmpty()) {
            return url;
        }
        StringBuilder sb = new StringBuilder(opt.url);
        sb.append(",{\"headers\":{");
        boolean first = true;
        for (Map.Entry<String, String> e : merged.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append('"').append(jsonEscape(e.getKey())).append("\":\"")
                    .append(jsonEscape(e.getValue())).append('"');
        }
        sb.append('}');
        if (opt.charset != null && !opt.charset.isEmpty()) {
            sb.append(",\"charset\":\"").append(jsonEscape(opt.charset)).append('"');
        }
        sb.append('}');
        return sb.toString();
    }

    private static boolean hasHeader(Map<String, String> headers, String name) {
        for (String k : headers.keySet()) {
            if (k != null && k.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    private static String jsonEscape(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    private static String stripQuotes(String s) {
        String t = s;
        if (t.length() >= 2) {
            char a = t.charAt(0);
            char z = t.charAt(t.length() - 1);
            if ((a == '"' && z == '"') || (a == '\'' && z == '\'')) {
                t = t.substring(1, t.length() - 1).trim();
            }
        }
        return t;
    }
}
