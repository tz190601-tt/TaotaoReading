import com.taotao.reading.source.BookDetail;
import com.taotao.reading.source.BookSource;
import com.taotao.reading.source.SearchBook;
import com.taotao.reading.source.SourceChanger;
import com.taotao.reading.source.SourceEngine;
import com.taotao.reading.source.SourceStats;
import com.taotao.reading.source.TocItem;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * 离线自愈链驱动（v2.3.16 验收专用，不进 APK）：在引擎层复刻
 * ComicSourceHealer 的决策链（Android 落库部分由 JVM 契约测试与
 * 模拟器覆盖）：
 *  A) 触发端：大魔兔经发现页拿书→目录→正文，预期 fetchComicImages
 *     抛 INVALID（.htm 分页页假通现形）；
 *  B) 换源端：以包子《火影忍者》目录为旧书、当前源假定为大魔兔，
 *     跨全部漫画源搜索同名书 → rank → 健康排序（无统计中性）→
 *     逐家 详情→目录→章节对齐→抓本章图片，首家成功即 HEAL_OK。
 * 用法: HealDriver <sources.json>
 */
public final class HealDriver {

    private static final String NARUTO = "火影忍者";
    private static final String DAMOTU = "大魔兔";

    public static void main(String[] args) throws Exception {
        String json = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8);
        List<BookSource> all = BookSource.parseArray(json);
        BookSource damotu = null;
        BookSource baozi = null;
        List<BookSource> comics = new ArrayList<BookSource>();
        for (BookSource s : all) {
            if (s.bookSourceType == 2) {
                comics.add(s);
            }
            if (DAMOTU.equals(s.bookSourceName)) {
                damotu = s;
            }
            if ("包子漫画".equals(s.bookSourceName)) {
                baozi = s;
            }
        }
        System.out.println("PACK comicSources=" + comics.size()
                + " damotu=" + (damotu != null) + " baozi=" + (baozi != null));

        // ---------- A) 触发端：大魔兔正文必失败 ----------
        if (damotu != null) {
            try {
                SearchBook book = null;
                List<SourceEngine.ExploreKind> kinds = SourceEngine.exploreKinds(damotu);
                if (!kinds.isEmpty()) {
                    List<SearchBook> ex = SourceEngine.explore(damotu, kinds.get(0), 1);
                    if (!ex.isEmpty()) {
                        book = ex.get(0);
                    }
                }
                if (book == null) {
                    System.out.println("TRIGGER NO_BOOK");
                } else {
                    System.out.println("TRIGGER book=" + book.name);
                    BookDetail d = SourceEngine.fetchDetail(damotu, book);
                    String tocUrl = d.tocUrl != null && !d.tocUrl.isEmpty()
                            ? d.tocUrl : book.bookUrl;
                    List<TocItem> toc = SourceEngine.fetchToc(damotu, book.bookUrl, tocUrl);
                    System.out.println("TRIGGER toc=" + toc.size());
                    if (!toc.isEmpty()) {
                        try {
                            List<String> imgs = SourceEngine.fetchComicImages(
                                    damotu, book.bookUrl, toc.get(0).url);
                            System.out.println("TRIGGER_UNEXPECTED_OK images=" + imgs.size());
                        } catch (Throwable t) {
                            System.out.println("TRIGGER_FAIL_AS_EXPECTED " + brief(t));
                        }
                    }
                }
            } catch (Throwable t) {
                System.out.println("TRIGGER_CHAIN_ERR " + brief(t));
            }
        }

        // ---------- B) 换源端：旧书（包子《火影忍者》）→ 跨源自愈 ----------
        if (baozi == null) {
            System.out.println("HEAL NO_BAOZI_STOP");
            return;
        }
        List<SearchBook> bSearch = SourceEngine.search(baozi, NARUTO);
        if (bSearch.isEmpty()) {
            System.out.println("HEAL NO_OLD_BOOK_STOP");
            return;
        }
        SearchBook oldBook = bSearch.get(0);
        BookDetail oldDetail = SourceEngine.fetchDetail(baozi, oldBook);
        String oldTocUrl = oldDetail.tocUrl != null && !oldDetail.tocUrl.isEmpty()
                ? oldDetail.tocUrl : oldBook.bookUrl;
        List<TocItem> oldToc = SourceEngine.fetchToc(baozi, oldBook.bookUrl, oldTocUrl);
        List<String> oldTitles = new ArrayList<String>();
        for (TocItem it : oldToc) {
            oldTitles.add(it.title);
        }
        final int oldIndex = Math.min(10, oldTitles.size() - 1);
        System.out.println("HEAL oldBook=" + oldBook.name + " toc=" + oldTitles.size()
                + " oldIndex=" + oldIndex + " chapter=" + oldTitles.get(oldIndex));

        // 跨源搜索候选：当前源假定为大魔兔；同时排除包子本身——
        // 旧书目录取自包子，若不排除它，换源会平凡地落回原源，
        // 证明不了「落到另一家健康源」
        String exclude = baozi.bookSourceUrl;
        List<SearchBook> found = new ArrayList<SearchBook>();
        for (BookSource s : comics) {
            if (s.bookSourceUrl.equals(exclude)
                    || (damotu != null && s.bookSourceUrl.equals(damotu.bookSourceUrl))) {
                continue;
            }
            try {
                List<SearchBook> rs = SourceEngine.search(s, NARUTO);
                if (rs != null) {
                    found.addAll(rs);
                }
            } catch (Throwable ignored) {
                // 单源失败忽略，与 App 候选搜索同口径
            }
        }
        List<SourceChanger.Scored> ranked = SourceChanger.rank(found, NARUTO, "", exclude);
        List<SourceChanger.Scored> cands = new ArrayList<SourceChanger.Scored>();
        for (SourceChanger.Scored sc : ranked) {
            if (sc.book != null && sc.book.sourceType == 2) {
                cands.add(sc);
            }
        }
        SourceStats.orderByHealth(cands, new HashMap<String, SourceStats.Record>());
        System.out.println("HEAL candidates=" + cands.size());
        int attempts = Math.min(3, cands.size());
        boolean healed = false;
        for (int i = 0; i < attempts && !healed; i++) {
            SearchBook target = cands.get(i).book;
            BookSource src = null;
            for (BookSource s : all) {
                if (s.bookSourceUrl.equals(target.sourceUrl)) {
                    src = s;
                    break;
                }
            }
            if (src == null) {
                continue;
            }
            try {
                BookDetail d = SourceEngine.fetchDetail(src, target);
                String nb = d.bookUrl != null && !d.bookUrl.isEmpty()
                        ? d.bookUrl : target.bookUrl;
                String nt = d.tocUrl != null && !d.tocUrl.isEmpty() ? d.tocUrl : nb;
                List<TocItem> toc = SourceEngine.fetchToc(src, nb, nt);
                List<String> newTitles = new ArrayList<String>();
                for (TocItem it : toc) {
                    newTitles.add(it.title);
                }
                SourceChanger.MapResult map = SourceChanger.mapChapter(
                        oldTitles, oldIndex, newTitles);
                int mapped = map.index < 0 ? 0 : map.index;
                List<String> imgs = SourceEngine.fetchComicImages(
                        src, nb, toc.get(mapped).url);
                System.out.println("HEAL_OK source=" + src.bookSourceName + " url=" + src.bookSourceUrl
                        + " mappedChapter=" + mapped + " (" + newTitles.get(mapped) + ")"
                        + " exact=" + map.exact + " images=" + imgs.size());
                healed = true;
            } catch (Throwable t) {
                System.out.println("HEAL_TRY_FAIL " + src.bookSourceName + " " + brief(t));
            }
        }
        if (!healed) {
            System.out.println("HEAL_ALL_FAILED");
        }
    }

    private static String brief(Throwable t) {
        String m = String.valueOf(t);
        Throwable c = t.getCause();
        if (c != null) {
            m += " cause=" + c;
        }
        return m.length() > 300 ? m.substring(0, 300) : m;
    }
}
