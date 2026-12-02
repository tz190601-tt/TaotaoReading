package com.taotao.reading.source;

import com.taotao.reading.util.IntroCleaner;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

/**
 * 模板嵌规则 {@code {{@@…}}} 的 JVM 自测（v1.0.7 新增）。
 * 背景：笔趣阁132 的 ruleBookInfo.intro 是 Legado 模板——
 * 「🔔 更新时间：{{@@[property="og:novel:update_time"]@content}}⏎
 *   📂 内容简介：{{@@[property="og:description"]@content}}##…」，
 * 旧实现把 {{…}} 一律当 JS 求值，{{@@…}} 必然失败变空串，详情页简介
 * 只剩两个标签（tao 真机截图实证）。本测试断言嵌规则能取到真实值，
 * 且与 IntroCleaner 串起来后详情简介只剩正文。
 * 全部断言通过打印 PASS 并以 0 退出；任一失败以 1 退出。
 */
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

    /** 与笔趣阁132 完全同形态的 intro 模板规则（含尾部 ## 净化段）。 */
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

        // 1) 模板嵌规则：两个占位都取到真实值（旧实现全空）
        String intro = AnalyzeRule.getString(ctx, doc, INTRO_TEMPLATE);
        check("模板含更新时间值", intro.contains("2026-12-01 08:30:00"));
        check("模板含简介正文", intro.contains("福贵的一生，苦难的一生。"));

        // 2) 模板 + IntroCleaner 串联（详情页实际管线）：只剩正文
        String cleaned = IntroCleaner.clean(AnalyzeRule.stripHtml(intro));
        checkEquals("清洗后只剩简介正文", "福贵的一生，苦难的一生。", cleaned);

        // 3) 整段 {{@@…}} 规则
        checkEquals("整段嵌规则", "活着",
                AnalyzeRule.getString(ctx, doc,
                        "{{@@[property=\"og:novel:book_name\"]@content}}"));

        // 4) 普通 {{JS}} 模板不受影响
        checkEquals("JS 模板仍可用", "pre-活着",
                AnalyzeRule.getString(ctx, doc,
                        "pre-{{result = '活着'}}"));

        // 5) 元信息缺失时嵌规则为空、清洗后为空（详情页将显示「暂无简介」）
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
