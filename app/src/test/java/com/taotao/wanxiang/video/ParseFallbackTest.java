package com.taotao.wanxiang.video;

import java.util.List;

public class ParseFallbackTest {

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
        String html = "<script>var a='https:\\/\\/cdn.example.com\\/line1.m3u8?x=1';"
                + "var b=\"https://cdn.example.com/line2.m3u8\";"
                + "var c=\"https://cdn.example.com/line2.m3u8\";"
                + "var d=\"/media/line3.m3u8\";"
                + "var e=\"http://cdn.example.com/line4.mp4\";</script>";
        List<ParseFallback.Resolved> candidates =
                ParseFallback.extractStaticCandidatesFromHtml(html,
                        "https://parse.example.com/play/1");
        check("static candidates count", candidates.size() == 4);
        check("static escaped candidate", candidates.get(0).mediaUrl
                .equals("https://cdn.example.com/line1.m3u8?x=1"));
        check("static dedupe", candidates.get(1).mediaUrl
                .equals("https://cdn.example.com/line2.m3u8"));
        check("static https upgrade", candidates.get(2).mediaUrl
                .equals("https://cdn.example.com/line4.mp4"));
        check("static relative candidate", candidates.get(3).mediaUrl
                .equals("https://parse.example.com/media/line3.m3u8"));
        check("static referer", candidates.get(0).referer
                .equals("https://parse.example.com/play/1"));

        System.out.println("ParseFallbackTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
