package com.taotao.wanxiang.util;

import com.taotao.wanxiang.source.AnalyzeRule;
import com.taotao.wanxiang.source.BookSource;
import com.taotao.wanxiang.source.RuleContext;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

public final class V2324SourceFinalTest {

    private static int failures = 0;

    private V2324SourceFinalTest() {
    }

    private static void check(String name, boolean cond) {
        System.out.println((cond ? "ok - " : "FAIL - ") + name);
        if (!cond) failures++;
    }

    public static void main(String[] args) throws Exception {
        BookSource src = BookSource.parse(
                "{\"bookSourceUrl\":\"https://mangadex.org\",\"bookSourceName\":\"MangaDex\","
                        + "\"loginUrl\":\"function Show(){ var sorts=[[\\\"a\\\",\\\"b\\\",\\\"c\\\"]];"
                        + " var s = sorts.find(function(x){ return x[1]==='z'; })?. [0] || \\\"默认\\\";"
                        + " return s; } function buildQueryParams(){ return '&x=1'; }\"}");
        Document doc = Jsoup.parse("<html><body>x</body></html>", "https://mangadex.org/");
        RuleContext ctx = new RuleContext(src);
        String url = AnalyzeRule.getString(ctx, doc,
                "@js:eval(String(source.loginUrl));\n"
                        + "result = 'https://api.mangadex.org/manga?title=' + key + buildQueryParams();\n"
                        + "result;");
        check("eval(loginUrl) 内 ?. 不杀死 searchUrl",
                "https://api.mangadex.org/manga?title=&x=1".equals(url));

        BookSource src2 = BookSource.parse(
                "{\"bookSourceUrl\":\"https://m.bqg6.xyz\",\"bookSourceName\":\"笔趣阁80\"}");
        Document info = Jsoup.parse(
                "<html><body><div class=\"ablum_read\"><span><a href=\"/wapbook-844/\">查看目录</a></span></div>"
                        + "<div class=\"page\"><a href=\"/wapbook-844_2_1/\">下一页</a></div></body></html>",
                "https://m.bqg6.xyz/info-844/");
        RuleContext ctx2 = new RuleContext(src2);
        String tocUrl = AnalyzeRule.getString(ctx2, info, "text.查看目录@href");
        check("text.查看目录@href 解析", "https://m.bqg6.xyz/wapbook-844/".equals(tocUrl));
        String nextUrl = AnalyzeRule.getString(ctx2, info, "text.下一页@href");
        check("text.下一页@href 解析", "https://m.bqg6.xyz/wapbook-844_2_1/".equals(nextUrl));

        if (failures > 0) throw new AssertionError(failures + " checks failed");
        System.out.println("V2324SourceFinalTest PASS");
    }
}
