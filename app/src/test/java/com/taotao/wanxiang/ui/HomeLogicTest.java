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
        check("sections default", HomeLogic.visibleSections("", "").size() == 2);
        check("sections hidden", HomeLogic.visibleSections(
                "favorites,continue", "continue").size() == 1);
        check("sections order", HomeLogic.SECTION_FAVORITES.equals(
                HomeLogic.visibleSections("favorites,continue", "").get(0)));
        check("move", HomeLogic.SECTION_FAVORITES.equals(HomeLogic.move(
                HomeLogic.allSectionsInOrder(""), 0, 1).get(0)));
        System.out.println("HomeLogicTest failed=" + failed);
        if (failed > 0) System.exit(1);
    }
}
