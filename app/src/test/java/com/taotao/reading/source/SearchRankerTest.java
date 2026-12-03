package com.taotao.reading.source;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * SearchRanker 的 JVM 自测（v1.0.7 新增）。
 * 场景来自 tao 真机实测：发现页搜「活着」返回 185 本，正版《活着》
 * （余华）被不相干的书压在第 5 位。
 * 全部断言通过打印 PASS 并以 0 退出；任一失败以 1 退出。
 */
public final class SearchRankerTest {

    private static int failures = 0;

    private SearchRankerTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static SearchBook book(String name, String author) {
        return book(name, author, "");
    }

    private static SearchBook book(String name, String author, String sourceUrl) {
        SearchBook b = new SearchBook();
        b.name = name;
        b.author = author;
        b.sourceUrl = sourceUrl;
        return b;
    }

    private static List<String> names(List<SearchBook> list) {
        List<String> out = new ArrayList<>();
        for (SearchBook b : list) out.add(b.name);
        return out;
    }

    public static void main(String[] args) {
        // 等级判定
        check("书名精确匹配 = 0", SearchRanker.rankOf(book("活着", "余华"), "活着") == 0);
        check("书名带书名号也算精确", SearchRanker.rankOf(book("《活着》", "余华"), "活着") == 0);
        check("书名包含 = 1", SearchRanker.rankOf(book("活着的每一天", "某"), "活着") == 1);
        check("作者匹配 = 2", SearchRanker.rankOf(book("许三观卖血记", "余华"), "余华") == 2);
        check("不相干 = 3", SearchRanker.rankOf(book("重生之女将星", "千山茶客"), "活着") == 3);
        check("空关键词 = 3", SearchRanker.rankOf(book("活着", "余华"), "") == 3);
        check("null 书 = 3", SearchRanker.rankOf(null, "活着") == 3);

        // 截图场景复刻：不相干在前、正版在第 5 位 → 重排后正版第一
        List<SearchBook> list = new ArrayList<>(Arrays.asList(
                book("带着仓库到大明", "迪巴拉爵士"),
                book("重生之女将星", "千山茶客"),
                book("仙寥", "中原五百"),
                book("重启末世", "古羲"),
                book("活着", "余华"),
                book("花千骨", "Fresh果果")));
        SearchRanker.sortByRelevance(list, "活着");
        check("正版《活着》置顶", "活着".equals(list.get(0).name));
        check("其余保持原顺序（稳定排序）",
                names(list).equals(Arrays.asList(
                        "活着", "带着仓库到大明", "重生之女将星", "仙寥", "重启末世", "花千骨")));

        // 混合等级：精确 > 包含 > 作者 > 其余
        List<SearchBook> mixed = new ArrayList<>(Arrays.asList(
                book("无关书", "活着作者"),       // 作者包含关键词 → 2
                book("活着的每一天", "某"),       // 书名包含 → 1
                book("活着", "余华"),             // 精确 → 0
                book("另一本无关", "路人")));     // → 3
        SearchRanker.sortByRelevance(mixed, "活着");
        check("四级顺序正确",
                names(mixed).equals(Arrays.asList(
                        "活着", "活着的每一天", "无关书", "另一本无关")));

        // 空关键词不重排
        List<SearchBook> untouched = new ArrayList<>(Arrays.asList(
                book("乙", "a"), book("甲", "b")));
        SearchRanker.sortByRelevance(untouched, "");
        check("空关键词不重排", names(untouched).equals(Arrays.asList("乙", "甲")));

        // ---- v1.1.3（B+C 组）：tao 截图场景复刻 ----
        // 关键词「活着」，到达顺序故意把蹭词长标题放前面（流式阶段原样）：
        // 精确档：余华版 ×3 源（其中 1 源需登录）、无路可桃版 ×1 源；
        // 包含档：长标题蹭词若干。排序键：相关性 → 登录层级 →
        // 精确档频次降序 / 包含档名长升序。
        SearchRanker.LoginTierLookup tiers =
                url -> "loginSrc".equals(url) ? SearchRanker.TIER_LOGIN : SearchRanker.TIER_FREE;
        List<SearchBook> tao = new ArrayList<>(Arrays.asList(
                book("得知战神还活着，全世界都炸了", "某甲", "srcA"),
                book("活着", "无路可桃", "srcA"),
                book("我怎么还活着？", "某乙", "srcB"),
                book("活着", "余华", "loginSrc"),
                book("活着", "余华", "srcB"),
                book("荒野之活着就变强", "某丙", "srcC"),
                book("活着", "余华", "srcC")));
        SearchRanker.sortForSearch(tao, "活着", tiers);
        List<String> seq = new ArrayList<>();
        for (SearchBook b : tao) seq.add(b.name + "/" + b.author + "@" + b.sourceUrl);
        check("截图场景：余华版（免登录、频次3）居首两条",
                seq.get(0).equals("活着/余华@srcB") && seq.get(1).equals("活着/余华@srcC"));
        check("截图场景：同名异作者孤本（免登录、频次1）第三",
                seq.get(2).equals("活着/无路可桃@srcA"));
        check("截图场景：余华版需登录源排精确档末位",
                seq.get(3).equals("活着/余华@loginSrc"));
        check("截图场景：包含档按名长升序、长标题蹭词沉底",
                seq.get(4).startsWith("我怎么还活着？")
                        && seq.get(5).startsWith("荒野之活着就变强")
                        && seq.get(6).startsWith("得知战神还活着"));

        // 频次只在精确档内比较：包含档不因频次受益（同名同作者出现多次也不越级）
        List<SearchBook> freqScope = new ArrayList<>(Arrays.asList(
                book("活着就要美", "同人", "srcA"),
                book("活着就要美", "同人", "srcB"),
                book("活着就要美", "同人", "srcC"),
                book("活着", "路人", "srcA")));
        SearchRanker.sortForSearch(freqScope, "活着", tiers);
        check("精确档优先于高频包含档",
                "活着".equals(freqScope.get(0).name) && "路人".equals(freqScope.get(0).author));

        // tierLookup 为 null 时等价于全免登录，不抛异常
        List<SearchBook> nullTier = new ArrayList<>(Arrays.asList(
                book("活着的每一天", "某"), book("活着", "余华")));
        SearchRanker.sortForSearch(nullTier, "活着", null);
        check("null层级查询不崩溃且精确置顶", "活着".equals(nullTier.get(0).name));

        if (failures > 0) {
            System.out.println("SearchRankerTest FAIL: " + failures);
            System.exit(1);
        }
        System.out.println("SearchRankerTest PASS");
    }
}
