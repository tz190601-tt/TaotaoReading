package com.taotao.wanxiang.video;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Base64;

public final class CmsUrlBuilder {

    private CmsUrlBuilder() {
    }

    public static String build(String api, String... keyValues) {
        if (api == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(api.trim());
        boolean hasQuery = sb.indexOf("?") >= 0;
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            String key = keyValues[i];
            String value = keyValues[i + 1];
            if (key == null || value == null) {
                continue;
            }
            sb.append(hasQuery ? '&' : '?');
            hasQuery = true;
            sb.append(encode(key)).append('=').append(encode(value));
        }
        return sb.toString();
    }

    public static String encode(String value) {
        try {
            return URLEncoder.encode(value == null ? "" : value, "UTF-8")
                    .replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return value == null ? "" : value;
        }
    }

    public static String extParam(String extRaw) {
        if (extRaw == null || extRaw.trim().isEmpty()) {
            return null;
        }
        return Base64.getEncoder().encodeToString(
                extRaw.trim().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public static char sniffKind(String body) {
        if (body == null) {
            return 0;
        }
        String s = body;
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\uFEFF' || Character.isWhitespace(c)) {
                i++;
                continue;
            }
            return c;
        }
        return 0;
    }

    public static boolean looksUnsupported(String body) {
        if (body == null) {
            return false;
        }
        String s = body.trim();
        if (s.length() > 200) {
            return false;
        }
        char first = sniffKind(s);
        if (first == '{' || first == '<') {
            return false;
        }
        return s.contains("不支持") || s.contains("暂不支持") || s.contains("未开启")
                || s.contains("关闭") || s.contains("禁止");
    }
}
