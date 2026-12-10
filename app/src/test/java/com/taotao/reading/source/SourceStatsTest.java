package com.taotao.reading.source;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * v2.3.16 漫画根治 D 包第 3 件回归：真机四环健康统计的纯逻辑——
 * 记账（成功清零连续失败）、失败分型（与 A3 的 EMPTY/INVALID/
 * 网络口径对齐）、序列化往返、不健康判定、换源候选健康排序、
 * 搜索结果健康折叠，及引擎观察者钩子的旁路契约（观察者抛异常
 * 不得带崩抓取出口）。
 */
public final class SourceStatsTest {

    private static int failures = 0;

    private SourceStatsTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static SourceStats.Record recordWith(SourceStats.Ring ring, int consec) {
        SourceStats.Record r = new SourceStats.Record();
        for (int i = 0; i < consec; i++) {
            r.record(ring, false, SourceStats.FailKind.NETWORK, System.currentTimeMillis() + i);
        }
        return r;
    }

    public static void main(String[] args) throws Exception {
        // ---------- 记账口径 ----------
        SourceStats.Record r = new SourceStats.Record();
        check("新记录无数据", !r.hasData());
        r.record(SourceStats.Ring.CONTENT, false, SourceStats.FailKind.INVALID, 100L);
        r.record(SourceStats.Ring.CONTENT, false, SourceStats.FailKind.INVALID, 200L);
        check("失败计数", r.failCount(SourceStats.Ring.CONTENT) == 2);
        check("连续失败计数", r.consecFail(SourceStats.Ring.CONTENT) == 2);
        check("最近分型", r.lastKind(SourceStats.Ring.CONTENT) == SourceStats.FailKind.INVALID);
        check("最近时间", r.lastAt(SourceStats.Ring.CONTENT) == 200L);
        r.record(SourceStats.Ring.CONTENT, true, null, 300L);
        check("成功清零连续失败", r.consecFail(SourceStats.Ring.CONTENT) == 0);
        check("成功计数", r.okCount(SourceStats.Ring.CONTENT) == 1);
        check("成功率", Math.abs(r.successRate(SourceStats.Ring.CONTENT) - 1.0 / 3) < 1e-9);
        check("无记录环成功率未知", r.successRate(SourceStats.Ring.SEARCH) == -1);
        check("正文健康分用正文环", Math.abs(r.contentScore() - 1.0 / 3) < 1e-9);
        SourceStats.Record tocOnly = new SourceStats.Record();
        tocOnly.record(SourceStats.Ring.TOC, true, null, 1L);
        tocOnly.record(SourceStats.Ring.TOC, false, SourceStats.FailKind.NETWORK, 2L);
        check("正文无记录退目录环", Math.abs(tocOnly.contentScore() - 0.5) < 1e-9);
        check("全无记录中性分", Math.abs(new SourceStats.Record().contentScore() - 0.5) < 1e-9);

        // ---------- 失败分型 ----------
        check("null 异常为 NONE", SourceStats.classify(null) == SourceStats.FailKind.NONE);
        check("EMPTY 分型", SourceStats.classify(SourceEngine.emptyData("x"))
                == SourceStats.FailKind.EMPTY);
        check("INVALID 分型", SourceStats.classify(SourceEngine.invalidData("x"))
                == SourceStats.FailKind.INVALID);
        check("裸 IOException 为 NETWORK", SourceStats.classify(new IOException("boom"))
                == SourceStats.FailKind.NETWORK);
        check("包装 IOException 为 NETWORK", SourceStats.classify(
                new Exception("wrap", new IOException("boom"))) == SourceStats.FailKind.NETWORK);
        check("包装分型异常优先于网络", SourceStats.classify(new Exception("wrap",
                SourceEngine.invalidData("x"))) == SourceStats.FailKind.INVALID);
        check("其他异常为 OTHER", SourceStats.classify(new IllegalStateException("x"))
                == SourceStats.FailKind.OTHER);
        BookSource loginSrc = BookSource.parse(
                "{\"bookSourceUrl\":\"https://example.com\",\"bookSourceName\":\"登录源\"}");
        check("登录拦截为 OTHER", SourceStats.classify(
                new SourceEngine.LoginRequiredException(loginSrc, "搜索", 401))
                == SourceStats.FailKind.OTHER);

        // ---------- 序列化往返 ----------
        SourceStats.Record orig = new SourceStats.Record();
        orig.record(SourceStats.Ring.SEARCH, true, null, 111L);
        orig.record(SourceStats.Ring.TOC, false, SourceStats.FailKind.EMPTY, 222L);
        orig.record(SourceStats.Ring.TOC, false, SourceStats.FailKind.EMPTY, 333L);
        orig.record(SourceStats.Ring.CONTENT, true, null, 444L);
        SourceStats.Record back = SourceStats.parse(SourceStats.serialize(orig));
        check("往返搜索环", back.okCount(SourceStats.Ring.SEARCH) == 1
                && back.lastAt(SourceStats.Ring.SEARCH) == 111L);
        check("往返目录环", back.failCount(SourceStats.Ring.TOC) == 2
                && back.consecFail(SourceStats.Ring.TOC) == 2
                && back.lastKind(SourceStats.Ring.TOC) == SourceStats.FailKind.EMPTY);
        check("往返正文环", back.okCount(SourceStats.Ring.CONTENT) == 1);
        check("坏串回空记录", !SourceStats.parse("garbage;;").hasData()
                && !SourceStats.parse(null).hasData() && !SourceStats.parse("").hasData());
        check("null 记录序列化可回读", !SourceStats.parse(SourceStats.serialize(null)).hasData());

        // ---------- 不健康判定 ----------
        check("正文连败 2 次不判", !SourceStats.isUnhealthy(
                recordWith(SourceStats.Ring.CONTENT, 2)));
        check("正文连败 3 次判不健康", SourceStats.isUnhealthy(
                recordWith(SourceStats.Ring.CONTENT, 3)));
        check("目录连败 3 次判不健康", SourceStats.isUnhealthy(
                recordWith(SourceStats.Ring.TOC, 3)));
        check("搜索连败不参与判定", !SourceStats.isUnhealthy(
                recordWith(SourceStats.Ring.SEARCH, 9)));
        check("null 记录不判", !SourceStats.isUnhealthy(null));
        SourceStats.Record recovered = recordWith(SourceStats.Ring.CONTENT, 3);
        recovered.record(SourceStats.Ring.CONTENT, true, null, 9999L);
        check("成功后恢复健康", !SourceStats.isUnhealthy(recovered));

        // ---------- 换源候选健康排序 ----------
        SearchBook bBad = new SearchBook();
        bBad.name = "火影忍者";
        bBad.sourceUrl = "https://bad.example";
        SearchBook bGood = new SearchBook();
        bGood.name = "火影忍者";
        bGood.sourceUrl = "https://good.example";
        SearchBook bNew = new SearchBook();
        bNew.name = "火影忍者";
        bNew.sourceUrl = "https://new.example";
        Map<String, SourceStats.Record> stats = new HashMap<String, SourceStats.Record>();
        stats.put("https://bad.example", recordWith(SourceStats.Ring.CONTENT, 3));
        SourceStats.Record good = new SourceStats.Record();
        good.record(SourceStats.Ring.CONTENT, true, null, 1L);
        good.record(SourceStats.Ring.CONTENT, true, null, 2L);
        stats.put("https://good.example", good);
        List<SourceChanger.Scored> cands = new ArrayList<SourceChanger.Scored>(Arrays.asList(
                new SourceChanger.Scored(bBad, 90),
                new SourceChanger.Scored(bNew, 80),
                new SourceChanger.Scored(bGood, 70)));
        SourceStats.orderByHealth(cands, stats);
        check("不健康候选沉底", cands.get(2).book == bBad);
        check("健康分高者优先于无记录", cands.get(0).book == bGood
                && cands.get(1).book == bNew);

        // ---------- 搜索折叠 ----------
        SearchBook r1 = new SearchBook();
        r1.name = "甲";
        r1.sourceUrl = "https://good.example";
        SearchBook r2 = new SearchBook();
        r2.name = "乙";
        r2.sourceUrl = "https://bad.example";
        SearchBook r3 = new SearchBook();
        r3.name = "丙";
        r3.sourceUrl = "https://new.example";
        List<SearchBook> results = new ArrayList<SearchBook>(Arrays.asList(r1, r2, r3));
        int demoted = SourceStats.demoteUnhealthy(results, stats);
        check("折叠计数", demoted == 1);
        check("折叠后顺序稳定分段", results.get(0) == r1 && results.get(1) == r3
                && results.get(2) == r2);
        check("折叠标记", r2.healthDemoted && !r1.healthDemoted && !r3.healthDemoted);
        int demoted2 = SourceStats.demoteUnhealthy(results, new HashMap<String, SourceStats.Record>());
        check("无统计时不折叠且清标记", demoted2 == 0 && !r2.healthDemoted);

        // ---------- 引擎观察者旁路契约 ----------
        final List<String> seen = new ArrayList<String>();
        SourceEngine.setFetchObserver((url, ring, success, kind) ->
                seen.add(url + "|" + ring + "|" + success + "|" + kind));
        BookSource src = BookSource.parse(
                "{\"bookSourceUrl\":\"https://obs.example\",\"bookSourceName\":\"观察源\"}");
        SourceEngine.notifyFetch(src, SourceStats.Ring.TOC, true, null);
        SourceEngine.notifyFetch(src, SourceStats.Ring.CONTENT, false,
                SourceEngine.invalidData("x"));
        check("观察者收到成功事件", seen.size() == 2
                && seen.get(0).equals("https://obs.example|TOC|true|NONE"));
        check("观察者收到分型失败事件", seen.get(1).equals(
                "https://obs.example|CONTENT|false|INVALID"));
        SourceEngine.setFetchObserver((url, ring, success, kind) -> {
            throw new RuntimeException("observer boom");
        });
        boolean propagated = false;
        try {
            SourceEngine.notifyFetch(src, SourceStats.Ring.SEARCH, true, null);
        } catch (Throwable t) {
            propagated = true;
        }
        check("观察者异常不外抛", !propagated);
        SourceEngine.setFetchObserver(null);
        SourceEngine.notifyFetch(src, SourceStats.Ring.SEARCH, true, null);
        check("无观察者静默跳过", seen.size() == 2);

        if (failures > 0) {
            System.out.println("SourceStatsTest FAILED: " + failures);
            System.exit(1);
        }
        System.out.println("SourceStatsTest ALL PASS");
    }
}
