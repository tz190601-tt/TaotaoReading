package com.taotao.reading.data;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * DownloadLogic 的 JVM 自测（非单测框架，直接 javac/java 运行）。
 * 运行方式（在 app/src/main/java 目录下）：
 * javac -d /tmp/download-logic-test com/taotao/reading/data/DownloadLogic.java \
 *       com/taotao/reading/data/DownloadLogicTest.java
 * java -cp /tmp/download-logic-test com.taotao.reading.data.DownloadLogicTest
 * 全部断言通过打印 PASS 并以 0 退出；任一失败打印 FAIL 并以 1 退出。
 *
 * 覆盖 1.0.5 整本下载的纯逻辑：本地优先读取判定（已下载 > 缓存 > 网络）、
 * 待下载队列规划（跳过已下、断点续下）、进度与完成判定、失败章 CSV 往返。
 */
public final class DownloadLogicTest {

    private static int failures = 0;

    private DownloadLogicTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static void checkEquals(String name, Object expected, Object actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (!ok) {
            System.out.println("  expected: " + expected);
            System.out.println("  actual:   " + actual);
        }
        check(name, ok);
    }

    public static void main(String[] args) {
        // --- 本地优先读取判定 ---
        checkEquals("已下载+有缓存 → 用已下载",
                DownloadLogic.Source.DOWNLOADED, DownloadLogic.chooseSource(true, true));
        checkEquals("已下载+无缓存 → 用已下载",
                DownloadLogic.Source.DOWNLOADED, DownloadLogic.chooseSource(true, false));
        checkEquals("未下载+有缓存 → 用缓存",
                DownloadLogic.Source.CACHE, DownloadLogic.chooseSource(false, true));
        checkEquals("未下载+无缓存 → 走网络（缺章回退）",
                DownloadLogic.Source.NETWORK, DownloadLogic.chooseSource(false, false));

        // --- 待下载队列规划 ---
        checkEquals("全未下：队列为全部章节",
                Arrays.asList(0, 1, 2, 3), DownloadLogic.pending(4, new HashSet<Integer>()));
        Set<Integer> done = new HashSet<Integer>(Arrays.asList(0, 2));
        checkEquals("断点续下：跳过已下章节、保持升序",
                Arrays.asList(1, 3, 4), DownloadLogic.pending(5, done));
        checkEquals("全下完：队列为空",
                Arrays.asList(), DownloadLogic.pending(3, new HashSet<Integer>(Arrays.asList(0, 1, 2))));
        checkEquals("total=0：队列为空",
                Arrays.asList(), DownloadLogic.pending(0, null));
        checkEquals("done 为 null：按全未下处理",
                Arrays.asList(0, 1), DownloadLogic.pending(2, null));

        // --- 完成与进度 ---
        check("isComplete(10,10)", DownloadLogic.isComplete(10, 10));
        check("isComplete(10,11) 超额也算完成", DownloadLogic.isComplete(10, 11));
        check("!isComplete(10,9)", !DownloadLogic.isComplete(10, 9));
        check("!isComplete(0,0) 无章节不算完成", !DownloadLogic.isComplete(0, 0));
        checkEquals("percent(4,1)=25", 25, DownloadLogic.percent(4, 1));
        checkEquals("percent(3,1)=33", 33, DownloadLogic.percent(3, 1));
        checkEquals("percent(0,0)=0", 0, DownloadLogic.percent(0, 0));
        checkEquals("percent(10,15) 钳到 100", 100, DownloadLogic.percent(10, 15));

        // --- 失败章 CSV 往返 ---
        checkEquals("joinFailed 升序去重", "2,5,9",
                DownloadLogic.joinFailed(Arrays.asList(9, 2, 5, 2)));
        checkEquals("joinFailed 空列表", "", DownloadLogic.joinFailed(Arrays.asList()));
        checkEquals("joinFailed null", "", DownloadLogic.joinFailed(null));
        checkEquals("parseFailed 基本", Arrays.asList(2, 5, 9),
                DownloadLogic.parseFailed("9,2,5"));
        checkEquals("parseFailed 空串", Arrays.asList(), DownloadLogic.parseFailed(""));
        checkEquals("parseFailed null", Arrays.asList(), DownloadLogic.parseFailed(null));
        checkEquals("parseFailed 容忍坏片段", Arrays.asList(3, 7),
                DownloadLogic.parseFailed("3,x,,7,-1"));
        List<Integer> roundTrip = Arrays.asList(0, 4, 33, 128);
        checkEquals("CSV 往返一致", roundTrip,
                DownloadLogic.parseFailed(DownloadLogic.joinFailed(roundTrip)));

        // --- 失败汇总文案 ---
        checkEquals("failedSummary 空", "", DownloadLogic.failedSummary(Arrays.asList()));
        String s = DownloadLogic.failedSummary(Arrays.asList(4, 11));
        check("failedSummary 含章号（1 起）", s.contains("第 5 章") && s.contains("第 12 章"));

        if (failures > 0) {
            System.out.println("FAIL: " + failures + " 个断言失败");
            System.exit(1);
        }
        System.out.println("PASS");
    }
}
