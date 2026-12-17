package com.taotao.reading.util;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class GuardedFetch {

    private GuardedFetch() {
    }

    public static byte[] fetch(String url, Map<String, String> optionHeaders,
                               boolean httpsOnly, boolean relaxSsl,
                               int maxBytes) throws Exception {
        String curUrl = url;
        Map<String, String> curHeaders = new LinkedHashMap<>();
        if (optionHeaders != null) {
            for (Map.Entry<String, String> e : optionHeaders.entrySet()) {
                String name = Http.sanitizeHeaderName(e.getKey());
                String value = Http.sanitizeHeaderValue(e.getValue());
                if (name != null && value != null) {
                    curHeaders.put(name, value);
                }
            }
        }
        for (int hop = 0; ; hop++) {
            SsrfGuard.checkUrl(curUrl);
            HttpURLConnection conn = null;
            InputStream in = null;
            try {
                conn = (HttpURLConnection) new URL(Http.encodeUrlForRequest(curUrl))
                        .openConnection();
                if (relaxSsl) {
                    Http.relaxSsl(conn);
                }
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(12000);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestProperty("User-Agent", Http.DEFAULT_UA);
                for (Map.Entry<String, String> e : curHeaders.entrySet()) {
                    conn.setRequestProperty(e.getKey(), e.getValue());
                }
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303
                        || code == 307 || code == 308) {
                    String location = conn.getHeaderField("Location");
                    if (location == null || location.trim().isEmpty() || hop >= 5) {
                        return null;
                    }
                    String nextUrl = new URL(new URL(curUrl), location.trim())
                            .toExternalForm();
                    String lower = nextUrl.toLowerCase(Locale.ROOT);
                    if (httpsOnly) {
                        if (!lower.startsWith("https://")) {
                            return null;
                        }
                    } else if (!lower.startsWith("http://")
                            && !lower.startsWith("https://")) {
                        return null;
                    }
                    if (!Http.sameOrigin(curUrl, nextUrl)) {
                        curHeaders.keySet().removeIf(Http::isCredentialHeader);
                    }
                    curUrl = nextUrl;
                    continue;
                }
                if (code / 100 != 2) {
                    return null;
                }
                in = conn.getInputStream();
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int r;
                int total = 0;
                while ((r = in.read(buf)) > 0) {
                    total += r;
                    if (total > maxBytes) {
                        return null;
                    }
                    bos.write(buf, 0, r);
                }
                return bos.toByteArray();
            } finally {
                if (in != null) {
                    try {
                        in.close();
                    } catch (Exception ignored) {
                    }
                }
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }
    }
}
