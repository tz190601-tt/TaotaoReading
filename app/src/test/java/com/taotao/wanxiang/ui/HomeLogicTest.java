package com.taotao.wanxiang.ui;

import java.util.ArrayList;
import java.util.List;

public class HomeLogicTest {
    private static int failed;
    private static void check(String name, boolean ok) {
        if (!ok) { failed++; System.out.println("FAIL " + name); }
    }
    private static HomeLogic.Item item(int type, String key, String title,
                                       String sub, long time) {
        HomeLogic.Item i = new HomeLogic.Item();
        i.type = type; i.key = key; i.title = title; i.subtitle = sub; i.time = time;
        return i;
    }
    public static void main(String[] args) {
        List<HomeLogic.Item> raw = new ArrayList<>();
        raw.add(item(0, "book:1", "活着", "余华", 100));
        raw.add(item(0, "book:1", "活着", "余华", 300));
        raw.add(item(1, "video:a:1", "剧", "", 200));
        List<HomeLogic.Item> dedup = HomeLogic.dedupeContinue(raw, 8);
        check("dedupe", dedup.size() == 2 && dedup.get(0).time == 300);
        check("cap", HomeLogic.dedupeContinue(raw, 1).size() == 1);
        List<HomeLogic.Item> pool = new ArrayList<>();
        pool.add(item(0, "book:2", "活着的意义", "", 10));
        pool.add(item(2, "music:x", "活着", "歌手", 5));
        pool.add(item(1, "video:b:2", "别的", "活着", 99));
        List<HomeLogic.Item> found = HomeLogic.filterSearch(pool, "活着", -1);
        check("rank", found.size() == 3 && found.get(0).type == 2
                && found.get(2).type == 1);
        check("type filter", HomeLogic.filterSearch(pool, "活着", 0).size() == 1);
        check("sections default", HomeLogic.visibleSections("", "").size() == 6);
        check("sections hidden", HomeLogic.visibleSections(
                "favorites,continue", "continue").size() == 5);
        check("sections order", HomeLogic.SECTION_FAVORITES.equals(
                HomeLogic.visibleSections("favorites,continue", "").get(0)));
        check("move", HomeLogic.SECTION_READING.equals(HomeLogic.move(
                HomeLogic.allSectionsInOrder(""), 0, 1).get(0)));
        check("book finished", HomeLogic.isBookFinished(10, 9, true)
                && !HomeLogic.isBookFinished(10, 9, false)
                && !HomeLogic.isBookFinished(10, 8, true)
                && !HomeLogic.isBookFinished(0, 0, true));
        check("video finished", HomeLogic.isVideoFinished(3570000, 3600000)
                && !HomeLogic.isVideoFinished(1800000, 3600000)
                && !HomeLogic.isVideoFinished(59000, 60000)
                && !HomeLogic.isVideoFinished(0, 0));
        List<HomeLogic.Item> cont = new ArrayList<>();
        HomeLogic.Item doneBook = item(0, "book:9", "读完", "", 500);
        doneBook.finished = true;
        cont.add(doneBook);
        cont.add(item(1, "video:c:3", "在看", "", 400));
        HomeLogic.Item hiddenItem = item(0, "book:10", "隐藏", "", 300);
        cont.add(hiddenItem);
        java.util.Map<String, Long> hidden =
                HomeLogic.parseHiddenItems("book:10|350,book:11");
        List<HomeLogic.Item> visible =
                HomeLogic.continueVisible(cont, hidden, 8);
        check("continue excludes finished and hidden", visible.size() == 1
                && "video:c:3".equals(visible.get(0).key));
        hiddenItem.time = 400;
        check("hidden reappears after new activity",
                HomeLogic.continueVisible(cont, hidden, 8).size() == 2);
        check("legacy hidden stays hidden", HomeLogic.isHidden(
                item(0, "book:11", "旧隐藏", "", 999999), hidden));
        check("hidden roundtrip", HomeLogic.parseHiddenItems(
                HomeLogic.joinHiddenItems(hidden)).get("book:10") == 350L);
        List<Long> queue = new ArrayList<>();
        queue.add(7L); queue.add(8L); queue.add(7L); queue.add(9L);
        check("queue restore current duplicate",
                HomeLogic.queueRestoreIndex(queue, 2, 7L) == 2);
        check("queue restore first match",
                HomeLogic.queueRestoreIndex(queue, 1, 9L) == 3);
        check("queue restore miss",
                HomeLogic.queueRestoreIndex(queue, 0, 42L) == -1
                && HomeLogic.queueRestoreIndex(null, 0, 7L) == -1);
        List<HomeLogic.Item> pool2 = new ArrayList<>();
        pool2.add(item(HomeLogic.TYPE_PLAYLIST, "playlist:1", "夜跑", "歌单", 50));
        pool2.add(item(HomeLogic.TYPE_MUSIC, "music:y", "夜跑歌", "歌手", 60));
        pool2.add(item(HomeLogic.TYPE_BOOK, "book:12", "夜跑手册", "", 70));
        check("playlist in music search pool", HomeLogic.filterSearch(
                pool2, "夜跑", HomeLogic.TYPE_MUSIC).size() == 2);
        check("playlist not in book filter", HomeLogic.filterSearch(
                pool2, "夜跑", HomeLogic.TYPE_BOOK).size() == 1);
        System.out.println("HomeLogicTest failed=" + failed);
        if (failed > 0) System.exit(1);
    }
}
