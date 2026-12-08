package com.taotao.reading.source;

import java.util.List;

/**
 * 吉站漫画正文链路离线复现（v2.2.9 诊断）：
 *
 * <p>真机症状：吉站目录已通（v2.2.7）、能进章节，但正文「加载失败」。
 * 2026-12-08 云端实拉定性：断点不在引擎——源 chapterUrl 指向的旧
 * 接口 {@code /api/chapter/getinfo} 已被上游下线（HTTP 410，
 * {@code Legacy chapter API is disabled}），响应里根本没有
 * {@code data.info.images}；新接口 {@code /api/v2/chapter/getinfo}
 * 的 {@code images.images} 改为加密串，须站点 chapter-decoder.js
 * 在浏览器内解码（已用站点解码器离线解出 192 图验证形态）。</p>
 *
 * <p>本测试守三件事：①旧格式样本（图片路径取自新接口解码出的真实
 * 路径、按旧格式组装）跑源 content 全链（JSONPath
 * {@code $.data.info.images.images[*]url} → 规则级 {@code <js>} →
 * {@link ComicPages#extractUrlsFromText}）能得到完整图片清单。
 * 离线复现中实证的第二个断点在此回归：JSONPath 前缀交给
 * {@code <js>} 的 result 此前只取首个命中（Legado 语义是多命中
 * 换行拼接），旧接口存活时每章只会出 1 图——已修
 * {@code AnalyzeRule.evalJsPrefixString} 对 JSON 前缀全量拼接；
 * {@code [*]url} 缺点写法本身与 {@code [*].url} 等价、无断点。
 * ②新格式真实样本（裁剪）与 410 真实响应
 * 在同一链路下提取为 0——复现真机断点；③{@code replaceRegex}
 * {@code ##.*base64.*} 不作用于漫画图片链（fetchComicImages 不调用
 * applySourceReplace），且其本身只删含 base64 的整行、不误杀图片行。</p>
 */
public final class JizhanContentChainTest {

    private static int failures = 0;

    private JizhanContentChainTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    /** 吉站源（聚合包 v7，customOrder 54）的 ruleContent.content 原文。 */
    private static final String CONTENT_RULE =
            "$.data.info.images.images[*]url\n"
            + "<js>\n"
            + "let newResult = result.split(\"\\n\").map(x => "
            + "\"https://f40-1-4.g-mh.online\" + x);\n"
            + "let headers = JSON.stringify({\"headers\":{\"Referer\":baseUrl}});\n"
            + "newResult.map(x => `<img src=\"${x},${headers}\">`).join(\"\\n\");\n"
            + "</js>";

    private static final String CHAPTER_URL =
            "https://api-get-v2.mgsearcher.com/api/chapter/getinfo?m=2304&c=1636583";

    public static void main(String[] args) throws Exception {
        BookSource src = BookSource.parse(
                "{\"bookSourceUrl\":\"https://manhuafree.com/\","
                + "\"bookSourceName\":\"吉站漫画\",\"bookSourceType\":2}");

        // ---------- 1) 旧格式样本跑全链 ----------
        // 图片路径为 2026-12-08 用站点解码器从新接口真实响应解出的
        // 前 5 条（/hp/huoyingrenzhe/1/…），按旧接口格式组装。
        String legacyJson = "{\"code\":200,\"data\":{\"info\":{\"images\":{\"images\":["
                + "{\"url\":\"/hp/huoyingrenzhe/1/0_4650d53c41088d52ad28200d4984efa3.webp\"},"
                + "{\"url\":\"/hp/huoyingrenzhe/1/1_c2d9aa71a720c79450c9eadbd28e971e.webp\"},"
                + "{\"url\":\"/hp/huoyingrenzhe/1/2_82c9d0f13b7c493e2431db61a50320eb.webp\"},"
                + "{\"url\":\"/hp/huoyingrenzhe/1/3_3474236cb86199b63c4370d9e8cba4d2.webp\"},"
                + "{\"url\":\"/hp/huoyingrenzhe/1/4_aa1665b9e326d85f050234667498c4cb.webp\"}"
                + "]}}}}";
        Object legacyData = com.taotao.reading.util.Json.parse(legacyJson);
        RuleContext ctx = new RuleContext(src);
        ctx.baseUrl = CHAPTER_URL;
        ctx.chapterUrl = CHAPTER_URL;

        // 1a) [*]url（缺点）与 [*].url 提取一致——排除 JSONPath 语义嫌疑
        List<String> noDot = AnalyzeRule.getStrings(ctx, legacyData,
                "$.data.info.images.images[*]url");
        List<String> withDot = AnalyzeRule.getStrings(ctx, legacyData,
                "$.data.info.images.images[*].url");
        check("[*]url 与 [*].url 提取一致", noDot.equals(withDot)
                && noDot.size() == 5
                && noDot.get(0).startsWith("/hp/huoyingrenzhe/1/0_"));

        // 1b) 全链：JSONPath → <js> 拼 CDN 前缀与 Referer → 提取图片清单
        String chained = AnalyzeRule.getString(ctx, legacyData, CONTENT_RULE);
        List<String> urls = ComicPages.extractUrlsFromText(chained, CHAPTER_URL);
        check("旧格式全链得到 5 图", urls.size() == 5);
        check("首图带 CDN 前缀与真实路径", urls.size() == 5 && urls.get(0).startsWith(
                "https://f40-1-4.g-mh.online/hp/huoyingrenzhe/1/0_4650d53c41088d52ad28200d4984efa3.webp"));
        check("图片带 Referer 选项（baseUrl）", urls.size() == 5
                && urls.get(0).contains("\"Referer\":\"" + CHAPTER_URL + "\""));

        // ---------- 2) 新格式真实样本（裁剪）→ 0 图（复现断点） ----------
        // 2026-12-08 实拉 /api/v2/chapter/getinfo 响应裁剪：images.images
        // 为加密串（此处截短，结构与原文一致），images.line=2。
        String v2Json = "{\"code\":200,\"data\":{\"info\":{\"mid\":\"2304\","
                + "\"title\":\"第01卷\",\"images\":{\"images\":\"J7rnzf8cT7PaN2va"
                + "PaQawbhbwTRnk2MsGOB3K2DqOLJmU39nzfkr42PngKlny2Rpw3wcxmP0wKAq"
                + "P29cw3Jo4_ksJj4oJzInR2zpLWgnCDB0NmPlNakaS_hcMjwck2vaNu8aMm5b"
                + "NfAbQiNbwnhaNnvmAmS0w_BmzrBtgLV3Az5nvX5hNjy3xDOqJ290zjBqAfz"
                + "qw3B3GmxbUjMp93U3CX9qCXwrkXTokTAsIjAqBvz0N7JbwfkctnxbA3Qb5a"
                + "hmN_8aR3Qa8uScy2knRehmA7RnkmQrI7AaTjwq92X0ablowG4pQ6ynkekrM"
                + "fBcwiG3AXMnQCx3Mj5bMKwrl2Q0wCx3GvK0QvPpMrApDzRnkTUo5iPbQWg"
                + "aJWTax3ObAbhcx-hmxfyb5mkbRqNbNjAbQnwmO7AbSeNb9Q==\","
                + "\"line\":2},\"id\":\"1636583\"}},\"status\":true}";
        Object v2Data = com.taotao.reading.util.Json.parse(v2Json);
        String v2Out = AnalyzeRule.getString(ctx, v2Data, CONTENT_RULE);
        check("新格式加密串提取为 0 图",
                ComicPages.extractUrlsFromText(v2Out, CHAPTER_URL).isEmpty());

        // ---------- 3) 旧接口 410 真实响应 → 0 图（真机实际拿到） ----------
        String body410 = "{\"code\":410,\"msg\":\"Legacy chapter API is disabled. "
                + "Please use /api/v2/chapter/getinfo\",\"status\":false}";
        Object data410 = com.taotao.reading.util.Json.parse(body410);
        String out410 = AnalyzeRule.getString(ctx, data410, CONTENT_RULE);
        check("410 响应提取为 0 图",
                ComicPages.extractUrlsFromText(out410, CHAPTER_URL).isEmpty());

        // ---------- 4) replaceRegex 不误杀 ----------
        String cleaned = SourceEngine.applySourceReplace(
                urls.isEmpty() ? "" : String.join("\n", urls), "##.*base64.*");
        check("replaceRegex 不删图片行", urls.size() == 5
                && cleaned.split("\n").length == 5);

        if (failures > 0) {
            System.out.println("JizhanContentChainTest FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("JizhanContentChainTest ALL PASS");
    }
}
