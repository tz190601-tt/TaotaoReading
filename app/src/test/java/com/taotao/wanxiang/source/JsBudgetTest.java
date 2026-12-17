package com.taotao.wanxiang.source;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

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

        RuleContext okCtx = new RuleContext(null);
        okCtx.jsBudgetEndMs = System.currentTimeMillis() + 60_000L;
        checkEq("预算充足时正常脚本返回", "ok",
                AnalyzeRule.getString(okCtx, doc, "@js:'ok'"));

        RuleContext budgetCtx = new RuleContext(null);
        budgetCtx.jsTimeoutMs = 10_000L;
        budgetCtx.jsBudgetEndMs = System.currentTimeMillis() + 300L;
        long t0 = System.currentTimeMillis();
        String r = AnalyzeRule.getString(budgetCtx, doc, busy);
        long elapsed = System.currentTimeMillis() - t0;
        checkEq("超预算忙循环返回空", "", r);
        check("忙循环在预算附近被掐断（实际 " + elapsed + "ms，应远小于单次超时 10s）",
                elapsed < 4000);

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
