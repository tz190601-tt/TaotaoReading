package com.taotao.wanxiang.util;

import com.taotao.wanxiang.source.AnalyzeRule;
import com.taotao.wanxiang.source.BookSource;
import com.taotao.wanxiang.source.RuleContext;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

public final class V2322ComicSourceTest {

    private static int failures = 0;

    private V2322ComicSourceTest() {
    }

    private static void check(String name, boolean cond) {
        System.out.println((cond ? "ok - " : "FAIL - ") + name);
        if (!cond) failures++;
    }

    public static void main(String[] args) throws Exception {
        String encoded = Http.encodeUrlForRequest(
                "http://mhpic.zymkcdn.com/comic/F/凤逆天下/第1话F2_131600/1.jpg-zymk.high.webp");
        check("图片 URL 中文路径百分号编码",
                encoded.contains("%E5%87%A4%E9%80%86%E5%A4%A9%E4%B8%8B")
                        && encoded.contains("%E7%AC%AC1%E8%AF%9D"));
        check("已编码 URL 不二次编码",
                Http.encodeUrlForRequest("https://x.com/a%20b.jpg?k=%E7%81%AB")
                        .equals("https://x.com/a%20b.jpg?k=%E7%81%AB"));
        check("空格编码", Http.encodeUrlForRequest("https://x.com/a b.jpg")
                .equals("https://x.com/a%20b.jpg"));

        BookSource src = BookSource.parse(
                "{\"bookSourceUrl\":\"http://qiman51.com\",\"bookSourceName\":\"奇漫屋\","
                        + "\"bookSourceComment\":\"v=source.getVariable()\\n"
                        + "v==\\\"\\\"||v==null?((v=\\\"http://qmanwu.com\\\"),source.setVariable(v)):\\\"\\\"\"}");
        check("bookSourceComment 被解析", src.bookSourceComment.contains("qmanwu.com"));

        Document doc = Jsoup.parse("<html><body>x</body></html>", "http://qiman51.com/");
        RuleContext ctx = new RuleContext(src);
        String url = AnalyzeRule.getString(ctx, doc,
                "@js:eval(String(source.bookSourceComment));\nv+\"/spotlight/?keyword=\"+key");
        check("奇漫屋式 eval comment 得到搜索 URL",
                "http://qmanwu.com/spotlight/?keyword=".equals(url));

        RuleContext ctx2 = new RuleContext(src);
        String again = AnalyzeRule.getString(ctx2, doc,
                "@js:source.getVariable()");
        check("getVariable() 无参读回源变量", "http://qmanwu.com".equals(again));

        if (failures > 0) throw new AssertionError(failures + " checks failed");
        System.out.println("V2322ComicSourceTest PASS");
    }
}
