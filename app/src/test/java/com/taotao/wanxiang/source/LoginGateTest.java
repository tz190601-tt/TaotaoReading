package com.taotao.wanxiang.source;

public class LoginGateTest {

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
        LoginGate.end();
        check("inactive by default", !LoginGate.active());
        check("inactive refuses nothing",
                !LoginGate.shouldRefuse("https://www.example.com/book/1"));
        check("inactive does not skip clear", !LoginGate.shouldSkipGlobalClear());

        LoginGate.begin("https://www.example.com");
        check("active after begin", LoginGate.active());
        check("active skips global clear", LoginGate.shouldSkipGlobalClear());
        check("same host refused",
                LoginGate.shouldRefuse("https://www.example.com/chapter/9"));
        check("subdomain refused",
                LoginGate.shouldRefuse("https://m.example.com/chapter/9"));
        check("parent host refused",
                LoginGate.shouldRefuse("https://example.com/chapter/9"));
        check("unrelated host allowed",
                !LoginGate.shouldRefuse("https://cdn.other.net/img/1.jpg"));
        check("lookalike host allowed",
                !LoginGate.shouldRefuse("https://notexample.com/chapter/9"));
        check("null url not refused", !LoginGate.shouldRefuse(null));

        LoginGate.end();
        check("inactive after end", !LoginGate.active());
        check("after end refuses nothing",
                !LoginGate.shouldRefuse("https://www.example.com/chapter/9"));

        LoginGate.begin(null);
        check("begin null still active", LoginGate.active());
        check("begin null refuses nothing",
                !LoginGate.shouldRefuse("https://www.example.com/chapter/9"));
        LoginGate.end();

        System.out.println("LoginGateTest passed=" + passed + " failed=" + failed);
        if (failed > 0) {
            throw new AssertionError("LoginGateTest failed=" + failed);
        }
    }
}
