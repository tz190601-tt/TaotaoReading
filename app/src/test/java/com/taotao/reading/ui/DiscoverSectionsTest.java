package com.taotao.reading.ui;

import com.taotao.reading.source.BookSource;
import com.taotao.reading.source.ExploreCategories;
import com.taotao.reading.source.SourceEngine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * v2.3.18 发现页展示划分回归：分类折叠（默认前 N / 展开全部 /
 * 藏起计数 / 开关必要性）与榜单分组（v2.3.19 小说/漫画分开，
 * 每组默认热门/最新/完结）。
 */
public final class DiscoverSectionsTest {

    private static int failures = 0;

    private DiscoverSectionsTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static List<Integer> range(int n) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.add(i);
        return out;
    }

    private static BookSource source(String name, String url, int type) {
        BookSource s = new BookSource();
        s.bookSourceName = name;
        s.bookSourceUrl = url;
        s.bookSourceType = type;
        s.exploreUrl = "https://x.example/";
        return s;
    }

    private static ExploreCategories.SourceKinds kinds(BookSource s, String... titles) {
        List<SourceEngine.ExploreKind> ks = new ArrayList<>();
        for (String t : titles) {
            ks.add(new SourceEngine.ExploreKind(t, "https://x.example/" + t + "/{{page}}"));
        }
        return new ExploreCategories.SourceKinds(s, ks);
    }

    public static void main(String[] args) {
        // ---- 折叠划分 ----
        List<Integer> novel = range(18);
        check("小说未展开只展示前 12",
                DiscoverSections.visible(novel, DiscoverSections.NOVEL_LIMIT, false).size() == 12);
        check("小说展开展示全部 18",
                DiscoverSections.visible(novel, DiscoverSections.NOVEL_LIMIT, true).size() == 18);
        check("未展开保留既定顺序（取前段不重排）",
                DiscoverSections.visible(novel, 12, false).equals(range(12)));
        check("总数不超过 limit 时未展开也全展示",
                DiscoverSections.visible(range(5), 12, false).size() == 5);
        check("总数恰等于 limit 时全展示且无需开关",
                DiscoverSections.visible(range(12), 12, false).size() == 12
                        && !DiscoverSections.needsToggle(12, 12));
        check("空表与 null 安全",
                DiscoverSections.visible(range(0), 12, false).isEmpty()
                        && DiscoverSections.visible(null, 12, false).isEmpty());
        check("visible 不改入参", novel.size() == 18 && novel.get(17) == 17);

        check("漫画默认 16、藏起计数正确",
                DiscoverSections.hiddenCount(32, DiscoverSections.COMIC_LIMIT, false) == 16);
        check("展开时藏起计数为 0",
                DiscoverSections.hiddenCount(32, DiscoverSections.COMIC_LIMIT, true) == 0);
        check("总数不足 limit 时藏起计数为 0",
                DiscoverSections.hiddenCount(3, 12, false) == 0);
        check("超过 limit 才需要开关",
                DiscoverSections.needsToggle(18, 12) && !DiscoverSections.needsToggle(12, 12)
                        && !DiscoverSections.needsToggle(0, 12));

        // ---- 榜单分组（v2.3.19：小说/漫画分开） ----
        List<ExploreCategories.SourceKinds> sks = Arrays.asList(
                kinds(source("文源", "https://a.example", 0),
                        "全部", "完结", "热门", "推荐", "最新", "连载"),
                kinds(source("漫源", "https://b.example", 2),
                        "连载", "最新", "全部", "热门", "完结", "推荐"));
        List<ExploreCategories.Category> sorts = new ArrayList<>();
        for (ExploreCategories.Category c : ExploreCategories.build(sks)) {
            if (c.sort) sorts.add(c);
        }
        check("榜单分类共 12 个（6 排序 × 小说/漫画）", sorts.size() == 12);
        List<ExploreCategories.Category> novelGroup =
                DiscoverSections.sortGroup(sorts, false);
        List<ExploreCategories.Category> comicGroup =
                DiscoverSections.sortGroup(sorts, true);
        List<String> novelNames = new ArrayList<>();
        for (ExploreCategories.Category c : novelGroup) novelNames.add(c.name);
        List<String> comicNames = new ArrayList<>();
        for (ExploreCategories.Category c : comicGroup) comicNames.add(c.name);
        check("小说组只含小说、组内按热门/最新/完结/推荐/连载/全部",
                novelGroup.size() == 6 && novelNames.equals(Arrays.asList(
                        "热门", "最新", "完结", "推荐", "连载", "全部"))
                        && novelGroup.stream().noneMatch(c -> c.comic));
        check("漫画组只含漫画、组内同序",
                comicGroup.size() == 6 && comicNames.equals(novelNames)
                        && comicGroup.stream().allMatch(c -> c.comic));
        check("两组并集无丢失无重复",
                novelGroup.size() + comicGroup.size() == sorts.size());
        check("默认每组前 3 = 热门/最新/完结，合计 SORT_LIMIT",
                DiscoverSections.visible(novelGroup,
                        DiscoverSections.SORT_GROUP_LIMIT, false).size() == 3
                        && DiscoverSections.SORT_GROUP_LIMIT * 2
                                == DiscoverSections.SORT_LIMIT
                        && "完结".equals(DiscoverSections.visible(comicGroup,
                                DiscoverSections.SORT_GROUP_LIMIT, false).get(2).name));
        check("展开后每组全显",
                DiscoverSections.visible(novelGroup,
                        DiscoverSections.SORT_GROUP_LIMIT, true).size() == 6);
        check("sortGroup 不改入参、null 安全",
                sorts.size() == 12
                        && DiscoverSections.sortGroup(null, false).isEmpty());

        if (failures > 0) {
            System.out.println("DiscoverSectionsTest FAILURES=" + failures);
            System.exit(1);
        }
        System.out.println("DiscoverSectionsTest ALL OK");
    }
}
