package com.taotao.wanxiang.source;

import java.util.Locale;

public final class LoginGate {

    private static volatile String loginSourceKey;

    private LoginGate() {
    }

    public static void begin(String sourceKey) {
        loginSourceKey = sourceKey == null ? "" : sourceKey;
    }

    public static void end() {
        loginSourceKey = null;
    }

    public static boolean active() {
        return loginSourceKey != null;
    }

    public static boolean shouldRefuse(String fetchUrl) {
        String key = loginSourceKey;
        if (key == null || fetchUrl == null) {
            return false;
        }
        String loginHost = hostOf(key);
        String fetchHost = hostOf(fetchUrl);
        if (loginHost == null || fetchHost == null) {
            return false;
        }
        return related(loginHost, fetchHost);
    }

    public static boolean shouldSkipGlobalClear() {
        return loginSourceKey != null;
    }

    static boolean related(String a, String b) {
        if (a.equals(b) || a.endsWith("." + b) || b.endsWith("." + a)) {
            return true;
        }
        String ra = registrableDomain(a);
        String rb = registrableDomain(b);
        return ra != null && ra.equals(rb);
    }

    static String registrableDomain(String host) {
        String[] parts = host.split("\\.");
        if (parts.length < 2) {
            return null;
        }
        String tld = parts[parts.length - 1];
        String sld = parts[parts.length - 2];
        if (tld.length() == 2 && parts.length >= 3 && isSecondLevel(sld)) {
            return parts[parts.length - 3] + "." + sld + "." + tld;
        }
        return sld + "." + tld;
    }

    private static boolean isSecondLevel(String label) {
        return label.equals("com") || label.equals("net") || label.equals("org")
                || label.equals("gov") || label.equals("edu") || label.equals("ac")
                || label.equals("co") || label.equals("ne") || label.equals("or")
                || label.equals("go") || label.equals("mil") || label.equals("info");
    }

    static String hostOf(String url) {
        if (url == null) {
            return null;
        }
        String s = url.trim().toLowerCase(Locale.ROOT);
        int scheme = s.indexOf("://");
        if (scheme >= 0) {
            s = s.substring(scheme + 3);
        }
        int end = s.length();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                end = i;
                break;
            }
        }
        s = s.substring(0, end);
        int at = s.lastIndexOf('@');
        if (at >= 0) {
            s = s.substring(at + 1);
        }
        if (s.startsWith("[")) {
            int close = s.indexOf(']');
            return close > 0 ? s.substring(0, close + 1) : null;
        }
        int colon = s.indexOf(':');
        if (colon >= 0) {
            s = s.substring(0, colon);
        }
        while (s.endsWith(".")) {
            s = s.substring(0, s.length() - 1);
        }
        return s.isEmpty() ? null : s;
    }
}
