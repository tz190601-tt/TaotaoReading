import com.taotao.reading.source.BookDetail;
import com.taotao.reading.source.BookSource;
import com.taotao.reading.source.SearchBook;
import com.taotao.reading.source.SourceEngine;
import com.taotao.reading.source.TocItem;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

/**
 * 离线四环驱动（审计/复核专用，不进 APK）：分类/搜索/目录/正文逐环打印计数与样本。
 * 用法: Driver <sources.json> <源名> <关键词> [章节序号]
 */
public final class Driver {
    public static void main(String[] args) throws Exception {
        String json = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8);
        String want = args[1];
        String keyword = unhex(args[2]);
        int chapterIdx = args.length > 3 ? Integer.parseInt(args[3]) : 0;
        List<BookSource> all = BookSource.parseArray(json);
        BookSource src = null;
        if (want.matches("\\d+")) {
            src = all.get(Integer.parseInt(want));
        } else {
            for (BookSource s : all) {
                if (s.bookSourceName.equals(want)) { src = s; break; }
            }
        }
        if (src == null) { System.out.println("SOURCE_NOT_FOUND " + want); return; }
        System.out.println("== " + src.bookSourceName + " (" + src.bookSourceUrl + ") type=" + src.bookSourceType);

        // 分类环
        SearchBook book = null;
        try {
            List<SourceEngine.ExploreKind> kinds = SourceEngine.exploreKinds(src);
            System.out.println("KINDS " + kinds.size());
            if (!kinds.isEmpty()) {
                System.out.println("KIND0 " + kinds.get(0).title + " -> " + kinds.get(0).url);
                try {
                    List<SearchBook> ex = SourceEngine.explore(src, kinds.get(0), 1);
                    System.out.println("EXPLORE0 " + ex.size());
                    if (!ex.isEmpty()) {
                        System.out.println("EXPLORE0_BOOK0 " + ex.get(0).name + " | " + ex.get(0).bookUrl);
                        book = ex.get(0);
                    }
                } catch (Throwable t) {
                    System.out.println("EXPLORE0_ERR " + brief(t));
                }
            }
        } catch (Throwable t) {
            System.out.println("KINDS_ERR " + brief(t));
        }

        // 搜索环
        try {
            List<SearchBook> rs = SourceEngine.search(src, keyword);
            System.out.println("SEARCH " + rs.size());
            if (!rs.isEmpty()) {
                System.out.println("SEARCH_BOOK0 " + rs.get(0).name + " | " + rs.get(0).bookUrl);
                book = rs.get(0);
            }
        } catch (Throwable t) {
            System.out.println("SEARCH_ERR " + brief(t));
        }

        if (book == null) { System.out.println("NO_BOOK_STOP"); return; }

        // 详情/目录环
        List<TocItem> toc = null;
        try {
            BookDetail d = SourceEngine.fetchDetail(src, book);
            System.out.println("DETAIL name=" + d.name + " tocUrl=" + d.tocUrl);
            String tocUrl = (d.tocUrl != null && !d.tocUrl.isEmpty()) ? d.tocUrl : book.bookUrl;
            toc = SourceEngine.fetchToc(src, book.bookUrl, tocUrl);
            System.out.println("TOC " + toc.size());
            if (!toc.isEmpty()) {
                System.out.println("TOC_FIRST " + toc.get(0).title + " | " + toc.get(0).url);
                System.out.println("TOC_LAST " + toc.get(toc.size() - 1).title + " | " + toc.get(toc.size() - 1).url);
            }
        } catch (Throwable t) {
            System.out.println("TOC_ERR " + brief(t));
        }
        if (toc == null || toc.isEmpty()) { System.out.println("NO_TOC_STOP"); return; }

        // 正文环
        try {
            TocItem ch = toc.get(Math.min(chapterIdx, toc.size() - 1));
            System.out.println("CHAPTER " + ch.title + " | " + ch.url);
            List<String> imgs = SourceEngine.fetchComicImages(src, book.bookUrl, ch.url);
            System.out.println("IMAGES " + imgs.size());
            if (!imgs.isEmpty()) System.out.println("IMG0 " + imgs.get(0));
        } catch (Throwable t) {
            System.out.println("IMAGES_ERR " + brief(t));
        }
    }

    /** 关键词以 UTF-8 hex 传入，绕开 shell/JVM 传参的中文编码破坏。 */
    private static String unhex(String s) {
        if (!s.matches("(?i)[0-9a-f]+") || s.length() % 2 != 0) return s;
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return new String(b, StandardCharsets.UTF_8);
    }

    private static String brief(Throwable t) {
        String m = String.valueOf(t);
        Throwable c = t.getCause();
        if (c != null) m += " cause=" + c;
        return m.length() > 300 ? m.substring(0, 300) : m;
    }
}
