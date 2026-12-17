package com.taotao.wanxiang.source;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.util.List;

public final class SpaceClassSelectorTest {

    private static int failures = 0;

    private SpaceClassSelectorTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static final String STUI_HTML =
            "<html><body>"
                    + "<ul class=\"stui-content__playlist clearfix\">"
                    + "<li><a href=\"/mangaread/47/1024.html\">第1话</a></li>"
                    + "<li><a href=\"/mangaread/47/1025.html\">第2话</a></li>"
                    + "<li><a href=\"/mangaread/47/1026.html\">第3话</a></li>"
                    + "</ul>"
                    + "<ul class=\"stui-content__playlist\">"
                    + "<li><a href=\"/other/1.html\">不应命中</a></li>"
                    + "</ul>"
                    + "<div class=\"wrap\"><span class=\"inner\">后代文本</span></div>"
                    + "</body></html>";

    public static void main(String[] args) {
        Document doc = Jsoup.parse(STUI_HTML, "https://18rouman.org/mangaread/47.html");

        List<Object> els = AnalyzeRule.getElements(doc,
                "class.stui-content__playlist clearfix@li@a");
        check("双类名目录条数=3", els.size() == 3);
        if (els.size() == 3) {
            check("首章名", "第1话".equals(AnalyzeRule.getString(els.get(0), "text")));
            check("首章址", "https://18rouman.org/mangaread/47/1024.html"
                    .equals(AnalyzeRule.getString(els.get(0), "href")));
        }

        check("单类名条数=4", AnalyzeRule.getElements(doc,
                "class.stui-content__playlist@li@a").size() == 4);

        List<Object> first = AnalyzeRule.getElements(doc,
                "class.stui-content__playlist clearfix.0@li@a");
        check("索引形态条数=3", first.size() == 3);

        List<Object> desc = AnalyzeRule.getElements(doc, ".wrap span");
        check("原生后代选择器", desc.size() == 1
                && "后代文本".equals(AnalyzeRule.getString(desc.get(0), "text")));

        List<Object> cssMode = AnalyzeRule.getElements(doc, "@css:.wrap .inner");
        check("@css: 后代语义不变", cssMode.size() == 1);

        Document d2 = Jsoup.parse(
                "<html><body><div class=\"col-lg-3 col-md-4 col-6 mb-2\">x</div>"
                        + "<div class=\"col-lg-3 col-md-4\">y</div></body></html>",
                "https://meitulu.me/");
        check("三类名只命中全带者", AnalyzeRule.getElements(d2,
                "class.col-lg-3 col-md-4 col-6").size() == 1);

        if (failures > 0) {
            System.out.println("SpaceClassSelectorTest FAILED: " + failures);
            System.exit(1);
        }
        System.out.println("SpaceClassSelectorTest ALL PASS");
    }
}
