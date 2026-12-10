package com.taotao.reading.source;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * v2.3.17 分类聚合合并/分页回归：跨源同名同作者去重（作者为空不
 * 跨源合并）、重复时健康源顶替不健康源、分页轮换（空页/失败退出、
 * 全部结束判定、页码推进）。
 */
public final class ExploreAggregateTest {

    private static int failures = 0;

    private ExploreAggregateTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static SearchBook book(String name, String author, String sourceUrl) {
        SearchBook b = new SearchBook();
        b.name = name;
        b.author = author;
        b.sourceUrl = sourceUrl;
        b.sourceName = sourceUrl;
        b.bookUrl = sourceUrl + "/" + name;
        return b;
    }

    private static SourceStats.Record unhealthy() {
        SourceStats.Record r = new SourceStats.Record();
        for (int i = 0; i < SourceStats.UNHEALTHY_CONSEC_FAILS; i++) {
            r.record(SourceStats.Ring.CONTENT, false, SourceStats.FailKind.NETWORK, System.currentTimeMillis());
        }
        return r;
    }

    public static void main(String[] args) {
        // ---------- 合并去重 ----------
        List<SearchBook> results = new ArrayList<>();
        Map<String, Integer> index = ExploreAggregate.newIndex();
        int added = ExploreAggregate.merge(results, index, Arrays.asList(
                book("活着", "余华", "https://a.example"),
                book("活着 ", "余华", "https://b.example"),
                book("许三观卖血记", "余华", "https://b.example")), null);
        check("同名同作者跨源去重", added == 2 && results.size() == 2);
        check("去重保留先到的一条",
                "https://a.example".equals(results.get(0).sourceUrl));

        List<SearchBook> r2 = new ArrayList<>();
        Map<String, Integer> i2 = ExploreAggregate.newIndex();
        ExploreAggregate.merge(r2, i2, Arrays.asList(
                book("无名书", "", "https://a.example"),
                book("无名书", "", "https://b.example")), null);
        check("作者为空不跨源合并", r2.size() == 2);

        // 健康顶替：先到不健康源，后到健康源同书 → 原位替换
        Map<String, SourceStats.Record> stats = new HashMap<>();
        stats.put("https://bad.example", unhealthy());
        stats.put("https://bad2.example", unhealthy());
        List<SearchBook> r3 = new ArrayList<>();
        Map<String, Integer> i3 = ExploreAggregate.newIndex();
        ExploreAggregate.merge(r3, i3, Arrays.asList(
                book("活着", "余华", "https://bad.example"),
                book("兄弟", "余华", "https://bad.example")), stats);
        int added3 = ExploreAggregate.merge(r3, i3, Arrays.asList(
                book("活着", "余华", "https://good.example")), stats);
        check("健康源顶替不健康源且不算新增",
                added3 == 0 && r3.size() == 2
                        && "https://good.example".equals(r3.get(0).sourceUrl));
        ExploreAggregate.merge(r3, i3, Arrays.asList(
                book("兄弟", "余华", "https://bad2.example")), stats);
        check("健康度相同保留先到",
                "https://bad.example".equals(r3.get(1).sourceUrl));

        // ---------- 分页轮换 ----------
        BookSource s1 = new BookSource();
        s1.bookSourceUrl = "https://a.example";
        BookSource s2 = new BookSource();
        s2.bookSourceUrl = "https://b.example";
        BookSource s3 = new BookSource();
        s3.bookSourceUrl = "https://c.example";
        List<ExploreCategories.Entry> entries = Arrays.asList(
                new ExploreCategories.Entry(s1, new SourceEngine.ExploreKind("玄幻", "/a")),
                new ExploreCategories.Entry(s2, new SourceEngine.ExploreKind("玄幻", "/b")),
                new ExploreCategories.Entry(s3, new SourceEngine.ExploreKind("玄幻", "/c")));
        ExploreAggregate.Pager pager = new ExploreAggregate.Pager(entries);
        check("初始全部存活且页码 1",
                pager.activeCount() == 3 && pager.pageAt(0) == 1 && !pager.allDone());
        pager.mark(0, 20, false);
        pager.mark(1, 0, false);   // 空页退出
        pager.mark(2, 0, true);    // 失败退出
        check("空页与失败源退出轮换",
                pager.activeCount() == 1 && pager.failedCount() == 1
                        && pager.emptiedCount() == 1);
        check("成功源页码推进", pager.pageAt(0) == 2);
        check("下一轮只剩存活源",
                pager.roundIndices().size() == 1 && pager.roundIndices().get(0) == 0);
        pager.mark(0, 0, false);
        check("全部退出判定到底", pager.allDone() && pager.roundIndices().isEmpty());
        pager.mark(0, 5, false);
        check("已退出源重复 mark 无效", pager.allDone() && pager.pageAt(0) == 2);

        if (failures > 0) {
            throw new AssertionError(failures + " checks failed");
        }
        System.out.println("ALL OK");
    }
}
