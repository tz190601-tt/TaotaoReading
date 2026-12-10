package com.taotao.reading.data;

import android.content.Context;
import android.net.Uri;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.parser.Parser;

import com.taotao.reading.util.IoFiles;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 本地 EPUB 导入：解析容器（container.xml → OPF → manifest/spine/NCX）→
 * 章节 XHTML 转纯文本 → 按 spine 顺序拼成单个 UTF-8 文本文件（与 TXT 导入
 * 完全一致的字符偏移章节模型）→ 封面落盘 → 写入数据库。
 * 任何一步失败都会清理已插入的书行与已写文件后抛异常。
 *
 * <p>{@link #parse(byte[])} 为纯 JVM 核心：只依赖 JDK（java.util.zip）与
 * jsoup，不引用任何 android.* 类型，可独立做 JVM 自测（见 EpubImporterTest）。
 * XHTML 转纯文本在本类内自带一份与 SourceEngine.htmlToText 等价的实现
 * （块级标签集合与算法一致），避免 data 包对 source 包的跨包耦合。</p>
 *
 * <p>本类做大量 IO，请在后台线程调用。</p>
 */
public final class EpubImporter {

    /** 原始文件大小上限 50MB（与 TxtImporter 一致，须与应用堆匹配）。 */
    private static final long MAX_BYTES = 50L * 1024 * 1024;

    /**
     * 解包累计上限：按全书解压字节总量封顶（不是单条目），防高压缩比 ZIP 炸弹；
     * 条目数同样设上限，防条目 Map 本身膨胀。
     */
    private static final long MAX_UNPACKED_TOTAL = 100L * 1024 * 1024;
    private static final int MAX_ENTRIES = 5000;
    /** v2.3.19 审查 H3：spine 重复引用同一章节可绕过解包上限放大内存。 */
    private static final int MAX_SPINE_ITEMS = 10000;
    private static final long MAX_CHAPTER_TEXT_CHARS = 64L * 1024 * 1024;

    /** 块级标签集合：转纯文本时在其前后产生换行（与 SourceEngine 一致）。 */
    private static final Set<String> BLOCK_TAGS = new HashSet<>(Arrays.asList(
            "p", "div", "li", "tr", "h1", "h2", "h3", "h4", "h5", "h6",
            "blockquote", "section", "article", "header", "footer", "pre",
            "table", "ul", "ol", "dl", "dd", "dt", "figure", "figcaption",
            "main", "nav", "aside", "fieldset", "form", "hr", "td", "th"));

    private EpubImporter() {
    }

    // ==================================================================
    // 纯 JVM 解析核心
    // ==================================================================

    /** 一章的解析结果：标题 + 纯文本正文。 */
    public static class ChapterText {
        public String title;
        public String text;

        public ChapterText() {
        }

        public ChapterText(String title, String text) {
            this.title = title;
            this.text = text;
        }
    }

    /** 整本 EPUB 的解析结果。 */
    public static class ParsedBook {
        public String title;
        public String author;
        /** 封面图片原始字节，无封面时为 null。 */
        public byte[] coverBytes;
        /** 封面扩展名（不含点，如 "jpg"/"png"），无封面时为 null。 */
        public String coverExt;
        public List<ChapterText> chapters = new ArrayList<ChapterText>();
    }

    /** manifest 条目。 */
    private static class ManifestItem {
        String id;
        String href;
        String mediaType;
        String properties;
        /** href 相对 OPF 目录解析后的包内绝对路径。 */
        String path;
    }

    /**
     * 解析 EPUB 字节为结构化结果。
     *
     * @throws Exception 非 ZIP、缺 container/OPF、spine 为空、疑似加密等
     *                   情况下抛带明确中文原因的异常
     */
    public static ParsedBook parse(byte[] epubBytes) throws Exception {
        if (epubBytes == null || epubBytes.length == 0) {
            throw new Exception("EPUB 文件损坏：文件为空");
        }

        // 1) 读全部 zip 条目到内存 map
        Map<String, byte[]> entries = readZipEntries(epubBytes);

        // 疑似加密（DRM）：EPUB 规范约定加密信息放在 META-INF/encryption.xml
        if (entries.containsKey("META-INF/encryption.xml")) {
            throw new Exception("EPUB 已加密（DRM），无法导入");
        }

        // 2) container.xml 找 OPF 路径
        byte[] containerBytes = entries.get("META-INF/container.xml");
        if (containerBytes == null) {
            throw new Exception("EPUB 文件损坏：找不到 container.xml");
        }
        String opfPath = findOpfPath(containerBytes);
        if (opfPath == null || opfPath.isEmpty()) {
            throw new Exception("EPUB 文件损坏：container.xml 中没有 rootfile");
        }
        // container 给出的路径也要归一化（./ 前缀、百分号编码、多余斜杠），
        // 与 manifest href 的处理一致，否则合法 EPUB 会误报找不到 OPF
        opfPath = resolvePath("", opfPath);
        byte[] opfBytes = entries.get(opfPath);
        if (opfBytes == null) {
            throw new Exception("EPUB 文件损坏：找不到内容清单（OPF）文件 " + opfPath);
        }
        String opfDir = parentDir(opfPath);

        // 3) 解析 OPF：元数据 + manifest + spine
        Document opf = Jsoup.parse(new ByteArrayInputStream(opfBytes),
                StandardCharsets.UTF_8.name(), "", Parser.xmlParser());
        ParsedBook result = new ParsedBook();
        result.title = firstTagText(opf, "dc:title", "title");
        result.author = firstTagText(opf, "dc:creator", "creator");

        Map<String, ManifestItem> manifest = new LinkedHashMap<String, ManifestItem>();
        for (Element item : opf.getElementsByTag("item")) {
            ManifestItem mi = new ManifestItem();
            mi.id = item.attr("id");
            mi.href = item.attr("href");
            mi.mediaType = item.attr("media-type");
            mi.properties = item.attr("properties");
            if (mi.id == null || mi.id.isEmpty() || mi.href == null || mi.href.isEmpty()) {
                continue;
            }
            mi.path = resolvePath(opfDir, stripFragment(mi.href));
            manifest.put(mi.id, mi);
        }

        List<String> spineIds = new ArrayList<String>();
        String spineTocId = null;
        Element spineEl = firstByTag(opf, "spine");
        if (spineEl != null) {
            spineTocId = spineEl.attr("toc");
            for (Element itemref : spineEl.getElementsByTag("itemref")) {
                if ("no".equalsIgnoreCase(itemref.attr("linear"))) {
                    continue;
                }
                String idref = itemref.attr("idref");
                if (idref != null && !idref.isEmpty()) {
                    spineIds.add(idref);
                }
            }
        }
        if (spineIds.isEmpty()) {
            throw new Exception("EPUB 文件损坏：目录（spine）为空");
        }
        if (spineIds.size() > MAX_SPINE_ITEMS) {
            throw new Exception("EPUB 章节过多，超过 " + MAX_SPINE_ITEMS + " 章上限");
        }

        // 4) 章节标题映射：NCX（EPUB2）优先，其次 EPUB3 nav 文档
        Map<String, String> tocTitles = loadNcxTitles(entries, manifest, spineTocId, opfDir);
        if (tocTitles.isEmpty()) {
            tocTitles = loadNavTitles(entries, manifest);
        }

        // 5) 封面
        fillCover(result, entries, manifest, opf);

        // 6) 按 spine 顺序逐章转纯文本（总文本量封顶，防重复引用放大）
        int chapterNo = 0;
        long totalTextChars = 0;
        for (String idref : spineIds) {
            ManifestItem mi = manifest.get(idref);
            if (mi == null || !isHtmlType(mi.mediaType)) {
                continue;
            }
            byte[] xhtml = entries.get(mi.path);
            if (xhtml == null) {
                continue;
            }
            chapterNo++;
            Document doc = Jsoup.parse(new ByteArrayInputStream(xhtml), null, "");
            Element body = doc.body() != null ? doc.body() : doc;
            String text = htmlToText(body);
            String title = tocTitles.get(mi.path);
            if (title == null || title.trim().isEmpty()) {
                title = doc.title();
            }
            if (title == null || title.trim().isEmpty()) {
                Element h = doc.selectFirst("h1, h2");
                title = h == null ? null : h.text();
            }
            if (title == null || title.trim().isEmpty()) {
                title = "第" + chapterNo + "章";
            }
            totalTextChars += text == null ? 0 : text.length();
            if (totalTextChars > MAX_CHAPTER_TEXT_CHARS) {
                throw new Exception("EPUB 正文过大，超过上限");
            }
            result.chapters.add(new ChapterText(title.trim(),
                    text == null ? "" : text));
        }
        if (result.chapters.isEmpty()) {
            throw new Exception("EPUB 文件损坏：spine 中没有可读的章节内容");
        }
        return result;
    }

    /** 读取全部 zip 条目；不是合法 zip 时抛中文异常。 */
    private static Map<String, byte[]> readZipEntries(byte[] bytes) throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<String, byte[]>();
        ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(bytes));
        try {
            byte[] buf = new byte[64 * 1024];
            ZipEntry entry;
            long unpackedTotal = 0;
            int rawEntries = 0;
            while ((entry = zin.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                // 按原始条目计数：重复同名零长条目不增长 entries.size()，
                // 只看 size 会被海量重复条目拖住空转（审查 H3）
                if (++rawEntries > MAX_ENTRIES || entries.size() >= MAX_ENTRIES) {
                    throw new Exception("EPUB 文件条目过多，超过 " + MAX_ENTRIES + " 条上限");
                }
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                int n;
                while ((n = zin.read(buf)) != -1) {
                    unpackedTotal += n;
                    if (unpackedTotal > MAX_UNPACKED_TOTAL) {
                        throw new Exception("EPUB 解包后内容过大，超过 100MB 上限");
                    }
                    baos.write(buf, 0, n);
                }
                entries.put(entry.getName(), baos.toByteArray());
            }
        } catch (Exception e) {
            if (e.getMessage() != null && e.getMessage().contains("EPUB")) {
                throw e;
            }
            throw new Exception("EPUB 文件损坏：不是有效的 ZIP/EPUB 文件（"
                    + (e.getMessage() == null ? "读取失败" : e.getMessage()) + "）");
        } finally {
            try {
                zin.close();
            } catch (Exception ignored) {
                // 忽略
            }
        }
        if (entries.isEmpty()) {
            throw new Exception("EPUB 文件损坏：不是有效的 ZIP/EPUB 文件（无任何条目）");
        }
        return entries;
    }

    /** 从 container.xml 中取第一个 rootfile 的 full-path。 */
    private static String findOpfPath(byte[] containerBytes) {
        try {
            Document doc = Jsoup.parse(new ByteArrayInputStream(containerBytes),
                    StandardCharsets.UTF_8.name(), "", Parser.xmlParser());
            Element rootfile = firstByTag(doc, "rootfile");
            if (rootfile != null) {
                String path = rootfile.attr("full-path");
                if (path != null && !path.isEmpty()) {
                    return path;
                }
            }
        } catch (Exception ignored) {
            // 解析失败按缺失处理，由调用方抛中文异常
        }
        return null;
    }

    /** NCX 目录：navMap 中 navLabel 文本按 content src（解析后的包内路径）建映射。 */
    private static Map<String, String> loadNcxTitles(Map<String, byte[]> entries,
                                                       Map<String, ManifestItem> manifest,
                                                       String spineTocId, String opfDir) {
        Map<String, String> titles = new HashMap<String, String>();
        ManifestItem ncxItem = null;
        if (spineTocId != null && !spineTocId.isEmpty()) {
            ncxItem = manifest.get(spineTocId);
        }
        if (ncxItem == null) {
            for (ManifestItem mi : manifest.values()) {
                if ("application/x-dtbncx+xml".equalsIgnoreCase(
                        mi.mediaType == null ? "" : mi.mediaType.trim())) {
                    ncxItem = mi;
                    break;
                }
            }
        }
        if (ncxItem == null) {
            return titles;
        }
        byte[] ncxBytes = entries.get(ncxItem.path);
        if (ncxBytes == null) {
            return titles;
        }
        try {
            Document ncx = Jsoup.parse(new ByteArrayInputStream(ncxBytes),
                    StandardCharsets.UTF_8.name(), "", Parser.xmlParser());
            String ncxDir = parentDir(ncxItem.path);
            for (Element navPoint : ncx.getElementsByTag("navPoint")) {
                String label = null;
                String src = null;
                for (Element child : navPoint.children()) {
                    if ("navLabel".equals(child.tagName())) {
                        label = child.text();
                    } else if ("content".equals(child.tagName())) {
                        src = child.attr("src");
                    }
                }
                if (label != null && !label.trim().isEmpty()
                        && src != null && !src.isEmpty()) {
                    String path = resolvePath(ncxDir, stripFragment(src));
                    if (!titles.containsKey(path)) {
                        titles.put(path, label.trim());
                    }
                }
            }
        } catch (Exception ignored) {
            // NCX 损坏时返回已收集部分，标题回退链兜底
        }
        return titles;
    }

    /** EPUB3 nav 文档：properties 含 nav 的条目，取其目录链接文本建映射。 */
    private static Map<String, String> loadNavTitles(Map<String, byte[]> entries,
                                                       Map<String, ManifestItem> manifest) {
        Map<String, String> titles = new HashMap<String, String>();
        ManifestItem navItem = null;
        for (ManifestItem mi : manifest.values()) {
            if (mi.properties != null && hasToken(mi.properties, "nav")) {
                navItem = mi;
                break;
            }
        }
        if (navItem == null) {
            return titles;
        }
        byte[] navBytes = entries.get(navItem.path);
        if (navBytes == null) {
            return titles;
        }
        try {
            Document nav = Jsoup.parse(new ByteArrayInputStream(navBytes), null, "");
            String navDir = parentDir(navItem.path);
            for (Element a : nav.select("a[href]")) {
                String href = a.attr("href");
                String text = a.text();
                if (href == null || href.isEmpty() || text == null || text.trim().isEmpty()) {
                    continue;
                }
                String path = resolvePath(navDir, stripFragment(href));
                if (!titles.containsKey(path)) {
                    titles.put(path, text.trim());
                }
            }
        } catch (Exception ignored) {
            // nav 损坏时返回空映射，走标题回退链
        }
        return titles;
    }

    /** 封面：先 manifest properties 含 cover-image，再 OPF meta name="cover"。 */
    private static void fillCover(ParsedBook result, Map<String, byte[]> entries,
                                  Map<String, ManifestItem> manifest, Document opf) {
        ManifestItem coverItem = null;
        for (ManifestItem mi : manifest.values()) {
            if (mi.properties != null && hasToken(mi.properties, "cover-image")) {
                coverItem = mi;
                break;
            }
        }
        if (coverItem == null) {
            for (Element meta : opf.getElementsByTag("meta")) {
                if ("cover".equals(meta.attr("name"))) {
                    String coverId = meta.attr("content");
                    if (coverId != null && !coverId.isEmpty()) {
                        coverItem = manifest.get(coverId);
                    }
                    break;
                }
            }
        }
        if (coverItem == null) {
            return;
        }
        byte[] bytes = entries.get(coverItem.path);
        if (bytes == null || bytes.length == 0) {
            return;
        }
        result.coverBytes = bytes;
        result.coverExt = coverExtension(coverItem);
    }

    private static String coverExtension(ManifestItem mi) {
        String href = mi.href == null ? "" : stripFragment(mi.href);
        int dot = href.lastIndexOf('.');
        if (dot >= 0 && dot < href.length() - 1) {
            String ext = href.substring(dot + 1).toLowerCase(Locale.ROOT);
            if (ext.matches("[a-z0-9]{2,5}")) {
                return "jpeg".equals(ext) ? "jpg" : ext;
            }
        }
        String mt = mi.mediaType == null ? "" : mi.mediaType.toLowerCase(Locale.ROOT);
        if (mt.contains("png")) return "png";
        if (mt.contains("gif")) return "gif";
        if (mt.contains("webp")) return "webp";
        return "jpg";
    }

    private static boolean isHtmlType(String mediaType) {
        if (mediaType == null) {
            return false;
        }
        String mt = mediaType.trim().toLowerCase(Locale.ROOT);
        return mt.equals("application/xhtml+xml") || mt.equals("text/html");
    }

    private static boolean hasToken(String properties, String token) {
        for (String t : properties.trim().split("\\s+")) {
            if (token.equals(t)) {
                return true;
            }
        }
        return false;
    }

    private static Element firstByTag(Document doc, String tag) {
        for (Element el : doc.getElementsByTag(tag)) {
            return el;
        }
        return null;
    }

    /** 按候选标签名顺序取第一个非空文本（兼容 dc: 前缀与无前缀写法）。 */
    private static String firstTagText(Document doc, String... tags) {
        for (String tag : tags) {
            for (Element el : doc.getElementsByTag(tag)) {
                String t = el.text();
                if (t != null && !t.trim().isEmpty()) {
                    return t.trim();
                }
            }
        }
        return null;
    }

    private static String parentDir(String path) {
        int slash = path == null ? -1 : path.lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash + 1);
    }

    private static String stripFragment(String href) {
        int hash = href.indexOf('#');
        return hash < 0 ? href : href.substring(0, hash);
    }

    /**
     * 把 href 相对 baseDir（以 '/' 结尾或为空）解析为包内路径：
     * 百分号解码、处理 '.' 与 '..' 段、去掉首部 '/'。
     */
    private static String resolvePath(String baseDir, String href) {
        String h = href == null ? "" : href.trim();
        try {
            h = URLDecoder.decode(h, StandardCharsets.UTF_8.name());
        } catch (UnsupportedEncodingException ignored) {
            // UTF-8 必然可用
        } catch (Exception ignored) {
            // 非法百分号编码时用原文
        }
        String combined = h.startsWith("/") ? h.substring(1)
                : (baseDir == null ? "" : baseDir) + h;
        List<String> segs = new ArrayList<String>();
        for (String seg : combined.split("/")) {
            if (seg.isEmpty() || ".".equals(seg)) {
                continue;
            }
            if ("..".equals(seg)) {
                if (!segs.isEmpty()) {
                    segs.remove(segs.size() - 1);
                }
                continue;
            }
            segs.add(seg);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < segs.size(); i++) {
            if (i > 0) {
                sb.append('/');
            }
            sb.append(segs.get(i));
        }
        return sb.toString();
    }

    /**
     * 元素转纯文本（与 SourceEngine.htmlToText 等价实现）：递归遍历子 Node，
     * 块级标签与 br 产生换行，跳过 script/style；最后逐行 trim、
     * 压缩 3+ 连续空行为至多 1 个空行、段首不加缩进。
     */
    private static String htmlToText(Element el) {
        if (el == null) {
            return "";
        }
        StringBuilder raw = new StringBuilder();
        walkNode(el, raw);
        String[] lines = raw.toString().split("\n", -1);
        StringBuilder out = new StringBuilder();
        boolean prevEmpty = true; // 跳过开头空行
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty()) {
                if (!prevEmpty) {
                    out.append('\n');
                    prevEmpty = true;
                }
            } else {
                if (out.length() > 0 && !prevEmpty) {
                    out.append('\n');
                } else if (out.length() > 0 && prevEmpty && out.charAt(out.length() - 1) != '\n') {
                    out.append('\n');
                }
                out.append(t);
                prevEmpty = false;
            }
        }
        return out.toString().trim();
    }

    /** DOM 遍历深度上限：恶意 EPUB 用上万层嵌套标签可把递归打成栈溢出，超深即截断。 */
    private static final int MAX_DOM_DEPTH = 256;

    private static void walkNode(Node node, StringBuilder sb) {
        walkNode(node, sb, 0);
    }

    private static void walkNode(Node node, StringBuilder sb, int depth) {
        if (depth > MAX_DOM_DEPTH) {
            return;
        }
        if (node instanceof TextNode) {
            sb.append(((TextNode) node).getWholeText());
            return;
        }
        if (node instanceof Element) {
            Element el = (Element) node;
            String tag = el.tagName().toLowerCase(Locale.ROOT);
            if (tag.equals("script") || tag.equals("style")) {
                return;
            }
            if (tag.equals("br")) {
                sb.append('\n');
                return;
            }
            boolean block = BLOCK_TAGS.contains(tag);
            if (block) {
                sb.append('\n');
            }
            for (Node child : el.childNodes()) {
                walkNode(child, sb, depth + 1);
            }
            if (block) {
                sb.append('\n');
            }
        }
    }

    // ==================================================================
    // Android 导入入口（仿 TxtImporter 结构）
    // ==================================================================

    /**
     * 导入一个 EPUB 文件 Uri。
     *
     * @param displayName 文件显示名（含扩展名），OPF 无书名时书名取去扩展名后的部分
     * @return 导入完成的 Book（已回填 id、localPath、coverUrl、totalChapters 等）
     */
    public static Book importUri(Context ctx, Uri uri, String displayName) throws Exception {
        Context app = ctx.getApplicationContext();

        // 1) 读取全部字节（带大小上限）
        byte[] bytes = IoFiles.readAllBytes(app, uri, MAX_BYTES);

        // 2) 纯 JVM 解析（失败在此抛出，尚未落库无需回滚）
        ParsedBook parsed = parse(bytes);

        // 3) 先插入占位书拿到 id
        BookDao dao = new BookDao(app);
        Book book = new Book();
        book.name = parsed.title != null && !parsed.title.trim().isEmpty()
                ? parsed.title.trim() : stripExtension(displayName);
        book.author = parsed.author;
        book.type = 0;
        book.charset = "UTF-8";
        long now = System.currentTimeMillis();
        book.addTime = now;
        book.lastReadTime = now;
        long id = dao.insert(book);
        if (id <= 0) {
            throw new Exception("插入书籍记录失败");
        }
        book.id = id;

        File outFile = null;
        File coverFile = null;
        try {
            // 4) 章节正文按 spine 顺序拼成单个 UTF-8 文本，章节间以 "\n\n" 分隔，
            //    记录每章字符偏移（与 TxtImporter 的 Chapter 偏移模型一致）
            StringBuilder full = new StringBuilder();
            List<Chapter> chapters = new ArrayList<Chapter>();
            for (int i = 0; i < parsed.chapters.size(); i++) {
                ChapterText ct = parsed.chapters.get(i);
                String text = ct.text == null ? ""
                        : ct.text.replace("\r\n", "\n").replace("\r", "\n");
                Chapter ch = new Chapter();
                ch.bookId = id;
                ch.index = i;
                ch.title = ct.title;
                ch.url = null;
                ch.startOffset = full.length();
                full.append(text);
                ch.endOffset = full.length();
                chapters.add(ch);
                if (i < parsed.chapters.size() - 1) {
                    full.append("\n\n");
                }
            }
            String text = full.toString();

            File dir = new File(app.getFilesDir(), "books");
            if (!dir.exists() && !dir.mkdirs()) {
                throw new Exception("无法创建书籍目录: " + dir);
            }
            outFile = new File(dir, "book_" + id + ".txt");
            FileOutputStream fos = new FileOutputStream(outFile);
            try {
                fos.write(text.getBytes(StandardCharsets.UTF_8));
                fos.flush();
            } finally {
                fos.close();
            }

            // 5) 封面落盘 files/covers/book_<id>.<ext>，coverUrl 指向本地文件
            if (parsed.coverBytes != null && parsed.coverBytes.length > 0) {
                File coverDir = new File(app.getFilesDir(), "covers");
                if (!coverDir.exists() && !coverDir.mkdirs()) {
                    throw new Exception("无法创建封面目录: " + coverDir);
                }
                String ext = parsed.coverExt == null || parsed.coverExt.isEmpty()
                        ? "jpg" : parsed.coverExt;
                coverFile = new File(coverDir, "book_" + id + "." + ext);
                FileOutputStream cfos = new FileOutputStream(coverFile);
                try {
                    cfos.write(parsed.coverBytes);
                    cfos.flush();
                } finally {
                    cfos.close();
                }
                book.coverUrl = "file://" + coverFile.getAbsolutePath();
            }

            // 6) 保存章节并回填书籍信息（v2.0.1：检查落库成败，失败走回滚）
            if (!dao.saveChapters(id, chapters)) {
                throw new Exception("保存章节失败");
            }
            book.localPath = outFile.getAbsolutePath();
            book.totalChapters = chapters.size();
            if (!chapters.isEmpty()) {
                book.lastChapterTitle = chapters.get(0).title;
            }
            book.addTime = now;
            book.lastReadTime = System.currentTimeMillis();
            if (!dao.update(book)) {
                throw new Exception("回填书籍信息失败");
            }
            return book;
        } catch (Throwable e) {
            // 回滚：删章节与书行、删已写文件（正文 + 封面）；Error（如 OOM）也回滚
            if (e instanceof Error) {
                try { dao.delete(id); } catch (Throwable ignored) {}
                if (outFile != null) outFile.delete();
                if (coverFile != null) coverFile.delete();
                throw (Error) e;
            }
            try {
                dao.delete(id);
            } catch (Exception ignored) {
                // 回滚失败也继续抛原异常
            }
            if (outFile != null && outFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                outFile.delete();
            }
            if (coverFile != null && coverFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                coverFile.delete();
            }
            throw (Exception) e;
        }
    }

    // ------------------------------------------------------------------ 内部


    /** 去掉文件名扩展名（最后一个 '.' 之后的部分）；无扩展名或为空时给默认名。 */
    private static String stripExtension(String displayName) {
        if (displayName == null || displayName.trim().length() == 0) {
            return "未命名书籍";
        }
        String name = displayName.trim();
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        return name.length() == 0 ? "未命名书籍" : name;
    }
}
