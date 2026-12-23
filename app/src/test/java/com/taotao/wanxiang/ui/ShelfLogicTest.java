package com.taotao.wanxiang.ui;

import com.taotao.wanxiang.data.Book;
import com.taotao.wanxiang.reader.ChapterOverview;
import com.taotao.wanxiang.reader.ComicPreloadPolicy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class ShelfLogicTest {
    private static int failed;

    private static void check(String name, boolean ok) {
        if (!ok) {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    private static Book book(long id, String name, int type, int total,
                             int lastIdx, long read, long add) {
        Book b = new Book();
        b.id = id;
        b.name = name;
        b.type = type;
        b.totalChapters = total;
        b.lastChapterIndex = lastIdx;
        b.lastReadTime = read;
        b.addTime = add;
        return b;
    }

    private static List<Long> ids(List<Book> list) {
        List<Long> out = new ArrayList<Long>();
        for (Book b : list) out.add(b.id);
        return out;
    }

    public static void main(String[] args) {
        ShelfLogic.Groups g = new ShelfLogic.Groups();
        check("create", g.create("  在追  "));
        check("create dup rejected", !g.create("在追"));
        check("create empty rejected", !g.create("   "));
        check("create too long rejected",
                !g.create("一二三四五六七八九十一二三四五六七八九十一"));
        check("create second", g.create("完结\t合集\nx"));
        check("assign", g.assign(1, "在追") && "在追".equals(g.groupOf(1)));
        check("assign unknown rejected", !g.assign(2, "不存在"));
        check("assign move", g.assign(1, "完结 合集 x"));
        check("rename", g.rename("完结 合集 x", "已完结")
                && "已完结".equals(g.groupOf(1)));
        check("rename dup rejected", !g.rename("已完结", "在追"));
        check("rename same ok", g.rename("已完结", "已完结"));
        ShelfLogic.Groups round = ShelfLogic.Groups.decode(g.encode());
        check("encode round trip names", round.names().equals(g.names()));
        check("encode round trip mapping", "已完结".equals(round.groupOf(1)));
        check("decode garbage safe",
                ShelfLogic.Groups.decode("junk\nb\tx\ty\ng\t!!!").names().isEmpty());
        check("delete unassigns not book", round.delete("已完结")
                && round.groupOf(1) == null && !round.contains("已完结"));
        check("delete missing rejected", !round.delete("已完结"));
        check("unassign", g.assign(1, null) && g.groupOf(1) == null);
        g.assign(9, "在追");
        check("prune missing", g.pruneMissing(new HashSet<Long>(Arrays.asList(1L)))
                && g.groupOf(9) == null);
        g.removeBook(1);

        Book novel = book(1, "活着", 1, 10, 3, 300, 100);
        Book comic = book(2, "漫画甲", 1, 20, 19, 200, 400);
        Book local = book(3, "本地书", 0, 5, 0, 100, 300);
        Book unknown = book(4, "未知章数", 1, 0, 0, 0, 200);
        List<Book> all = Arrays.asList(novel, comic, local, unknown);
        Set<Long> comicIds = new HashSet<Long>(Arrays.asList(2L));
        check("filter all", ids(ShelfLogic.apply(all, comicIds,
                ShelfLogic.FILTER_ALL, null, g, ShelfLogic.SORT_RECENT_READ))
                .equals(Arrays.asList(1L, 2L, 3L, 4L)));
        check("filter novel excludes comic includes local",
                ids(ShelfLogic.apply(all, comicIds, ShelfLogic.FILTER_NOVEL,
                        null, g, ShelfLogic.SORT_RECENT_READ))
                        .equals(Arrays.asList(1L, 3L, 4L)));
        check("filter comic", ids(ShelfLogic.apply(all, comicIds,
                ShelfLogic.FILTER_COMIC, null, g, ShelfLogic.SORT_RECENT_READ))
                .equals(Arrays.asList(2L)));
        check("filter local", ids(ShelfLogic.apply(all, comicIds,
                ShelfLogic.FILTER_LOCAL, null, g, ShelfLogic.SORT_RECENT_READ))
                .equals(Arrays.asList(3L)));
        check("filter unfinished excludes last chapter",
                ids(ShelfLogic.apply(all, comicIds, ShelfLogic.FILTER_UNFINISHED,
                        null, g, ShelfLogic.SORT_RECENT_READ))
                        .equals(Arrays.asList(1L, 3L, 4L)));
        check("sort recent update by addTime",
                ids(ShelfLogic.apply(all, comicIds, ShelfLogic.FILTER_ALL,
                        null, g, ShelfLogic.SORT_RECENT_UPDATE))
                        .equals(Arrays.asList(2L, 3L, 4L, 1L)));
        List<Book> titled = Arrays.asList(
                book(10, "banana", 0, 1, 0, 0, 0),
                book(11, "Apple", 0, 1, 0, 0, 0),
                book(12, "apple", 0, 1, 0, 9, 0));
        List<Long> titleOrder = ids(ShelfLogic.apply(titled, null,
                ShelfLogic.FILTER_ALL, null, g, ShelfLogic.SORT_TITLE));
        check("sort title stable tie by recent read",
                titleOrder.get(2) == 10L && titleOrder.contains(11L)
                        && titleOrder.contains(12L));
        ShelfLogic.Groups g2 = new ShelfLogic.Groups();
        g2.create("在追");
        g2.assign(1, "在追");
        g2.assign(2, "在追");
        check("filter by group combined with comic filter",
                ids(ShelfLogic.apply(all, comicIds, ShelfLogic.FILTER_COMIC,
                        "在追", g2, ShelfLogic.SORT_RECENT_READ))
                        .equals(Arrays.asList(2L)));
        check("group filter empty when none",
                ShelfLogic.apply(all, comicIds, ShelfLogic.FILTER_ALL,
                        "不存在", g2, ShelfLogic.SORT_RECENT_READ).isEmpty());
        check("apply null safe", ShelfLogic.apply(null, null, 99, null, null, 99)
                .isEmpty());

        Set<Integer> downloaded = new HashSet<Integer>(Arrays.asList(0, 2, 5));
        check("overview all", ChapterOverview.filterIndexes(6, 2, downloaded,
                ChapterOverview.FILTER_ALL).equals(Arrays.asList(0, 1, 2, 3, 4, 5)));
        check("overview unread after current",
                ChapterOverview.filterIndexes(6, 2, downloaded,
                        ChapterOverview.FILTER_UNREAD).equals(Arrays.asList(3, 4, 5)));
        check("overview unread no current all",
                ChapterOverview.filterIndexes(3, -1, downloaded,
                        ChapterOverview.FILTER_UNREAD).equals(Arrays.asList(0, 1, 2)));
        check("overview downloaded", ChapterOverview.filterIndexes(6, 2, downloaded,
                ChapterOverview.FILTER_DOWNLOADED).equals(Arrays.asList(0, 2, 5)));
        check("overview downloaded null empty",
                ChapterOverview.filterIndexes(6, 2, null,
                        ChapterOverview.FILTER_DOWNLOADED).isEmpty());

        check("preload not early", !ComicPreloadPolicy.shouldPreloadNext(
                0, 20, 0, 5, -1));
        check("preload near end", ComicPreloadPolicy.shouldPreloadNext(
                17, 20, 0, 5, -1));
        check("preload short chapter", ComicPreloadPolicy.shouldPreloadNext(
                0, 2, 0, 5, -1));
        check("preload last chapter no", !ComicPreloadPolicy.shouldPreloadNext(
                19, 20, 4, 5, -1));
        check("preload once per next chapter",
                !ComicPreloadPolicy.shouldPreloadNext(19, 20, 0, 5, 1));
        check("preload first image only cap",
                ComicPreloadPolicy.MAX_PRELOAD_IMAGES == 1
                        && "a".equals(ComicPreloadPolicy.firstImageOnly(
                        Arrays.asList("", "a", "b", "c"))));
        check("preload empty urls", ComicPreloadPolicy.firstImageOnly(null) == null
                && ComicPreloadPolicy.firstImageOnly(new ArrayList<String>()) == null);

        System.out.println("ShelfLogicTest failed=" + failed);
        if (failed > 0) throw new AssertionError("ShelfLogicTest failed=" + failed);
    }
}
