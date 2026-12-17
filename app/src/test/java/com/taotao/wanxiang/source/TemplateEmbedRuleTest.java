package com.taotao.wanxiang.source;

import com.taotao.wanxiang.util.IntroCleaner;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

public final class TemplateEmbedRuleTest {

    private static int failures = 0;

    private TemplateEmbedRuleTest() {}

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

    private static final String DETAIL_HTML =
            "<html><head>"
                    + "<meta property=\"og:novel:update_time\" content=\"2026-12-01 08:30:00\">"
                    + "<meta property=\"og:description\" content=\"福贵的一生，苦难的一生。\">"
                    + "<meta property=\"og:novel:book_name\" content=\"活着\">"
                    + "</head><body></body></html>";

    private static final String INTRO_TEMPLATE =
            "🔔 更新时间：{{@@[property=\"og:novel:update_time\"]@content}}\n"
                    + "📂 内容简介：{{@@[property=\"og:description\"]@content}}"
                    + "##(^|[。！？]+[”」）】]?)##$1<br>";

    public static void main(String[] args) {
        BookSource src = new BookSource();
        src.bookSourceUrl = "https://example.com/";
        src.bookSourceName = "模板测试源";
        RuleContext ctx = new RuleContext(src);
        ctx.baseUrl = src.bookSourceUrl;
        Document doc = Jsoup.parse(DETAIL_HTML, src.bookSourceUrl);

        String intro = AnalyzeRule.getString(ctx, doc, INTRO_TEMPLATE);
        check("模板含更新时间值", intro.contains("2026-12-01 08:30:00"));
        check("模板含简介正文", intro.contains("福贵的一生，苦难的一生。"));

        String cleaned = IntroCleaner.clean(AnalyzeRule.stripHtml(intro));
        checkEquals("清洗后只剩简介正文", "福贵的一生，苦难的一生。", cleaned);

        checkEquals("整段嵌规则", "活着",
                AnalyzeRule.getString(ctx, doc,
                        "{{@@[property=\"og:novel:book_name\"]@content}}"));

        checkEquals("JS 模板仍可用", "pre-活着",
                AnalyzeRule.getString(ctx, doc,
                        "pre-{{result = '活着'}}"));

        Document bare = Jsoup.parse("<html><head></head><body></body></html>",
                src.bookSourceUrl);
        String emptyIntro = AnalyzeRule.getString(ctx, bare, INTRO_TEMPLATE);
        checkEquals("无元信息时清洗为空", "",
                IntroCleaner.clean(AnalyzeRule.stripHtml(emptyIntro)));

        if (failures > 0) {
            System.out.println("TemplateEmbedRuleTest FAIL: " + failures);
            System.exit(1);
        }
        System.out.println("TemplateEmbedRuleTest PASS");
    }
}
