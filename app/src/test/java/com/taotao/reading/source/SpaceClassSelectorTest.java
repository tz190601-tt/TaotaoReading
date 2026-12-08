package com.taotao.reading.source;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.util.List;

/**
 * class. 简写多类名（空格分隔）语义自测（v2.3.0）：
 * Legado 里 class. 后照抄 HTML class 属性值，多类名同挂一个元素，
 * 须转 .a.b 复合类选择器；旧实现拼成 ".a b" 被 jsoup 当后代选择器
 * （找 &lt;b&gt; 标签）恒落空，stui/Maccms 模板书源目录/搜索恒为空
 * （真机实证：肉肉漫画 18rouman 章节链接 335 条、引擎提取 0）。
 */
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

        // 1) 双类名步 + 链式 @li@a：只命中同时带两类的 ul 下的章节
        List<Object> els = AnalyzeRule.getElements(doc,
                "class.stui-content__playlist clearfix@li@a");
        check("双类名目录条数=3", els.size() == 3);
        if (els.size() == 3) {
            check("首章名", "第1话".equals(AnalyzeRule.getString(els.get(0), "text")));
            check("首章址", "https://18rouman.org/mangaread/47/1024.html"
                    .equals(AnalyzeRule.getString(els.get(0), "href")));
        }

        // 2) 单类名行为不变
        check("单类名条数=4", AnalyzeRule.getElements(doc,
                "class.stui-content__playlist@li@a").size() == 4);

        // 3) 尾部索引挂在第二类名 token 上：class.x y.0 取第一组
        List<Object> first = AnalyzeRule.getElements(doc,
                "class.stui-content__playlist clearfix.0@li@a");
        check("索引形态条数=3", first.size() == 3);

        // 4) 非 class. 步的空格仍是 CSS 后代语义，不被误改
        List<Object> desc = AnalyzeRule.getElements(doc, ".wrap span");
        check("原生后代选择器", desc.size() == 1
                && "后代文本".equals(AnalyzeRule.getString(desc.get(0), "text")));

        // 5) @css: 模式空格语义不变（后代）
        List<Object> cssMode = AnalyzeRule.getElements(doc, "@css:.wrap .inner");
        check("@css: 后代语义不变", cssMode.size() == 1);

        // 6) 三类名（美图网形态 class.col-lg-3 col-md-4 col-6）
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
