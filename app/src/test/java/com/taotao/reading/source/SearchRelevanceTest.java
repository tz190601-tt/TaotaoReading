package com.taotao.reading.source;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * SearchRelevance 的 JVM 自测（v2.2.3 新增）。
 * 场景来自 tao 真机实测：发现页搜「火影忍者」返回 268 条，文字同人
 * 小说排满前面，漫画一本都看不到。要求：结果分书本/漫画两组、组内
 * 按相关性（完全一致 &gt; 以关键词开头 &gt; 包含 &gt; 作者包含 &gt;
 * 其他）稳定排序。
 * 全部断言通过以 0 退出；任一失败以 1 退出。
 */
public final class SearchRelevanceTest {

    private static int failures = 0;

    private SearchRelevanceTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static SearchBook book(String name, String author, int sourceType) {
        SearchBook b = new SearchBook();
        b.name = name;
        b.author = author;
        b.sourceType = sourceType;
        return b;
    }

    private static List<String> names(List<SearchBook> list) {
        List<String> out = new ArrayList<>();
        for (SearchBook b : list) out.add(b.name);
        return out;
    }

    public static void main(String[] args) {
        String kw = "火影忍者";

        // ---- 相关性五级判定 ----
        check("书名完全一致 = 0", SearchRelevance.rankOf(book("火影忍者", "岸本齐史", 2), kw)
                == SearchRelevance.RANK_NAME_EXACT);
        check("书名带书名号也算完全一致", SearchRelevance.rankOf(book("《火影忍者》", "岸本齐史", 2), kw)
                == SearchRelevance.RANK_NAME_EXACT);
        check("关键词带空格归一化后完全一致", SearchRelevance.rankOf(book("火影忍者", "岸本齐史", 2), " 火影 忍者 ")
                == SearchRelevance.RANK_NAME_EXACT);
        check("书名以关键词开头 = 1", SearchRelevance.rankOf(book("火影忍者疾风传", "岸本齐史", 2), kw)
                == SearchRelevance.RANK_NAME_STARTS_WITH);
        check("书名包含（不在开头） = 2", SearchRelevance.rankOf(book("穿越火影忍者世界", "某作者", 0), kw)
                == SearchRelevance.RANK_NAME_CONTAINS);
        check("作者包含 = 3", SearchRelevance.rankOf(book("忍者物语", "火影忍者同人组", 0), kw)
                == SearchRelevance.RANK_AUTHOR_CONTAINS);
        check("不相干 = 4", SearchRelevance.rankOf(book("海贼王", "尾田荣一郎", 2), kw)
                == SearchRelevance.RANK_OTHER);
        check("空关键词 = 4", SearchRelevance.rankOf(book("火影忍者", "岸本齐史", 2), "")
                == SearchRelevance.RANK_OTHER);
        check("null 书 = 4", SearchRelevance.rankOf(null, kw) == SearchRelevance.RANK_OTHER);
        check("英文大小写不敏感", SearchRelevance.rankOf(book("Naruto", "Masashi", 2), "naruto")
                == SearchRelevance.RANK_NAME_EXACT);

        // ---- 类型判定 ----
        check("sourceType=2 是漫画", SearchRelevance.isComic(book("火影忍者", "岸本齐史", 2)));
        check("sourceType=0 是书本", !SearchRelevance.isComic(book("火影忍者同人传", "某", 0)));
        check("null 不是漫画", !SearchRelevance.isComic(null));

        // ---- 截图场景复刻：文字同人在前、漫画正版混在后面 ----
        List<SearchBook> mixed = new ArrayList<>(Arrays.asList(
                book("火影忍者之重生", "同人甲", 0),      // 文字， 开头级
                book("穿越火影忍者", "同人乙", 0),        // 文字， 包含级
                book("海贼王", "尾田荣一郎", 2),          // 漫画， 不相干
                book("火影忍者", "岸本齐史", 2),          // 漫画， 完全一致
                book("某本无关小说", "路人", 0),          // 文字， 不相干
                book("火影忍者疾风传", "岸本齐史", 2)));  // 漫画， 开头级
        List<SearchRelevance.Group> groups = SearchRelevance.groupByType(mixed, kw);
        check("拆成两组", groups.size() == 2);
        check("书本组在前", !groups.get(0).comic && groups.get(0).items.size() == 3);
        check("漫画组在后", groups.get(1).comic && groups.get(1).items.size() == 3);
        check("书本组内：开头 > 包含 > 不相干",
                names(groups.get(0).items).equals(Arrays.asList(
                        "火影忍者之重生", "穿越火影忍者", "某本无关小说")));
        check("漫画组内：完全一致 > 开头 > 不相干（正版漫画置顶本组）",
                names(groups.get(1).items).equals(Arrays.asList(
                        "火影忍者", "火影忍者疾风传", "海贼王")));

        // ---- 同级稳定：保持输入次序（源优先级不被打乱）----
        List<SearchBook> stable = new ArrayList<>(Arrays.asList(
                book("火影忍者外传一", "甲", 0),
                book("火影忍者外传二", "乙", 0),
                book("火影忍者外传三", "丙", 0)));
        SearchRelevance.sortGroup(stable, kw);
        check("同级保持原顺序", names(stable).equals(Arrays.asList(
                "火影忍者外传一", "火影忍者外传二", "火影忍者外传三")));

        // ---- 空组不返回 ----
        List<SearchRelevance.Group> onlyText = SearchRelevance.groupByType(
                new ArrayList<>(Arrays.asList(book("活着", "余华", 0))), "活着");
        check("只有书本时一组", onlyText.size() == 1 && !onlyText.get(0).comic);
        List<SearchRelevance.Group> onlyComic = SearchRelevance.groupByType(
                new ArrayList<>(Arrays.asList(book("活着", "某画师", 2))), "活着");
        check("只有漫画时一组", onlyComic.size() == 1 && onlyComic.get(0).comic);
        check("空结果零组", SearchRelevance.groupByType(new ArrayList<>(), kw).isEmpty());
        check("null 结果零组", SearchRelevance.groupByType(null, kw).isEmpty());

        // ---- 空关键词：不重排、只拆组 ----
        List<SearchBook> noKw = new ArrayList<>(Arrays.asList(
                book("乙书", "甲", 0), book("甲书", "乙", 0)));
        SearchRelevance.sortGroup(noKw, "");
        check("空关键词不重排", names(noKw).equals(Arrays.asList("乙书", "甲书")));

        if (failures > 0) {
            System.out.println("SearchRelevanceTest: " + failures + " FAILURES");
            System.exit(1);
        }
        System.out.println("SearchRelevanceTest: PASS");
    }
}
