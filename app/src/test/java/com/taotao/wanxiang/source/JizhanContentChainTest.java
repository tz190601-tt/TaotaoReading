package com.taotao.wanxiang.source;

import java.util.List;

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

        String legacyJson = "{\"code\":200,\"data\":{\"info\":{\"images\":{\"images\":["
                + "{\"url\":\"/hp/huoyingrenzhe/1/0_4650d53c41088d52ad28200d4984efa3.webp\"},"
                + "{\"url\":\"/hp/huoyingrenzhe/1/1_c2d9aa71a720c79450c9eadbd28e971e.webp\"},"
                + "{\"url\":\"/hp/huoyingrenzhe/1/2_82c9d0f13b7c493e2431db61a50320eb.webp\"},"
                + "{\"url\":\"/hp/huoyingrenzhe/1/3_3474236cb86199b63c4370d9e8cba4d2.webp\"},"
                + "{\"url\":\"/hp/huoyingrenzhe/1/4_aa1665b9e326d85f050234667498c4cb.webp\"}"
                + "]}}}}";
        Object legacyData = com.taotao.wanxiang.util.Json.parse(legacyJson);
        RuleContext ctx = new RuleContext(src);
        ctx.baseUrl = CHAPTER_URL;
        ctx.chapterUrl = CHAPTER_URL;

        List<String> noDot = AnalyzeRule.getStrings(ctx, legacyData,
                "$.data.info.images.images[*]url");
        List<String> withDot = AnalyzeRule.getStrings(ctx, legacyData,
                "$.data.info.images.images[*].url");
        check("[*]url 与 [*].url 提取一致", noDot.equals(withDot)
                && noDot.size() == 5
                && noDot.get(0).startsWith("/hp/huoyingrenzhe/1/0_"));

        String chained = AnalyzeRule.getString(ctx, legacyData, CONTENT_RULE);
        List<String> urls = ComicPages.extractUrlsFromText(chained, CHAPTER_URL);
        check("旧格式全链得到 5 图", urls.size() == 5);
        check("首图带 CDN 前缀与真实路径", urls.size() == 5 && urls.get(0).startsWith(
                "https://f40-1-4.g-mh.online/hp/huoyingrenzhe/1/0_4650d53c41088d52ad28200d4984efa3.webp"));
        check("图片带 Referer 选项（baseUrl）", urls.size() == 5
                && urls.get(0).contains("\"Referer\":\"" + CHAPTER_URL + "\""));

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
        Object v2Data = com.taotao.wanxiang.util.Json.parse(v2Json);
        String v2Out = AnalyzeRule.getString(ctx, v2Data, CONTENT_RULE);
        check("新格式加密串提取为 0 图",
                ComicPages.extractUrlsFromText(v2Out, CHAPTER_URL).isEmpty());

        String body410 = "{\"code\":410,\"msg\":\"Legacy chapter API is disabled. "
                + "Please use /api/v2/chapter/getinfo\",\"status\":false}";
        Object data410 = com.taotao.wanxiang.util.Json.parse(body410);
        String out410 = AnalyzeRule.getString(ctx, data410, CONTENT_RULE);
        check("410 响应提取为 0 图",
                ComicPages.extractUrlsFromText(out410, CHAPTER_URL).isEmpty());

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
