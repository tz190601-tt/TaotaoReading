package com.taotao.reading.source;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * v2.3.17 发现页分类聚合回归：分类名同义词映射（复合名多归属、
 * 排序+题材拆解、未知分类归其他）、统一分类构建（同源同分类只留
 * 一条且 exact 优先、单源题材并入其他、分区排序）、含网络 JS
 * 的预解析限流判定。
 */
public final class ExploreCategoriesTest {

    private static int failures = 0;

    private ExploreCategoriesTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static BookSource source(String name, String url, int type, String exploreUrl) {
        BookSource s = new BookSource();
        s.bookSourceName = name;
        s.bookSourceUrl = url;
        s.bookSourceType = type;
        s.exploreUrl = exploreUrl;
        return s;
    }

    private static ExploreCategories.SourceKinds kinds(BookSource s, String... titles) {
        List<SourceEngine.ExploreKind> ks = new ArrayList<>();
        for (String t : titles) {
            ks.add(new SourceEngine.ExploreKind(t, "https://x.example/" + t + "/{{page}}"));
        }
        return new ExploreCategories.SourceKinds(s, ks);
    }

    private static ExploreCategories.Category find(List<ExploreCategories.Category> cats,
                                                   String name, boolean comic, boolean sort) {
        for (ExploreCategories.Category c : cats) {
            if (c.name.equals(name) && c.comic == comic && c.sort == sort) return c;
        }
        return null;
    }

    public static void main(String[] args) {
        // ---------- 归一化 ----------
        check("归一化剥 emoji 与后缀",
                "玄幻".equals(ExploreCategories.normalizeTitle("⚔️玄幻小说")));
        check("归一化剥消歧尾巴",
                "玄幻".equals(ExploreCategories.normalizeTitle("玄幻（2）")));
        check("归一化复合名去分隔符",
                "完本青春校园".equals(ExploreCategories.normalizeTitle("完本-青春校园")));

        // ---------- 同义词映射 ----------
        check("玄幻小说→玄幻",
                ExploreCategories.mapTitle("玄幻小说", false).genres.contains("玄幻"));
        ExploreCategories.Mapped m1 = ExploreCategories.mapTitle("玄幻奇幻", false);
        check("玄幻奇幻→玄幻+奇幻多归属",
                m1.genres.contains("玄幻") && m1.genres.contains("奇幻"));
        check("东方玄幻→玄幻",
                ExploreCategories.mapTitle("东方玄幻", false).genres.contains("玄幻"));
        check("现代都市→都市",
                ExploreCategories.mapTitle("现代都市", false).genres.contains("都市"));
        ExploreCategories.Mapped m2 = ExploreCategories.mapTitle("历史军事", false);
        check("历史军事→历史+军事",
                m2.genres.contains("历史") && m2.genres.contains("军事"));
        ExploreCategories.Mapped m3 = ExploreCategories.mapTitle("完本-青春校园", false);
        check("完本-青春校园→完结排序+校园题材",
                m3.sorts.contains("完结") && m3.genres.contains("校园"));
        check("修真武侠文字→仙侠+武侠",
                ExploreCategories.mapTitle("修真武侠", false).genres.contains("仙侠")
                        && ExploreCategories.mapTitle("修真武侠", false).genres.contains("武侠"));
        check("修真漫画→修真（不并仙侠）",
                ExploreCategories.mapTitle("修真", true).genres.contains("修真")
                        && !ExploreCategories.mapTitle("修真", true).genres.contains("仙侠"));
        check("言情漫画→恋爱",
                ExploreCategories.mapTitle("言情", true).genres.contains("恋爱"));
        check("热门人气→热门排序",
                ExploreCategories.mapTitle("热门人气", true).sorts.contains("热门"));
        check("最近更新→最新排序",
                ExploreCategories.mapTitle("最近更新", false).sorts.contains("最新"));
        check("纯全部→全部排序",
                ExploreCategories.mapTitle("全部", true).sorts.contains("全部"));
        ExploreCategories.Mapped m4 = ExploreCategories.mapTitle("玄幻全部", false);
        check("带题材的全部不进全部排序",
                m4.genres.contains("玄幻") && !m4.sorts.contains("全部"));
        check("未知分类映射为空（归其他）",
                ExploreCategories.mapTitle("韩漫", true).isEmpty());
        check("男频映射为空（归其他）",
                ExploreCategories.mapTitle("男生分类", false).isEmpty());

        // ---------- 聚合构建 ----------
        BookSource a = source("源A", "https://a.example", 0, "x");
        BookSource b = source("源B", "https://b.example", 0, "x");
        BookSource c = source("源C", "https://c.example", 2, "x");
        BookSource d = source("源D", "https://d.example", 2, "x");
        List<ExploreCategories.Category> cats = ExploreCategories.build(Arrays.asList(
                kinds(a, "东方玄幻", "玄幻", "都市小说", "热门榜"),
                kinds(b, "玄幻奇幻", "现代都市", "韩漫"),
                kinds(c, "热血", "恋爱"),
                kinds(d, "热血冒险", "地区")));
        ExploreCategories.Category xuanhuan = find(cats, "玄幻", false, false);
        check("玄幻聚合 2 源", xuanhuan != null && xuanhuan.sourceCount() == 2);
        check("同源同分类 exact 入口优先",
                xuanhuan != null && "玄幻".equals(xuanhuan.entries.get(0).kind.title));
        ExploreCategories.Category dushi = find(cats, "都市", false, false);
        check("都市聚合 2 源（都市小说+现代都市）",
                dushi != null && dushi.sourceCount() == 2);
        check("奇幻单源不出 chip", find(cats, "奇幻", false, false) == null);
        ExploreCategories.Category textOther = find(cats, "其他", false, false);
        check("单源题材与未映射并入文字其他",
                textOther != null && textOther.sourceCount() == 1
                        && textOther.entries.get(0).source == b);
        ExploreCategories.Category rexue = find(cats, "热血", true, false);
        check("漫画热血聚合 2 源", rexue != null && rexue.sourceCount() == 2);
        check("漫画恋爱单源并入漫画其他",
                find(cats, "恋爱", true, false) == null
                        && find(cats, "其他", true, false) != null);
        ExploreCategories.Category hot = find(cats, "热门", false, true);
        check("热门小说排序聚合 1 源也出 chip",
                hot != null && hot.sourceCount() == 1
                        && "热门小说".equals(hot.displayName()));
        check("分区顺序：文字题材在漫画题材前、排序最后",
                cats.indexOf(xuanhuan) < cats.indexOf(rexue)
                        && cats.indexOf(rexue) < cats.indexOf(hot));

        // ---------- 含网络 JS 判定 ----------
        check("静态分类不含网络",
                !ExploreCategories.kindsJsMayUseNetwork(
                        source("s", "u", 0, "玄幻::https://x.example/1")));
        check("纯本地 JS 不含网络",
                !ExploreCategories.kindsJsMayUseNetwork(
                        source("s", "u", 2, "<js>result='热血::/a'</js>")));
        check("java.ajax JS 含网络",
                ExploreCategories.kindsJsMayUseNetwork(
                        source("s", "u", 0, "@js: var t = java.ajax('https://x.example');")));
        BookSource withKindsField = source("s", "u", 0, "@js: java.ajax('x')");
        withKindsField.exploreKinds = "[{\"title\":\"玄幻\",\"url\":\"/a\"}]";
        check("exploreKinds 字段优先时不跑 JS",
                !ExploreCategories.kindsJsMayUseNetwork(withKindsField));

        if (failures > 0) {
            throw new AssertionError(failures + " checks failed");
        }
        System.out.println("ALL OK");
    }
}
