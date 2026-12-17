package com.taotao.wanxiang.util;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URL;
import java.util.Locale;

public final class SsrfGuard {

    private SsrfGuard() {
    }

    public static void checkUrl(String url) throws IOException {
        String host = hostOf(url);
        if (host == null || host.isEmpty()) {
            throw new IOException("拒绝访问内网地址：URL 缺少主机名");
        }
        if (isBlockedHostLiteral(host)) {
            throw new IOException("拒绝访问内网地址：" + host);
        }
        byte[] numeric = parseNumericHost(host);
        if (numeric != null) {
            if (isBlockedIpv4(numeric)) {
                throw new IOException("拒绝访问内网地址：" + host);
            }
            return;
        }
        if (host.indexOf(':') >= 0) {
            InetAddress addr = InetAddress.getByName(host);
            if (isBlockedAddress(addr)) {
                throw new IOException("拒绝访问内网地址：" + host);
            }
            return;
        }
        InetAddress[] addrs = InetAddress.getAllByName(host);
        if (addrs == null || addrs.length == 0) {
            throw new IOException("域名解析失败：" + host);
        }
        for (InetAddress addr : addrs) {
            if (isBlockedAddress(addr)) {
                throw new IOException("拒绝访问内网地址：" + host);
            }
        }
    }

    static String hostOf(String url) {
        if (url == null) {
            return null;
        }
        try {
            String host = new URL(url.trim()).getHost();
            if (host == null) {
                return null;
            }
            host = host.trim().toLowerCase(Locale.ROOT);
            while (host.endsWith(".")) {
                host = host.substring(0, host.length() - 1);
            }
            return host;
        } catch (Exception e) {
            return null;
        }
    }

    static boolean isBlockedHostLiteral(String host) {
        if (host == null) {
            return true;
        }
        String h = host.trim().toLowerCase(Locale.ROOT);
        return h.equals("localhost")
                || h.endsWith(".localhost")
                || h.endsWith(".local")
                || h.endsWith(".internal")
                || h.equals("broadcasthost");
    }

    static boolean isBlockedAddress(InetAddress addr) {
        if (addr == null) {
            return true;
        }
        if (addr.isAnyLocalAddress() || addr.isLoopbackAddress()
                || addr.isLinkLocalAddress() || addr.isSiteLocalAddress()
                || addr.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = addr.getAddress();
        if (bytes.length == 4) {
            return isBlockedIpv4(bytes);
        }
        if (bytes.length == 16) {
            return isBlockedIpv6(bytes);
        }
        return true;
    }

    static boolean isBlockedIpv4(byte[] b) {
        int a = b[0] & 0xFF;
        int c = b[1] & 0xFF;
        int d = b[2] & 0xFF;
        if (a == 0 || a == 10 || a == 127) {
            return true;
        }
        if (a == 100 && c >= 64 && c <= 127) {
            return true;
        }
        if (a == 169 && c == 254) {
            return true;
        }
        if (a == 172 && c >= 16 && c <= 31) {
            return true;
        }
        if (a == 192 && c == 0 && (d == 0 || d == 2)) {
            return true;
        }
        if (a == 192 && c == 88 && d == 99) {
            return true;
        }
        if (a == 192 && c == 168) {
            return true;
        }
        if (a == 198 && c == 51 && d == 100) {
            return true;
        }
        if (a == 203 && c == 0 && d == 113) {
            return true;
        }
        return a >= 224;
    }

    static boolean isBlockedIpv6(byte[] b) {
        boolean allZero = true;
        for (byte value : b) {
            if (value != 0) {
                allZero = false;
                break;
            }
        }
        if (allZero) {
            return true;
        }
        int first = b[0] & 0xFF;
        int second = b[1] & 0xFF;
        if ((first & 0xFE) == 0xFC) {
            return true;
        }
        if (first == 0xFE && (second & 0xC0) == 0x80) {
            return true;
        }
        if (first == 0xFF) {
            return true;
        }
        if (first == 0x20 && second == 0x01 && (b[2] & 0xFF) == 0x0D
                && (b[3] & 0xFF) == 0xB8) {
            return true;
        }
        boolean mapped = true;
        for (int i = 0; i < 10; i++) {
            if (b[i] != 0) {
                mapped = false;
                break;
            }
        }
        if (mapped && (b[10] & 0xFF) == 0xFF && (b[11] & 0xFF) == 0xFF) {
            return isBlockedIpv4(new byte[]{b[12], b[13], b[14], b[15]});
        }
        if (first == 0x00 && second == 0x64 && (b[2] & 0xFF) == 0xFF
                && (b[3] & 0xFF) == 0x9B) {
            return isBlockedIpv4(new byte[]{b[12], b[13], b[14], b[15]});
        }
        return false;
    }

    static byte[] parseNumericHost(String host) {
        if (host == null || host.isEmpty() || host.indexOf(':') >= 0) {
            return null;
        }
        String[] parts = host.split("\\.", -1);
        if (parts.length > 4) {
            return null;
        }
        long[] values = new long[parts.length];
        for (int i = 0; i < parts.length; i++) {
            Long v = parseNumericPart(parts[i]);
            if (v == null) {
                return null;
            }
            values[i] = v;
        }
        byte[] out = new byte[4];
        if (values.length == 1) {
            long v = values[0];
            if (v < 0 || v > 0xFFFFFFFFL) {
                return null;
            }
            out[0] = (byte) (v >>> 24);
            out[1] = (byte) (v >>> 16);
            out[2] = (byte) (v >>> 8);
            out[3] = (byte) v;
            return out;
        }
        for (int i = 0; i < values.length - 1; i++) {
            if (values[i] < 0 || values[i] > 255) {
                return null;
            }
            out[i] = (byte) values[i];
        }
        long last = values[values.length - 1];
        int remaining = 4 - (values.length - 1);
        long max = (1L << (8 * remaining)) - 1;
        if (last < 0 || last > max) {
            return null;
        }
        for (int i = remaining - 1; i >= 0; i--) {
            out[values.length - 1 + i] = (byte) (last & 0xFF);
            last >>>= 8;
        }
        return out;
    }

    private static Long parseNumericPart(String part) {
        if (part == null || part.isEmpty()) {
            return null;
        }
        try {
            String p = part.trim().toLowerCase(Locale.ROOT);
            if (p.startsWith("0x")) {
                if (p.length() == 2) {
                    return null;
                }
                return Long.parseLong(p.substring(2), 16);
            }
            for (int i = 0; i < p.length(); i++) {
                char c = p.charAt(i);
                if (c < '0' || c > '9') {
                    return null;
                }
            }
            if (p.length() > 1 && p.charAt(0) == '0') {
                return Long.parseLong(p, 8);
            }
            return Long.parseLong(p, 10);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
