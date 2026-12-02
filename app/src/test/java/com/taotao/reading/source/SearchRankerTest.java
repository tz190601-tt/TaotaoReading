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
        SearchBook b = new SearchBook();
        b.name = name;
        b.author = author;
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

        if (failures > 0) {
            System.out.println("SearchRankerTest FAIL: " + failures);
            System.exit(1);
        }
        System.out.println("SearchRankerTest PASS");
    }
}
