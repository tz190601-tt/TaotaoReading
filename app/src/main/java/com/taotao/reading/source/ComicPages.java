package com.taotao.reading.source;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 漫画章节图片列表的纯逻辑（v2.1.0，JVM 可测）。
 *
 * <p>Legado 漫画源（bookSourceType=2）的正文规则产物不是文字，而是图片
 * 清单，常见三种形态：①逐行一个图片 URL；②一段含 {@code <img>} 标签的
 * HTML（不少源的 content 规则用 JS 把 URL 列表拼成 img 标签串）；
 * ③JSON 接口返回的字符串/数组里夹着 URL。本类负责把这三种形态统一
 * 提取为有序 URL 列表，并负责列表与「正文缓存文本」之间的互转。</p>
 *
 * <p><b>缓存语义借用（重要）</b>：漫画章节的图片列表复用文字书的正文
 * 缓存通道存储——content_cache / downloaded_chapters 里漫画章节的
 * content 字段存的不是正文，而是「每行一个图片 URL」的清单文本
 * （{@link #joinImages} 的产物）。读取方必须先按书籍来源类型分流：
 * type=2 的书一律用 {@link #splitImages} 拆行成页，绝不能把这段文本
 * 当文字正文送进文字阅读器（入口分流见 ui.ReaderRouter）。</p>
 */
public final class ComicPages {

    private static final Pattern IMG_TAG =
            Pattern.compile("(?i)<img\\b[^>]*>");
    private static final Pattern ABSOLUTE_URL =
            Pattern.compile("https?://[^\\s\"'<>\\\\\\]]+");
    private static final String[] IMG_ATTRS = {"data-src", "data-original", "data-lazy-src", "src"};

    private ComicPages() {
    }

    /** 图片列表 → 缓存文本（每行一个 URL，空项剔除）。 */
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

    /** 缓存文本 → 图片列表（逐行拆分，剔空行，保序去重）。 */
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

    /**
     * 从正文规则产出的字符串里提取图片 URL 列表（相对地址按 baseUrl 解析）。
     * 提取顺序与页面出现顺序一致，保序去重。
     */
    public static List<String> extractUrlsFromText(String text, String baseUrl) {
        List<String> out = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) {
            return out;
        }
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("<img")) {
            Matcher m = IMG_TAG.matcher(text);
            while (m.find()) {
                String url = imgUrlFromTag(m.group());
                if (url != null && !url.isEmpty()) {
                    String abs = resolveUrl(baseUrl, url);
                    if (!abs.isEmpty() && !isBareOrigin(abs) && seen.add(abs)) {
                        out.add(abs);
                    }
                }
            }
            // v2.2.9：文本已呈 <img> 形态时以标签提取为准——即使全被
            // 裸域名过滤滤空也不再下钻绝对地址扫描，否则会把 img
            // 选项 JSON 里的 Referer 地址误收成「图片」（实证：吉站
            // 410 响应经 <js> 拼出的伪图标签，Referer 是目录接口
            // 地址，被误收后阅读页会拿接口地址当图加载）。
            return out;
        }
        // JSON/纯文本形态：直接抓全部绝对 URL（漫画接口的常见返回）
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
        // 逐行相对地址形态：整行须像图片路径（含 / 或图片扩展名），
        // 避免把普通文字行误当相对 URL 拼进清单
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

    private static final Pattern IMAGE_EXT =
            Pattern.compile("(?i)\\.(jpg|jpeg|png|gif|webp|bmp|avif)(\\?|$)");

    /** 逐行形态的似然判定：含路径分隔符或图片扩展名才当图片地址。 */
    static boolean looksLikeImagePath(String s) {
        return s.contains("/") || IMAGE_EXT.matcher(s).find();
    }

    /** 从单个 img 标签里按懒加载优先顺序取图片地址（data-src > data-original > src）。 */
    static String imgUrlFromTag(String tag) {
        if (tag == null) {
            return null;
        }
        for (String attr : IMG_ATTRS) {
            String v = attrValue(tag, attr, '"');
            if (v != null) {
                return v;
            }
            v = attrValue(tag, attr, '\'');
            if (v != null) {
                return v;
            }
        }
        return null;
    }

    /**
     * 取属性值（v2.2.9）：Legado 漫画源的 {@code <js>} 常把带选项后缀的
     * 地址直接拼进 {@code <img src="地址,{"headers":{...}}">}——选项
     * JSON 里的引号与属性引号同形，普通 {@code [^"]+} 正则会在第一个
     * 内层引号处把地址截断成 {@code 地址,{（实证：吉站漫画）。故手动
     * 扫描：值里出现 {@code ,{} 选项时按大括号配平取到选项结束，
     * 其余情况仍取到同形引号为止。
     */
    private static String attrValue(String tag, String attr, char quote) {
        Matcher m = Pattern.compile("(?i)" + attr + "\\s*=\\s*" + quote).matcher(tag);
        if (!m.find()) {
            return null;
        }
        int start = m.end();
        int optIdx = tag.indexOf(",{", start);
        int endQuote = tag.indexOf(quote, start);
        if (optIdx >= 0 && (endQuote < 0 || optIdx < endQuote)) {
            // 选项 JSON 配平扫描：取到与 ,{ 对应的 } 为止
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
            return null; // 选项未配平：宁缺勿滥，不返回截断地址
        }
        if (endQuote < 0) {
            return null;
        }
        String v = tag.substring(start, endQuote).trim();
        return v.isEmpty() ? null : v;
    }

    /**
     * 是否「裸域名」地址（v2.2.9）：scheme 之后无任何路径分隔符、或
     * 只有根斜杠。章节图片地址必有真实路径；裸域名多是规则在空
     * 结果上被 {@code <js>} 拼出的伪图（如前缀为空时拼出的 CDN
     * 域名本身），放行只会得到一张永远加载失败的假图片占位。
     */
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
            return false; // 相对地址不按此判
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

    /**
     * 相对地址解析（纯实现，覆盖漫画站常见形态：绝对、协议相对 //、
     * 根相对 /、路径相对）。rel 可带 Legado 的 {@code ,{选项JSON}} 后缀，
     * 只解析逗号前 URL 部分、后缀原样拼回（图片加载器在请求时再解析选项）。
     */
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
        // 路径相对：取 base 所在目录拼接
        int lastSlash = b.lastIndexOf('/');
        int authStart = b.indexOf("://");
        if (lastSlash <= (authStart < 0 ? -1 : authStart + 2)) {
            return b + "/" + r + suffix;
        }
        return b.substring(0, lastSlash + 1) + r + suffix;
    }

    /** 正文图片校验结果（v2.3.15，A2）：保留项与两类剔除计数。 */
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

    /**
     * 已知占位图文件名（小写，v2.3.15）：漫画站「图片加载中/暂无图片」
     * 的通用占位资源。只按路径末段文件名精确匹配，不做子串猜测，
     * 避免误杀真实章节图（真实图名多为数字/哈希串）。
     */
    private static final java.util.Set<String> PLACEHOLDER_BASENAMES =
            new java.util.HashSet<>(java.util.Arrays.asList(
                    "load.gif", "loading.gif", "loading.png", "loading.jpg",
                    "placeholder.gif", "placeholder.png", "placeholder.jpg",
                    "blank.gif", "blank.png",
                    "nopic.gif", "nopic.png", "nopic.jpg",
                    "noimage.gif", "noimage.png", "no_image.png",
                    "picloading.gif", "imgloading.gif"));

    /**
     * 漫画正文结果校验（v2.3.15，A2，纯函数）：剔除两类「不是这一章
     * 的图片」的结果——① .htm/.html 结尾的分页页 URL（大魔兔正文
     * 规则取到的是分页导航页地址，旧行为整章 20 条全是 .htm 还报
     * 成功）；② 已知占位图（永远漫画正文只有一张 load.gif）。
     * 校验只看 URL 形态（剥掉 {@code ,{选项}} 后缀与查询串后判路径），
     * 不发请求、不看内容；data: 内嵌图与无法判定的一律保留——宁可
     * 漏检不可误杀真实图片。判罚（全剔除=整章失败）在调用方。
     */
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
                // v2.3.19 审查 M18：javascript:/file: 等非 http(s) 项不是图片，
                // 整章只有这类项不能算有图成功（file 本地图除外，本地漫画用）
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

    /**
     * 给图片 URL 补上请求头选项后缀（Legado 的 {@code ,{选项JSON}} 形态），
     * 供图片加载器抓取时透传——漫画图片 CDN（如 dm5 系 cdndm5）普遍校验
     * Referer：无 Referer 直接回 403 空体，真机表现为每页「加载失败」；
     * 书源 header（UA/Cookie 等）同理只在页面抓取时带、图片请求不带也会
     * 被部分站点拦。此前提取出的图片 URL 多为裸地址，两样都不带。
     *
     * <p>合并口径：URL 自带选项的 headers 优先（规则作者意图），书源
     * header 次之；Referer 两处都没有时才用 {@code referer} 参数——即图片
     * 所在章节页地址（浏览器语义下图片请求应带的来源页；注意不能用详情
     * 页：cdndm5 实测详情页 Referer 同样 403，章节页与站点根才放行）。
     * data:/file:// 本地/内嵌图不处理；无任何可加 header 时原样返回。</p>
     */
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
                // Authorization 不拼进图片 URL 落盘（审查 M18：凭据 at-rest
                // 且发往任意图片 CDN）；Cookie/UA/Referer 为防盗链必需保留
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

    /** header 名大小写不敏感存在性判定（HTTP 头名不区分大小写）。 */
    private static boolean hasHeader(Map<String, String> headers, String name) {
        for (String k : headers.keySet()) {
            if (k != null && k.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    /** JSON 字符串转义（只处理拼选项 JSON 需要的字符）。 */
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
