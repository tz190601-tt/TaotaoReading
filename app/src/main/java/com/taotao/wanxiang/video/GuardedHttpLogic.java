package com.taotao.wanxiang.video;

import java.net.MalformedURLException;
import java.net.URL;

public final class GuardedHttpLogic {

    public static final long UNKNOWN = -1;

    private GuardedHttpLogic() {
    }

    public static String rangeHeader(long position, long length) {
        if (position <= 0 && length == UNKNOWN) {
            return null;
        }
        long start = Math.max(0, position);
        if (length == UNKNOWN || length < 0) {
            return "bytes=" + start + "-";
        }
        long end = start + length - 1;
        if (end < start) {
            end = start;
        }
        return "bytes=" + start + "-" + end;
    }

    public static long parseContentRangeTotal(String header) {
        if (header == null) {
            return UNKNOWN;
        }
        int slash = header.lastIndexOf('/');
        if (slash < 0 || slash == header.length() - 1) {
            return UNKNOWN;
        }
        String total = header.substring(slash + 1).trim();
        if (total.equals("*")) {
            return UNKNOWN;
        }
        try {
            return Long.parseLong(total);
        } catch (NumberFormatException e) {
            return UNKNOWN;
        }
    }

    public static long parseContentRangeStart(String header) {
        if (header == null) {
            return UNKNOWN;
        }
        String s = header.trim();
        int dash = s.indexOf('-');
        if (dash < 0) {
            return UNKNOWN;
        }
        String start = s.substring(0, dash).trim();
        int space = start.lastIndexOf(' ');
        if (space >= 0) {
            start = start.substring(space + 1);
        }
        if (start.equals("*")) {
            return UNKNOWN;
        }
        try {
            long v = Long.parseLong(start);
            return v < 0 ? UNKNOWN : v;
        } catch (NumberFormatException e) {
            return UNKNOWN;
        }
    }

    public static boolean rangeNotSatisfiableIsEof(long total, long position) {
        return total != UNKNOWN && position >= total;
    }

    public static long parseContentLength(String header) {
        if (header == null) {
            return UNKNOWN;
        }
        try {
            long v = Long.parseLong(header.trim());
            return v < 0 ? UNKNOWN : v;
        } catch (NumberFormatException e) {
            return UNKNOWN;
        }
    }

    public static boolean isRedirect(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }

    public static String resolveRedirect(String base, String location) {
        if (location == null || location.trim().isEmpty()) {
            return null;
        }
        try {
            return new URL(new URL(base), location.trim()).toString();
        } catch (MalformedURLException e) {
            return null;
        }
    }

    public static long remainingLength(long total, long position, long specLength) {
        long remaining = UNKNOWN;
        if (total != UNKNOWN) {
            remaining = total - Math.max(0, position);
            if (remaining < 0) {
                remaining = 0;
            }
        }
        if (specLength != UNKNOWN && specLength >= 0) {
            remaining = remaining == UNKNOWN ? specLength : Math.min(remaining, specLength);
        }
        return remaining;
    }

    public static String enforceHttps(String url) {
        if (HttpsUpgrade.isHttps(url)) {
            return url;
        }
        if (HttpsUpgrade.isHttp(url)) {
            return HttpsUpgrade.upgradeCandidate(url);
        }
        return null;
    }
}
