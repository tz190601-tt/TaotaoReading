package com.taotao.wanxiang.video;

public class CmsUrlBuilderTest {

    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    public static void main(String[] args) {
        check("no query uses ?", "https://a.com/api?ac=list".equals(
                CmsUrlBuilder.build("https://a.com/api", "ac", "list")));
        check("existing query uses &", "https://a.com/api?x=1&ac=list&pg=2".equals(
                CmsUrlBuilder.build("https://a.com/api?x=1", "ac", "list", "pg", "2")));
        check("keyword encoded", CmsUrlBuilder.build("https://a.com/api",
                "ac", "videolist", "wd", "测试 片").contains("wd=%E6%B5%8B%E8%AF%95%20%E7%89%87"));
        check("null value skipped", "https://a.com/api?ac=list".equals(
                CmsUrlBuilder.build("https://a.com/api", "ac", "list", "t", null)));
        check("ext base64", "eyJ0b2tlbiI6ImFiYyJ9".equals(
                CmsUrlBuilder.extParam("{\"token\":\"abc\"}")));
        check("ext empty null", CmsUrlBuilder.extParam("") == null
                && CmsUrlBuilder.extParam(null) == null);

        check("sniff json", CmsUrlBuilder.sniffKind("  {\"a\":1}") == '{');
        check("sniff xml", CmsUrlBuilder.sniffKind("\uFEFF<?xml?>") == '<');
        check("sniff text", CmsUrlBuilder.sniffKind("暂不支持搜索") == '暂');
        check("sniff empty", CmsUrlBuilder.sniffKind("") == 0
                && CmsUrlBuilder.sniffKind(null) == 0);

        check("unsupported search text", CmsUrlBuilder.looksUnsupported("暂不支持搜索"));
        check("unsupported not json", !CmsUrlBuilder.looksUnsupported("{\"code\":0}"));
        check("unsupported long text no", !CmsUrlBuilder.looksUnsupported(
                "不支持" + "x".repeat(300)));

        System.out.println("CmsUrlBuilderTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
