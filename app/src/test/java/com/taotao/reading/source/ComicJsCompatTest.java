package com.taotao.reading.source;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/**
 * 漫画源 JS 兼容回归（v2.2.4 诊断修复）：
 *
 * <p>1) 整页 {@code <js>}/{@code @js:} 规则里 result 必须是页面 HTML 字符串
 * （Legado 语义）。吉站漫画 ruleBookInfo.tocUrl 用 result.match 取 data-mid
 * 拼 API 地址、dm5 系 ruleContent 用 result.match 解包图片表——此前 App 传
 * jsoup Document 的 Java 包装，result.match 不存在、JS 异常被吞，两处
 * 静默为空（真机表现为吉站目录为空、dm5 系正文图片为空）。
 *
 * <p>2) 逐项 Element 的字段级 JS 仍须拿到 jsoup 对象（酸奶漫画 isVip 用
 * result.select('img').hasClass(...)），不能被 1) 的字符串化误伤。
 *
 * <p>3) java.ajax 的 Legado URL 选项后缀（url,{method/body/headers/charset}）
 * 必须能被拆解——酷酷追漫正文靠它 POST 图片接口。
 */
public final class ComicJsCompatTest {

    private static int failures = 0;

    private ComicJsCompatTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    public static void main(String[] args) {
        BookSource src = BookSource.parse(
                "{\"bookSourceUrl\":\"https://example.com\",\"bookSourceName\":\"t\"}");

        // 1) 整页 <js> 对 result 做字符串匹配（吉站 tocUrl 同构脚本）
        String html = "<html><body><div data-mid=\"1234567\"></div></body></html>";
        Document doc = Jsoup.parse(html, "https://manhuafree.com/manga/1");
        RuleContext ctx = new RuleContext(src);
        ctx.baseUrl = "https://manhuafree.com/manga/1";
        String tocRule = "<js>\n"
                + "let p = result.match(/data-mid=\\\"(.*?)\\\"/);\n"
                + "if (p) {\n"
                + "  url = \"https://api.example.com/api/manga/get?mid=\" + p[1]"
                + " + \"&mode=all\";\n"
                + "}\n"
                + "url;\n"
                + "</js>";
        String tocUrl = AnalyzeRule.getString(ctx, doc, tocRule);
        check("整页JS result.match 取 data-mid",
                "https://api.example.com/api/manga/get?mid=1234567&mode=all".equals(tocUrl));

        // 2) 整页 @js 对 result 做字符串匹配（dm5 系 content 同构机制）
        String chapterHtml = "<html><head></head><body>"
                + "<script>var newImgs=[\"https://img.example.com/1.jpg\"];</script>"
                + "</body></html>";
        Document chapterDoc = Jsoup.parse(chapterHtml, "https://m.example.com/ch1/");
        RuleContext ctx2 = new RuleContext(src);
        ctx2.baseUrl = "https://m.example.com/ch1/";
        String picked = AnalyzeRule.getString(ctx2, chapterDoc,
                "@js:var m = result.match(/newImgs=\\[(.*?)\\]/); m ? m[1] : '';");
        check("整页@js result.match 取脚本变量", picked.contains("img.example.com/1.jpg"));

        // 2b) 整页 result 的 jsoup 语义不能被字符串化误伤（既有约定）
        Document nameDoc = Jsoup.parse(
                "<html><body><span class=\"name\">斗破苍穹</span></body></html>",
                "https://example.com/");
        RuleContext ctx2b = new RuleContext(src);
        String bySelect = AnalyzeRule.getString(ctx2b, nameDoc,
                "@js:result.select('.name').text() + '!'");
        check("整页JS result.select 仍可用", "斗破苍穹!".equals(bySelect));

        // 3) 逐项 Element 的 JS 仍拿到 jsoup 对象（isVip 同构脚本）
        Document listDoc = Jsoup.parse(
                "<ul><li><img class=\"detail-list-lock\"></li></ul>",
                "https://m.example.com/");
        Element li = listDoc.selectFirst("li");
        RuleContext ctx3 = new RuleContext(src);
        String vip = AnalyzeRule.getString(ctx3, li,
                "@js:var vip_bool = result.select('img').hasClass('detail-list-lock');\n"
                        + "vip_bool;");
        check("逐项JS result.select 仍可用", "true".equals(vip));

        // 4) java.ajax 的 URL 选项后缀可拆解（酷酷追漫同构串）
        String ajaxArg = "http://cn.kukuc.cc/api/comic/read/pics,"
                + "{\"method\":\"POST\",\"body\":\"id=559271&aid=286&offset=0&limit=5\","
                + "\"headers\":{\"X-Requested-With\":\"XMLHttpRequest\","
                + "\"Content-Type\":\"application/x-www-form-urlencoded; charset=UTF-8\"},"
                + "\"charset\":\"utf-8\"}";
        CharsetDecider.UrlOptions opt = CharsetDecider.parseUrlOptions(ajaxArg);
        check("ajax选项 url 已剥离",
                "http://cn.kukuc.cc/api/comic/read/pics".equals(opt.url));
        check("ajax选项 method=POST", "POST".equals(opt.method));
        check("ajax选项 body 完整",
                opt.body != null && opt.body.contains("id=559271")
                        && opt.body.contains("aid=286"));
        check("ajax选项 headers 完整",
                "XMLHttpRequest".equals(opt.headers.get("X-Requested-With")));
        check("ajax选项 charset", "utf-8".equals(opt.charset));

        if (failures > 0) {
            System.out.println("ComicJsCompatTest FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("ComicJsCompatTest ALL PASS");
    }
}
