package com.taotao.wanxiang.source;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

public final class LegadoMultiAttrJsTest {

    private static int failures;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "ok - " : "FAIL - ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        Document doc = Jsoup.parse("<div>"
                + "<img class=\"site-reader__image\" data-page-image-url=\"https://img/1.jpg\">"
                + "<img class=\"site-reader__image\" data-page-image-url=\"https://img/2.jpg\">"
                + "<img class=\"site-reader__image\" data-page-image-url=\"https://img/3.jpg\">"
                + "</div>");
        String rule = "class.site-reader__image@data-page-image-url@js:\n"
                + "result.split('\\n').map(x=>`<img src=\"${x}\">`).join('\\n');";
        String html = AnalyzeRule.getString(doc, rule);
        check("三张图全部进入 JS 入参", count(html, "<img src=") == 3);
        check("第一张图保留", html.contains("https://img/1.jpg"));
        check("中间图保留", html.contains("https://img/2.jpg"));
        check("末张图保留", html.contains("https://img/3.jpg"));
        if (failures > 0) throw new AssertionError(failures + " 项失败");
        System.out.println("LegadoMultiAttrJsTest ALL PASS");
    }

    private static int count(String text, String needle) {
        int n = 0;
        int pos = 0;
        while ((pos = text.indexOf(needle, pos)) >= 0) {
            n++;
            pos += needle.length();
        }
        return n;
    }
}
