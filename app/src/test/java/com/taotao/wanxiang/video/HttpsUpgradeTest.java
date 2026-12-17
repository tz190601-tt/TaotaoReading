package com.taotao.wanxiang.video;

public class HttpsUpgradeTest {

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
        check("https detect", HttpsUpgrade.isHttps("https://a.com/x")
                && !HttpsUpgrade.isHttps("http://a.com/x"));
        check("http detect", HttpsUpgrade.isHttp("HTTP://a.com/x"));
        check("scheme empty", HttpsUpgrade.schemeOf("a.com/x").isEmpty());
        check("upgrade basic", "https://a.com/api?ac=list".equals(
                HttpsUpgrade.upgradeCandidate("http://a.com/api?ac=list")));
        check("upgrade drops port 80", "https://a.com/api".equals(
                HttpsUpgrade.upgradeCandidate("http://a.com:80/api")));
        check("upgrade keeps other port", "https://a.com:8080/api".equals(
                HttpsUpgrade.upgradeCandidate("http://a.com:8080/api")));
        check("upgrade keeps fragment", "https://a.com/v#t=3".equals(
                HttpsUpgrade.upgradeCandidate("http://a.com/v#t=3")));
        check("upgrade https null", HttpsUpgrade.upgradeCandidate("https://a.com/") == null);
        check("upgrade ftp null", HttpsUpgrade.upgradeCandidate("ftp://a.com/") == null);

        check("decide https original", HttpsUpgrade.decide("https://a.com/", false)
                == HttpsUpgrade.Decision.USE_HTTPS_ORIGINAL);
        check("decide http probe ok", HttpsUpgrade.decide("http://a.com/", true)
                == HttpsUpgrade.Decision.USE_UPGRADED);
        check("decide http probe fail dropped", HttpsUpgrade.decide("http://a.com/", false)
                == HttpsUpgrade.Decision.DROPPED);
        check("decide other scheme dropped", HttpsUpgrade.decide("ftp://a.com/", true)
                == HttpsUpgrade.Decision.DROPPED);
        check("apply upgraded", "https://a.com/x".equals(HttpsUpgrade.applyDecision(
                "http://a.com/x", HttpsUpgrade.Decision.USE_UPGRADED)));
        check("apply dropped null", HttpsUpgrade.applyDecision(
                "http://a.com/x", HttpsUpgrade.Decision.DROPPED) == null);
        check("upgradeIfHttp https passthrough", "https://a.com/".equals(
                HttpsUpgrade.upgradeIfHttp("https://a.com/")));
        check("upgradeIfHttp ftp null", HttpsUpgrade.upgradeIfHttp("ftp://a.com/") == null);

        System.out.println("HttpsUpgradeTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
