package com.taotao.wanxiang.util;

import java.io.IOException;

public class SsrfGuardTest {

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

    private static boolean blocked(String url) {
        try {
            SsrfGuard.checkUrl(url);
            return false;
        } catch (IOException e) {
            return true;
        }
    }

    public static void main(String[] args) {
        check("loopback v4 blocked", blocked("http://127.0.0.1/admin"));
        check("loopback short form blocked", blocked("http://127.1/admin"));
        check("loopback integer blocked", blocked("http://2130706433/admin"));
        check("loopback hex blocked", blocked("http://0x7f000001/admin"));
        check("loopback octal blocked", blocked("http://0177.0.0.1/admin"));
        check("private 10 blocked", blocked("http://10.0.0.5/"));
        check("private 172.16 blocked", blocked("https://172.16.3.4/"));
        check("private 172.31 blocked", blocked("https://172.31.255.255/"));
        check("public 172.32 allowed", !blocked("https://172.32.0.1/"));
        check("private 192.168 blocked", blocked("http://192.168.1.1/router"));
        check("link-local blocked", blocked("http://169.254.169.254/latest/meta-data"));
        check("cgnat blocked", blocked("http://100.64.1.2/"));
        check("cgnat upper blocked", blocked("http://100.127.1.2/"));
        check("public 100.128 allowed", !blocked("http://100.128.1.2/"));
        check("zero blocked", blocked("http://0.0.0.0/"));
        check("multicast blocked", blocked("http://224.0.0.1/"));
        check("reserved blocked", blocked("http://240.1.2.3/"));
        check("broadcast blocked", blocked("http://255.255.255.255/"));
        check("test-net blocked", blocked("http://192.0.2.10/"));
        check("fake-ip benchmarking allowed", !blocked("https://198.18.0.5/"));
        check("public v4 allowed", !blocked("https://8.8.8.8/"));
        check("public v4 allowed 2", !blocked("https://1.1.1.1/"));

        check("localhost blocked", blocked("http://localhost:8080/"));
        check("sub localhost blocked", blocked("http://api.localhost/"));
        check("mdns local blocked", blocked("http://nas.local/"));
        check("internal blocked", blocked("http://db.internal/"));

        check("ipv6 loopback blocked", blocked("http://[::1]/"));
        check("ipv6 link-local blocked", blocked("http://[fe80::1]/"));
        check("ipv6 ula blocked", blocked("http://[fd00::1]/"));
        check("ipv6 mapped loopback blocked", blocked("http://[::ffff:127.0.0.1]/"));
        check("ipv6 mapped private blocked", blocked("http://[::ffff:192.168.0.1]/"));
        check("ipv6 public allowed", !blocked("http://[2606:4700:4700::1111]/"));

        check("missing host blocked", blocked("http:///path"));
        check("null blocked", blocked(null));

        byte[] parsed = SsrfGuard.parseNumericHost("127.1");
        check("parse 127.1", parsed != null
                && (parsed[0] & 0xFF) == 127 && (parsed[3] & 0xFF) == 1);
        byte[] parsed2 = SsrfGuard.parseNumericHost("192.168.257");
        check("parse 192.168.257", parsed2 != null
                && (parsed2[2] & 0xFF) == 1 && (parsed2[3] & 0xFF) == 1);
        check("hostname not numeric", SsrfGuard.parseNumericHost("example.com") == null);
        check("overflow not numeric", SsrfGuard.parseNumericHost("999.1.1.1") == null);

        System.out.println("SsrfGuardTest passed=" + passed + " failed=" + failed);
        if (failed > 0) {
            throw new AssertionError("SsrfGuardTest failed=" + failed);
        }
    }
}
