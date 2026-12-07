package com.taotao.reading.source;

/**
 * SourceHealth 纯 JVM 自测：书源体检的状态判定与搜索过滤决策（v1.9.0）。
 * 覆盖：耗时正常/边界/慢判定、无响应判失效、搜索只跳失效源
 * （慢源不跳、无体检记录不跳）、落库代码往返与未知代码兜底。
 */
public class SourceHealthTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {
        // ---------- classify：耗时 → 状态 ----------
        check("快速响应 = 正常",
                SourceHealth.classify(true, 320) == SourceHealth.Status.OK);
        check("耗时恰等于阈值 3000 = 正常（严格大于才算慢）",
                SourceHealth.classify(true, SourceHealth.SLOW_THRESHOLD_MS)
                        == SourceHealth.Status.OK);
        check("耗时 3001 = 慢",
                SourceHealth.classify(true, SourceHealth.SLOW_THRESHOLD_MS + 1)
                        == SourceHealth.Status.SLOW);
        check("耗时 5900（未超探测超时）= 慢",
                SourceHealth.classify(true, 5900) == SourceHealth.Status.SLOW);
        check("耗时负数按不慢处理 = 正常",
                SourceHealth.classify(true, -5) == SourceHealth.Status.OK);

        // ---------- classify：无响应 → 失效 ----------
        check("无响应（耗时短）= 失效",
                SourceHealth.classify(false, 120) == SourceHealth.Status.DEAD);
        check("无响应（耗时长，超时）= 失效",
                SourceHealth.classify(false, 6000) == SourceHealth.Status.DEAD);

        // ---------- shouldSkipForSearch：只跳失效 ----------
        check("失效源跳过搜索",
                SourceHealth.shouldSkipForSearch(SourceHealth.Status.DEAD));
        check("慢源不跳过",
                !SourceHealth.shouldSkipForSearch(SourceHealth.Status.SLOW));
        check("正常源不跳过",
                !SourceHealth.shouldSkipForSearch(SourceHealth.Status.OK));
        check("无体检记录（UNKNOWN）不跳过",
                !SourceHealth.shouldSkipForSearch(SourceHealth.Status.UNKNOWN));
        check("null 状态不跳过",
                !SourceHealth.shouldSkipForSearch(null));

        // ---------- 落库代码往返 ----------
        check("代码往返 UNKNOWN", roundTrip(SourceHealth.Status.UNKNOWN));
        check("代码往返 OK", roundTrip(SourceHealth.Status.OK));
        check("代码往返 SLOW", roundTrip(SourceHealth.Status.SLOW));
        check("代码往返 DEAD", roundTrip(SourceHealth.Status.DEAD));
        check("落库默认值 0 = 未体检",
                SourceHealth.statusFromCode(0) == SourceHealth.Status.UNKNOWN);
        check("未知代码 99 按未体检处理（不误杀）",
                SourceHealth.statusFromCode(99) == SourceHealth.Status.UNKNOWN
                        && !SourceHealth.shouldSkipForSearch(
                                SourceHealth.statusFromCode(99)));
        check("负代码按未体检处理",
                SourceHealth.statusFromCode(-1) == SourceHealth.Status.UNKNOWN);
        check("codeOf(null) = 未体检代码",
                SourceHealth.codeOf(null) == SourceHealth.CODE_UNKNOWN);
        // 与搜索侧实际用法一致的组合：代码 → 状态 → 是否跳过
        check("代码 DEAD → 跳过",
                SourceHealth.shouldSkipForSearch(
                        SourceHealth.statusFromCode(SourceHealth.CODE_DEAD)));
        check("代码 SLOW → 不跳过",
                !SourceHealth.shouldSkipForSearch(
                        SourceHealth.statusFromCode(SourceHealth.CODE_SLOW)));

        System.out.println("SourceHealthTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static boolean roundTrip(SourceHealth.Status s) {
        return SourceHealth.statusFromCode(SourceHealth.codeOf(s)) == s;
    }

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL: " + name);
        }
    }
}
