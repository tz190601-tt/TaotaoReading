package com.taotao.wanxiang.util;

public final class TextTruncate {

    private TextTruncate() {
    }

    public static String ellipsize(String s, int maxLength) {
        if (s == null) return "";
        if (maxLength < 0) maxLength = 0;
        if (s.length() <= maxLength) return s;
        int end = maxLength;
        if (end > 0 && Character.isHighSurrogate(s.charAt(end - 1))) {

            end--;
        }
        return s.substring(0, end) + "…";
    }
}
