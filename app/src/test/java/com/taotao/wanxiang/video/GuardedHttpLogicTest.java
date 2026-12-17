package com.taotao.wanxiang.video;

public class GuardedHttpLogicTest {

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
        check("range none", GuardedHttpLogic.rangeHeader(0, -1) == null);
        check("range open", "bytes=100-".equals(GuardedHttpLogic.rangeHeader(100, -1)));
        check("range closed", "bytes=100-199".equals(GuardedHttpLogic.rangeHeader(100, 100)));
        check("range from zero with length", "bytes=0-49".equals(
                GuardedHttpLogic.rangeHeader(0, 50)));

        check("content-range total", GuardedHttpLogic.parseContentRangeTotal(
                "bytes 0-99/1234") == 1234);
        check("content-range star unknown", GuardedHttpLogic.parseContentRangeTotal(
                "bytes 0-99/*") == -1);
        check("content-range null unknown", GuardedHttpLogic.parseContentRangeTotal(null) == -1);
        check("content-range start", GuardedHttpLogic.parseContentRangeStart(
                "bytes 200-299/1234") == 200);
        check("content-range start zero", GuardedHttpLogic.parseContentRangeStart(
                "bytes 0-99/1234") == 0);
        check("content-range start star", GuardedHttpLogic.parseContentRangeStart(
                "bytes */1234") == -1);
        check("content-range start bad", GuardedHttpLogic.parseContentRangeStart(
                "garbage") == -1);
        check("content-range start null", GuardedHttpLogic.parseContentRangeStart(null) == -1);
        check("416 total parse", GuardedHttpLogic.parseContentRangeTotal(
                "bytes */5000") == 5000);
        check("416 eof at total", GuardedHttpLogic.rangeNotSatisfiableIsEof(5000, 5000));
        check("416 eof past total", GuardedHttpLogic.rangeNotSatisfiableIsEof(5000, 6000));
        check("416 not eof before total", !GuardedHttpLogic.rangeNotSatisfiableIsEof(5000, 4999));
        check("416 unknown total not eof", !GuardedHttpLogic.rangeNotSatisfiableIsEof(-1, 100));
        check("416 zero total eof", GuardedHttpLogic.rangeNotSatisfiableIsEof(0, 0));
        check("content-length parse", GuardedHttpLogic.parseContentLength(" 567 ") == 567);
        check("content-length bad", GuardedHttpLogic.parseContentLength("abc") == -1);

        check("redirect codes", GuardedHttpLogic.isRedirect(301)
                && GuardedHttpLogic.isRedirect(308) && !GuardedHttpLogic.isRedirect(200)
                && !GuardedHttpLogic.isRedirect(404));
        check("resolve relative", "https://a.com/dir/next.m3u8".equals(
                GuardedHttpLogic.resolveRedirect("https://a.com/dir/x.m3u8", "next.m3u8")));
        check("resolve absolute path", "https://a.com/root.m3u8".equals(
                GuardedHttpLogic.resolveRedirect("https://a.com/dir/x.m3u8", "/root.m3u8")));
        check("resolve null location", GuardedHttpLogic.resolveRedirect(
                "https://a.com/", null) == null);

        check("remaining total", GuardedHttpLogic.remainingLength(1000, 200, -1) == 800);
        check("remaining capped by spec", GuardedHttpLogic.remainingLength(1000, 0, 300) == 300);
        check("remaining unknown", GuardedHttpLogic.remainingLength(-1, 0, -1) == -1);
        check("remaining spec only", GuardedHttpLogic.remainingLength(-1, 0, 42) == 42);
        check("remaining clamp zero", GuardedHttpLogic.remainingLength(100, 200, -1) == 0);

        check("enforce https passthrough", "https://a.com/x".equals(
                GuardedHttpLogic.enforceHttps("https://a.com/x")));
        check("enforce http upgraded", "https://a.com/x".equals(
                GuardedHttpLogic.enforceHttps("http://a.com/x")));
        check("enforce ftp rejected", GuardedHttpLogic.enforceHttps("ftp://a.com/x") == null);
        check("enforce file rejected", GuardedHttpLogic.enforceHttps("file:///etc/passwd") == null);

        System.out.println("GuardedHttpLogicTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
