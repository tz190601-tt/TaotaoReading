package com.taotao.wanxiang.data;

import android.content.Context;
import android.net.Uri;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.parser.Parser;

import com.taotao.wanxiang.util.IoFiles;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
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

public final class EpubImporter {

    private static final long MAX_BYTES = 50L * 1024 * 1024;

    private static final long MAX_UNPACKED_TOTAL = 100L * 1024 * 1024;
    private static final int MAX_ENTRIES = 5000;

    private static final int MAX_SPINE_ITEMS = 10000;
    private static final long MAX_CHAPTER_TEXT_CHARS = 64L * 1024 * 1024;
    private static final int MAX_CHAPTER_XHTML_BYTES = 16 * 1024 * 1024;

    static long unpackedBudget(long maxMemory) {
        return Math.max(4L * 1024 * 1024,
                Math.min(MAX_UNPACKED_TOTAL, maxMemory / 3));
    }

    static long textCharsBudget(long maxMemory) {
        return Math.max(1024L * 1024,
                Math.min(MAX_CHAPTER_TEXT_CHARS, maxMemory / 8));
    }

    static int domNodeBudget(long maxMemory) {
        long v = maxMemory / 2048;
        if (v < 10000) {
            return 10000;
        }
        return v > 400000 ? 400000 : (int) v;
    }

    private static final Set<String> BLOCK_TAGS = new HashSet<>(Arrays.asList(
            "p", "div", "li", "tr", "h1", "h2", "h3", "h4", "h5", "h6",
            "blockquote", "section", "article", "header", "footer", "pre",
            "table", "ul", "ol", "dl", "dd", "dt", "figure", "figcaption",
            "main", "nav", "aside", "fieldset", "form", "hr", "td", "th"));

    private EpubImporter() {
    }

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

    public static class ParsedBook {
        public String title;
        public String author;

        public byte[] coverBytes;

        public String coverExt;
        public List<ChapterText> chapters = new ArrayList<ChapterText>();
    }

    private static class ManifestItem {
        String id;
        String href;
        String mediaType;
        String properties;

        String path;
    }

    public static ParsedBook parse(byte[] epubBytes) throws Exception {
        return parse(epubBytes, Runtime.getRuntime().maxMemory());
    }

    static ParsedBook parse(byte[] epubBytes, long maxMemory) throws Exception {
        if (epubBytes == null || epubBytes.length == 0) {
            throw new Exception("EPUB 文件损坏：文件为空");
        }

        Map<String, byte[]> entries = readZipEntries(epubBytes, unpackedBudget(maxMemory));

        if (entries.containsKey("META-INF/encryption.xml")) {
            throw new Exception("EPUB 已加密（DRM），无法导入");
        }

        byte[] containerBytes = entries.get("META-INF/container.xml");
        if (containerBytes == null) {
            throw new Exception("EPUB 文件损坏：找不到 container.xml");
        }
        String opfPath = findOpfPath(containerBytes);
        if (opfPath == null || opfPath.isEmpty()) {
            throw new Exception("EPUB 文件损坏：container.xml 中没有 rootfile");
        }

        opfPath = resolvePath("", opfPath);
        byte[] opfBytes = entries.get(opfPath);
        if (opfBytes == null) {
            throw new Exception("EPUB 文件损坏：找不到内容清单（OPF）文件 " + opfPath);
        }
        String opfDir = parentDir(opfPath);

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

        Map<String, String> tocTitles = loadNcxTitles(entries, manifest, spineTocId, opfDir);
        if (tocTitles.isEmpty()) {
            tocTitles = loadNavTitles(entries, manifest);
        }

        fillCover(result, entries, manifest, opf);

        int chapterNo = 0;
        long totalTextChars = 0;
        for (String idref : spineIds) {
            ManifestItem mi = manifest.get(idref);
            if (mi == null || !isHtmlType(mi.mediaType)) {
                continue;
            }
            byte[] xhtml = entries.remove(mi.path);
            if (xhtml == null) {
                continue;
            }
            if (xhtml.length > MAX_CHAPTER_XHTML_BYTES) {
                throw new Exception("EPUB 单章内容过大，超过 16MB 上限");
            }
            chapterNo++;
            Document doc = Jsoup.parse(new ByteArrayInputStream(xhtml), null, "");
            Element body = doc.body() != null ? doc.body() : doc;
            String text;
            try {
                text = htmlToText(body, domNodeBudget(maxMemory));
            } catch (IllegalStateException e) {
                throw new Exception("EPUB 章节结构过于复杂，超过解析预算");
            }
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
            if (totalTextChars > textCharsBudget(maxMemory)) {
                throw new Exception("EPUB 正文过大，超过本机内存预算");
            }
            result.chapters.add(new ChapterText(title.trim(),
                    text == null ? "" : text));
        }
        if (result.chapters.isEmpty()) {
            throw new Exception("EPUB 文件损坏：spine 中没有可读的章节内容");
        }
        return result;
    }

    private static Map<String, byte[]> readZipEntries(byte[] bytes, long unpackedLimit)
            throws Exception {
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

                if (++rawEntries > MAX_ENTRIES || entries.size() >= MAX_ENTRIES) {
                    throw new Exception("EPUB 文件条目过多，超过 " + MAX_ENTRIES + " 条上限");
                }
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                int n;
                while ((n = zin.read(buf)) != -1) {
                    unpackedTotal += n;
                    if (unpackedTotal > unpackedLimit) {
                        throw new Exception("EPUB 解包后内容过大，超过本机内存预算");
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

            }
        }
        if (entries.isEmpty()) {
            throw new Exception("EPUB 文件损坏：不是有效的 ZIP/EPUB 文件（无任何条目）");
        }
        return entries;
    }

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

        }
        return null;
    }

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

        }
        return titles;
    }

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

        }
        return titles;
    }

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

    private static String resolvePath(String baseDir, String href) {
        String h = href == null ? "" : href.trim();
        h = decodePercentUtf8(h);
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

    private static String decodePercentUtf8(String s) {
        if (s == null || s.indexOf('%') < 0) {
            return s == null ? "" : s;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < s.length(); ) {
            char c = s.charAt(i);
            if (c == '%' && i + 2 < s.length()) {
                int hi = Character.digit(s.charAt(i + 1), 16);
                int lo = Character.digit(s.charAt(i + 2), 16);
                if (hi >= 0 && lo >= 0) {
                    out.write((hi << 4) | lo);
                    i += 3;
                    continue;
                }
            }
            int cp = s.codePointAt(i);
            byte[] utf8 = new String(Character.toChars(cp))
                    .getBytes(StandardCharsets.UTF_8);
            out.write(utf8, 0, utf8.length);
            i += Character.charCount(cp);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String htmlToText(Element el, int nodeBudget) {
        if (el == null) {
            return "";
        }
        StringBuilder raw = new StringBuilder();
        walkNode(el, raw, new int[]{0}, nodeBudget);
        String[] lines = raw.toString().split("\n", -1);
        StringBuilder out = new StringBuilder();
        boolean prevEmpty = true;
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

    private static final int MAX_DOM_DEPTH = 256;

    private static void walkNode(Node node, StringBuilder sb, int[] nodeCount,
                                 int nodeBudget) {
        walkNode(node, sb, 0, nodeCount, nodeBudget);
    }

    private static void walkNode(Node node, StringBuilder sb, int depth,
                                 int[] nodeCount, int nodeBudget) {
        if (++nodeCount[0] > nodeBudget) {
            throw new IllegalStateException("dom node budget exceeded");
        }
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
                walkNode(child, sb, depth + 1, nodeCount, nodeBudget);
            }
            if (block) {
                sb.append('\n');
            }
        }
    }

    public static Book importUri(Context ctx, Uri uri, String displayName) throws Exception {
        Context app = ctx.getApplicationContext();

        byte[] bytes = IoFiles.readAllBytes(app, uri, MAX_BYTES);

        ParsedBook parsed = parse(bytes);

        StringBuilder full = new StringBuilder();
        List<Chapter> chapters = new ArrayList<Chapter>();
        for (int i = 0; i < parsed.chapters.size(); i++) {
            ChapterText ct = parsed.chapters.get(i);
            String text = ct.text == null ? ""
                    : ct.text.replace("\r\n", "\n").replace("\r", "\n");
            Chapter ch = new Chapter();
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

        BookDao dao = new BookDao(app);
        Book book = new Book();
        book.name = parsed.title != null && !parsed.title.trim().isEmpty()
                ? parsed.title.trim() : stripExtension(displayName);
        book.author = parsed.author;
        book.type = 0;
        book.localKind = Book.LOCAL_KIND_EPUB;
        book.charset = "UTF-8";
        long now = System.currentTimeMillis();
        book.addTime = now;
        book.lastReadTime = now;
        book.totalChapters = chapters.size();
        if (!chapters.isEmpty()) {
            book.lastChapterTitle = chapters.get(0).title;
        }

        String token = ImportFiles.newToken();
        File outFile = new File(new File(app.getFilesDir(), "books"),
                "book_" + token + ".txt");
        book.localPath = outFile.getAbsolutePath();
        File coverFile = null;
        if (parsed.coverBytes != null && parsed.coverBytes.length > 0) {
            String ext = parsed.coverExt == null || parsed.coverExt.isEmpty()
                    ? "jpg" : parsed.coverExt;
            coverFile = new File(new File(app.getFilesDir(), "covers"),
                    "book_" + token + "." + ext);
            book.coverUrl = "file://" + coverFile.getAbsolutePath();
        }

        long id = -1;
        try {
            ImportFiles.writeTemp(outFile, text.getBytes(StandardCharsets.UTF_8));
            if (coverFile != null) {
                ImportFiles.writeTemp(coverFile, parsed.coverBytes);
            }
            id = dao.insertImported(book, chapters);
            if (id <= 0) {
                throw new Exception("插入书籍记录失败");
            }
            book.id = id;
            if (!ImportFiles.commit(outFile)) {
                throw new Exception("书籍文件落位失败");
            }
            if (coverFile != null && !ImportFiles.commit(coverFile)) {
                book.coverUrl = null;
                dao.update(book);
            }
            return book;
        } catch (Throwable e) {
            if (id > 0) {
                try {
                    dao.delete(id);
                } catch (Throwable ignored) {

                }
            }
            ImportFiles.discard(outFile);
            if (coverFile != null) {
                ImportFiles.discard(coverFile);
            }
            if (e instanceof Error) throw (Error) e;
            throw (Exception) e;
        }
    }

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
