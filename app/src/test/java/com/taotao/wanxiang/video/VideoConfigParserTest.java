package com.taotao.wanxiang.video;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class VideoConfigParserTest {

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

    private static String read(String name) throws Exception {
        Path dir = Paths.get(System.getProperty("testdata.dir", "testdata"));
        return new String(Files.readAllBytes(dir.resolve("video").resolve(name)),
                StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        VideoConfigParser.Result result = VideoConfigParser.parse(read("tvbox_config.json"));
        check("accepted 3", result.sites.size() == 3);
        check("spider skipped", result.skippedSpider == 1);
        check("unknown skipped 2", result.skippedUnknown == 2);
        check("http counted", result.httpSites == 1);
        check("parses usable 1", result.parses.size() == 1
                && result.parses.get(0).name.equals("解析一"));

        VideoSite a = result.sites.get(0);
        check("siteA fields", a.type == 1 && a.searchable && a.timeoutMs == 20000
                && "TestUA/1.0".equals(a.header.get("User-Agent")));
        check("siteA categories", a.categories != null && a.categories.size() == 2);
        VideoSite b = result.sites.get(1);
        check("siteB xml http", b.type == 0 && HttpsUpgrade.isHttp(b.api));
        VideoSite d = result.sites.get(2);
        check("siteD type4 ext", d.type == 4 && d.ext.contains("token"));
        check("siteKey format", "7:siteA".equals(new VideoSite() {{
            configId = 7;
            key = "siteA";
        }}.siteKey()));

        check("flag string 0", !VideoConfigParser.parseFlag("0", true));
        check("flag bool false", !VideoConfigParser.parseFlag(Boolean.FALSE, true));
        check("flag number 1", VideoConfigParser.parseFlag(1L, false));
        check("timeout clamp low", VideoConfigParser.parseTimeout(1L) == 3000);
        check("timeout clamp high", VideoConfigParser.parseTimeout(999L) == 60000);
        check("timeout default", VideoConfigParser.parseTimeout(null) == 12000);
        check("type string", VideoConfigParser.parseType("1") == 1);
        check("type bad", VideoConfigParser.parseType("x") == -1);

        boolean threw = false;
        try {
            VideoConfigParser.parse("{}");
        } catch (VideoException e) {
            threw = e.kind == VideoException.Kind.PARSE;
        }
        check("missing sites parse error", threw);

        threw = false;
        try {
            VideoConfigParser.parse("not json");
        } catch (VideoException e) {
            threw = e.kind == VideoException.Kind.PARSE;
        }
        check("bad json parse error", threw);

        check("valid api https", VideoConfigParser.validApi("https://a.com/api.php"));
        check("valid api http", VideoConfigParser.validApi("http://a.com/api.php"));
        check("invalid api file", !VideoConfigParser.validApi("file:///etc/passwd"));
        check("invalid api userinfo", !VideoConfigParser.validApi("https://u:p@a.com/x"));
        check("invalid api no host", !VideoConfigParser.validApi("https:///x"));
        check("invalid api garbage", !VideoConfigParser.validApi("not a url"));

        String dupJson = "{\"sites\":["
                + "{\"key\":\"k1\",\"name\":\"一\",\"type\":1,\"api\":\"https://a.com/api\"},"
                + "{\"key\":\"k1\",\"name\":\"二\",\"type\":1,\"api\":\"https://b.com/api\"},"
                + "{\"key\":\"k2\",\"name\":\"三\",\"type\":1,\"api\":\"file:///etc/passwd\"}"
                + "]}";
        VideoConfigParser.Result dup = VideoConfigParser.parse(dupJson);
        check("dup accepted 1", dup.sites.size() == 1
                && dup.sites.get(0).name.equals("一"));
        check("dup counted", dup.duplicateKeys == 1);
        check("invalid counted", dup.skippedInvalid == 1);

        StringBuilder many = new StringBuilder("{\"sites\":[");
        for (int i = 0; i < 505; i++) {
            if (i > 0) {
                many.append(',');
            }
            many.append("{\"key\":\"k").append(i)
                    .append("\",\"type\":1,\"api\":\"https://a.com/api\"}");
        }
        many.append("]}");
        VideoConfigParser.Result capped = VideoConfigParser.parse(many.toString());
        check("sites capped 500", capped.sites.size() == 500);
        check("over cap counted invalid", capped.skippedInvalid == 5);

        StringBuilder headers = new StringBuilder("{\"sites\":[{\"key\":\"h\",\"type\":1,"
                + "\"api\":\"https://a.com/api\",\"header\":{");
        for (int i = 0; i < 25; i++) {
            if (i > 0) {
                headers.append(',');
            }
            headers.append("\"X-H").append(i).append("\":\"v\"");
        }
        headers.append("}}]}");
        VideoConfigParser.Result headerCapped = VideoConfigParser.parse(headers.toString());
        check("headers capped 20", headerCapped.sites.get(0).header.size() == 20);

        System.out.println("VideoConfigParserTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
