package com.taotao.wanxiang.video;

import java.net.URL;
import java.util.Locale;

public final class HttpsUpgrade {

    public enum Decision {
        USE_HTTPS_ORIGINAL,
        USE_UPGRADED,
        DROPPED
    }

    private HttpsUpgrade() {
    }

    public static boolean isHttps(String url) {
        return schemeOf(url).equals("https");
    }

    public static boolean isHttp(String url) {
        return schemeOf(url).equals("http");
    }

    public static String schemeOf(String url) {
        if (url == null) {
            return "";
        }
        String u = url.trim();
        int colon = u.indexOf(':');
        if (colon <= 0) {
            return "";
        }
        return u.substring(0, colon).toLowerCase(Locale.ROOT);
    }

    public static String upgradeCandidate(String url) {
        if (url == null) {
            return null;
        }
        String u = url.trim();
        if (!isHttp(u)) {
            return null;
        }
        try {
            URL parsed = new URL(u);
            int port = parsed.getPort();
            StringBuilder sb = new StringBuilder("https://");
            sb.append(parsed.getHost());
            if (port > 0 && port != 80) {
                sb.append(':').append(port);
            }
            String path = parsed.getPath();
            if (path != null && !path.isEmpty()) {
                sb.append(path);
            }
            String query = parsed.getQuery();
            if (query != null && !query.isEmpty()) {
                sb.append('?').append(query);
            }
            String ref = parsed.getRef();
            if (ref != null && !ref.isEmpty()) {
                sb.append('#').append(ref);
            }
            return sb.toString();
        } catch (Exception e) {
            return "https://" + u.substring("http://".length());
        }
    }

    public static Decision decide(String url, boolean probeOk) {
        if (isHttps(url)) {
            return Decision.USE_HTTPS_ORIGINAL;
        }
        if (isHttp(url)) {
            return probeOk ? Decision.USE_UPGRADED : Decision.DROPPED;
        }
        return Decision.DROPPED;
    }

    public static String applyDecision(String url, Decision decision) {
        switch (decision) {
            case USE_HTTPS_ORIGINAL:
                return url;
            case USE_UPGRADED:
                return upgradeCandidate(url);
            default:
                return null;
        }
    }

    public static String upgradeIfHttp(String url) {
        if (isHttps(url)) {
            return url;
        }
        if (isHttp(url)) {
            return upgradeCandidate(url);
        }
        return null;
    }
}
