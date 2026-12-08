package com.taotao.reading.source;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.util.List;

/**
 * Legado 尾部排除索引回归：class.site-selector@option!0
 * 先选 option，再排除第一个占位项。漫畫狗书目录规则使用该写法。
 */
public final class LegadoExcludeIndexTest {

    private static int failures;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "ok - " : "FAIL - ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        Document doc = Jsoup.parse("<select class=\"site-selector\">"
                + "<option selected disabled>Select chapter</option>"
                + "<option value=\"https://example.com/ch1\">第1话</option>"
                + "<option value=\"https://example.com/ch2\">第2话</option>"
                + "</select>");

        List<Object> filtered = AnalyzeRule.getElements(
                doc, "class.site-selector@option!0");
        check("排除第 0 个占位项", filtered.size() == 2);
        check("排除后从真实第 1 话开始", "第1话".equals(
                AnalyzeRule.getString(filtered.get(0), "text")));
        check("排除后末项为第 2 话", "第2话".equals(
                AnalyzeRule.getString(filtered.get(1), "text")));
        check("排除规则尾接属性提取", "https://example.com/ch1".equals(
                AnalyzeRule.getString(doc, "class.site-selector@option!0@value")));
        check("正向 .1 索引语义不变", "https://example.com/ch1".equals(
                AnalyzeRule.getString(doc, "class.site-selector@option.1@value")));

        if (failures > 0) throw new AssertionError(failures + " 项失败");
        System.out.println("LegadoExcludeIndexTest ALL PASS");
    }
}
