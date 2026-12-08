package com.taotao.reading.source;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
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
                    if (!abs.isEmpty() && seen.add(abs)) {
                        out.add(abs);
                    }
                }
            }
            if (!out.isEmpty()) {
                return out;
            }
        }
        // JSON/纯文本形态：直接抓全部绝对 URL（漫画接口的常见返回）
        Matcher um = ABSOLUTE_URL.matcher(text);
        while (um.find()) {
            String u = um.group();
            if (seen.add(u)) {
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
            Pattern p = Pattern.compile("(?i)" + attr + "\\s*=\\s*\"([^\"]+)\"");
            Matcher m = p.matcher(tag);
            if (m.find()) {
                return m.group(1).trim();
            }
            Pattern p2 = Pattern.compile("(?i)" + attr + "\\s*=\\s*'([^']+)'");
            Matcher m2 = p2.matcher(tag);
            if (m2.find()) {
                return m2.group(1).trim();
            }
        }
        return null;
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
