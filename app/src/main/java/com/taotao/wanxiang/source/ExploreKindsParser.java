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

final class ExploreKindsParser {

    private static final java.util.regex.Pattern TEMPLATE_PLACEHOLDER_PATTERN =
            java.util.regex.Pattern.compile("\\{\\{[^}]*\\}\\}");

    private ExploreKindsParser() {
    }

    static List<SourceEngine.ExploreKind> exploreKindsRaw(BookSource src) {
        List<SourceEngine.ExploreKind> out = new ArrayList<>();
        if (src == null) {
            return out;
        }
        if (src.exploreKinds != null && !src.exploreKinds.trim().isEmpty()) {
            out.addAll(parseKindsAuto(src.exploreKinds));
            if (!out.isEmpty()) {
                return out;
            }
        }
        String raw = src.exploreUrl == null ? "" : src.exploreUrl.trim();
        if (raw.isEmpty()) {
            return out;
        }
        String lower = raw.toLowerCase(Locale.ROOT);
        if (lower.startsWith("@js:") || lower.contains("<js>")) {
            RuleContext ctx = new RuleContext(src);

            ctx.jsBudgetEndMs = System.currentTimeMillis() + LIST_JS_BUDGET_MS;
            ctx.baseUrl = src.bookSourceUrl == null ? "" : src.bookSourceUrl;
            String evaluated = evalUrlJsStrict(ctx, raw);
            if (evaluated == null || evaluated.trim().isEmpty()) {
                return out;
            }
            evaluated = evaluated.trim();
            out.addAll(parseKindsAuto(evaluated));
            return out;
        }
        out.addAll(parseKindsAuto(raw));
        if (out.isEmpty() && !raw.startsWith("[") && !raw.startsWith("{")) {
            out.add(new SourceEngine.ExploreKind("全部", raw));
        }
        return out;
    }

    private static List<SourceEngine.ExploreKind> parseKindsAuto(String text) {
        List<SourceEngine.ExploreKind> out = new ArrayList<>(parseKindsJson(text));
        if (out.isEmpty() && text != null) {
            String t = text.trim();
            if (!t.startsWith("[") && !t.startsWith("{")) {
                out.addAll(parseKindsText(text));
            }
        }
        return out;
    }

    static List<SourceEngine.ExploreKind> parseKindsText(String text) {
        List<SourceEngine.ExploreKind> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        String t = text.trim();
        if (t.isEmpty()) {
            return out;
        }
        String[] segments = t.contains("::")
                ? t.split("&&|\\r?\\n") : t.split("\\r?\\n");
        for (String seg : segments) {
            String s = seg.trim();
            if (s.isEmpty()) {
                continue;
            }
            int idx = s.indexOf("::");
            if (idx >= 0) {
                String title = s.substring(0, idx).trim();
                String url = s.substring(idx + 2).trim();
                if (!url.isEmpty()) {
                    out.add(new SourceEngine.ExploreKind(title.isEmpty() ? "全部" : title, url));
                }
            } else {
                out.add(new SourceEngine.ExploreKind("全部", s));
            }
        }
        return out;
    }

    private static String evalUrlJsStrict(RuleContext ctx, String urlPart) {
        if (urlPart == null) {
            return "";
        }
        String t = urlPart.trim();
        String lower = t.toLowerCase(Locale.ROOT);
        try {
            if (lower.startsWith("@js:")) {
                return JsEngine.stringify(ctx.js().eval(t.substring(4), null));
            }
            int jsStart = lower.indexOf("<js>");
            int jsEnd = lower.lastIndexOf("</js>");
            if (jsStart >= 0 && jsEnd > jsStart) {
                String prefix = t.substring(0, jsStart);
                String code = t.substring(jsStart + 4, jsEnd);
                String evaluated = JsEngine.stringify(ctx.js().eval(code, null));
                if (evaluated.isEmpty()) {
                    return "";
                }
                return prefix + evaluated;
            }
        } catch (Throwable ignored) {
            return "";
        }
        return t;
    }

    private static List<SourceEngine.ExploreKind> parseKindsJson(String text) {
        List<SourceEngine.ExploreKind> out = new ArrayList<>();
        Object root;
        try {
            root = Json.parse(text);
        } catch (RuntimeException e) {

            if (text != null && text.trim().startsWith("[")) {
                for (String frag : splitTopLevelObjects(text)) {
                    try {
                        Object o = Json.parse(frag);
                        if (o instanceof Map) {
                            SourceEngine.ExploreKind k = kindFromMap(Json.asObject(o));
                            if (k != null) {
                                out.add(k);
                            }
                        }
                    } catch (RuntimeException ignored) {

                    }
                }
            }
            return out;
        }
        if (root instanceof Map) {
            SourceEngine.ExploreKind k = kindFromMap(Json.asObject(root));
            if (k != null) {
                out.add(k);
            }
            return out;
        }
        if (root instanceof List) {
            for (Object item : (List<?>) root) {
                if (item instanceof Map) {
                    SourceEngine.ExploreKind k = kindFromMap(Json.asObject(item));
                    if (k != null) {
                        out.add(k);
                    }
                }
            }
        }
        return out;
    }

    private static List<String> splitTopLevelObjects(String text) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        int start = -1;
        boolean inStr = false;
        boolean esc = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inStr) {
                if (esc) {
                    esc = false;
                } else if (c == '\\') {
                    esc = true;
                } else if (c == '"') {
                    inStr = false;
                }
                continue;
            }
            if (c == '"') {
                inStr = true;
            } else if (c == '{') {
                if (depth == 0) {
                    start = i;
                }
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0 && start >= 0) {
                    out.add(text.substring(start, i + 1));
                    start = -1;
                } else if (depth < 0) {
                    depth = 0;
                }
            }
        }
        return out;
    }

    static List<SourceEngine.ExploreKind> cleanKinds(List<SourceEngine.ExploreKind> in) {
        List<SourceEngine.ExploreKind> out = new ArrayList<>();
        if (in != null) {
            for (SourceEngine.ExploreKind k : in) {
                if (k == null) {
                    continue;
                }
                String url = k.url == null ? "" : k.url.trim();
                if (url.isEmpty()) {
                    continue;
                }
                if (url.contains("undefined")) {
                    continue;
                }
                if (!url.contains("/")) {
                    continue;

                }
                String title = cleanKindTitle(k.title);
                if (!title.isEmpty() && isSymbolOnly(title)) {
                    continue;
                }
                out.add(new SourceEngine.ExploreKind(title, url));
            }
        }
        if (out.size() > 1) {

            int seq = 0;
            boolean quanbuKept = false;
            for (SourceEngine.ExploreKind k : out) {
                if ("全部".equals(k.title) && !quanbuKept) {
                    quanbuKept = true;
                    continue;
                }
                if (k.title.isEmpty() || "全部".equals(k.title)) {
                    String derived = deriveKindName(k.url);
                    k.title = derived != null ? derived : ("分类 " + (++seq));
                }
            }
        } else if (out.size() == 1 && out.get(0).title.isEmpty()) {
            out.get(0).title = "全部";
        }

        List<SourceEngine.ExploreKind> dedup = new ArrayList<>();
        Set<String> seenPair = new HashSet<>();
        Map<String, Integer> seenTitle = new LinkedHashMap<>();
        for (SourceEngine.ExploreKind k : out) {
            if (!seenPair.add(k.title + "\n" + k.url)) {
                continue;
            }
            Integer n = seenTitle.get(k.title);
            if (n == null) {
                seenTitle.put(k.title, 1);
            } else {
                seenTitle.put(k.title, n + 1);
                k.title = k.title + "（" + (n + 1) + "）";
            }
            dedup.add(k);
        }
        return dedup;
    }

    static String cleanKindTitle(String title) {
        if (title == null) {
            return "";
        }
        String t = title;
        if (t.contains("<")) {
            t = AnalyzeRule.stripHtml(t);
        }
        StringBuilder sb = new StringBuilder(t.length());
        boolean lastWasSpace = true;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '\u200B' || c == '\u200C' || c == '\u200D' || c == '\uFEFF'
                    || c == '\u2060' || c == '\u00AD') {
                continue;
            }
            if (c < 0x20 || c == 0x7F || c == '\u00A0' || c == '\u3000') {
                c = ' ';
            }
            if (c == ' ') {
                if (lastWasSpace) {
                    continue;
                }
                lastWasSpace = true;
            } else {
                lastWasSpace = false;
            }
            sb.append(c);
        }
        int len = sb.length();
        if (len > 0 && sb.charAt(len - 1) == ' ') {
            sb.setLength(len - 1);
        }
        return sb.toString();
    }

    private static boolean isSymbolOnly(String s) {
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            if (Character.isLetterOrDigit(cp)) {
                return false;
            }
            i += Character.charCount(cp);
        }
        return true;
    }

    private static final Set<String> GENERIC_SEGMENTS = new HashSet<>(Arrays.asList(
            "class", "sort", "list", "category", "type", "channel", "index", "page",
            "book", "novel", "show", "more", "fenlei", "html", "htm", "php", "aspx"));

    private static String deriveKindName(String url) {
        String u = url;
        int q = u.indexOf('?');
        if (q >= 0) {
            u = u.substring(0, q);
        }
        int h = u.indexOf('#');
        if (h >= 0) {
            u = u.substring(0, h);
        }
        u = TEMPLATE_PLACEHOLDER_PATTERN.matcher(u).replaceAll("");
        String[] parts = u.split("/");
        for (int i = parts.length - 1; i >= 0; i--) {
            String seg = parts[i].trim();
            if (seg.isEmpty()) {
                continue;
            }
            int dot = seg.lastIndexOf('.');
            if (dot > 0) {
                seg = seg.substring(0, dot);
            }
            seg = cleanKindTitle(seg);

            int a = 0, b = seg.length();
            while (a < b && !Character.isLetterOrDigit(seg.charAt(a))) {
                a++;
            }
            while (b > a && !Character.isLetterOrDigit(seg.charAt(b - 1))) {
                b--;
            }
            seg = seg.substring(a, b);
            if (seg.isEmpty() || isSymbolOnly(seg)) {
                continue;
            }
            if (GENERIC_SEGMENTS.contains(seg.toLowerCase(Locale.ROOT))) {
                continue;
            }
            boolean allDigits = true;
            for (int j = 0; j < seg.length(); j++) {
                if (!Character.isDigit(seg.charAt(j))) {
                    allDigits = false;
                    break;
                }
            }
            if (allDigits) {
                continue;
            }
            return seg.length() > 12 ? seg.substring(0, 12) : seg;
        }
        return null;
    }

    private static SourceEngine.ExploreKind kindFromMap(Map<String, Object> m) {
        String url = Json.getString(m, "url", "");
        if (url.trim().isEmpty()) {
            return null;
        }
        String title = Json.getString(m, "title", "");
        if (title.trim().isEmpty()) {
            title = Json.getString(m, "name", "全部");
        }
        return new SourceEngine.ExploreKind(title, url);
    }
}
