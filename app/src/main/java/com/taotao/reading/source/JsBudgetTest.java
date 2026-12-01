package com.taotao.reading.source;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

/**
 * 单源 JS 累计预算（RuleContext.jsBudgetEndMs）的 JVM 自测（1.0.1 新增）。
 *
 * <p>背景：单次 JS 求值超时（jsTimeoutMs）每次求值都重置，一个源几十条
 * 字段级 @js 规则可连跑数分钟。累计预算让整个操作的 JS 总时长封顶：
 * 本测试验证预算 300ms 时，一段约需数秒的忙循环会被在预算附近掐断
 * （而不是等单次 10 秒超时），且预算充足时正常脚本不受影响。</p>
 *
 * 全部断言通过打印 PASS 并以 0 退出；任一失败打印 FAIL 并以 1 退出。
 */
public final class JsBudgetTest {

    private static int failures = 0;

    private JsBudgetTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok   - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static void checkEq(String name, Object expected, Object actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (!ok) {
            System.out.println("     expected: " + expected);
            System.out.println("     actual  : " + actual);
        }
        check(name, ok);
    }

    public static void main(String[] args) {
        Document doc = Jsoup.parse("<div class=\"item\"><a>书名</a></div>");
        String busy = "@js:var s=0; for (var i=0;i<80000000;i++){ s+=i; } ''+s";

        // 预算充足：正常脚本照常返回
        RuleContext okCtx = new RuleContext(null);
        okCtx.jsBudgetEndMs = System.currentTimeMillis() + 60_000L;
        checkEq("预算充足时正常脚本返回", "ok",
                AnalyzeRule.getString(okCtx, doc, "@js:'ok'"));

        // 预算 300ms：忙循环应被累计预算掐断（单次超时是 10 秒，若预算不生效会跑到 10 秒）
        RuleContext budgetCtx = new RuleContext(null);
        budgetCtx.jsTimeoutMs = 10_000L;
        budgetCtx.jsBudgetEndMs = System.currentTimeMillis() + 300L;
        long t0 = System.currentTimeMillis();
        String r = AnalyzeRule.getString(budgetCtx, doc, busy);
        long elapsed = System.currentTimeMillis() - t0;
        checkEq("超预算忙循环返回空", "", r);
        check("忙循环在预算附近被掐断（实际 " + elapsed + "ms，应远小于单次超时 10s）",
                elapsed < 4000);

        // 预算耗尽后，后续求值立即超时而不是每条再给 10 秒
        long t1 = System.currentTimeMillis();
        String r2 = AnalyzeRule.getString(budgetCtx, doc, busy);
        long elapsed2 = System.currentTimeMillis() - t1;
        checkEq("预算耗尽后再次求值仍返回空", "", r2);
        check("预算耗尽后求值快速放弃（实际 " + elapsed2 + "ms）", elapsed2 < 4000);

        if (failures > 0) {
            System.out.println("FAIL (" + failures + ")");
            System.exit(1);
        }
        System.out.println("PASS");
    }
}
