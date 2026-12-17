package com.taotao.wanxiang.util;

public final class PatternPreview {

    private PatternPreview() {
    }

    public static String preview(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(s.length());
        int i = 0;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < n) {
                char next = s.charAt(i + 1);
                if (next == '\\') {

                    out.append("\\\\");
                    i += 2;
                    continue;
                }
                if (next == 'u') {
                    int consumed = decodeUnicodeEscape(s, i, out);
                    if (consumed > 0) {
                        i += consumed;
                        continue;
                    }

                }

                out.append(c);
                i++;
                continue;
            }
            int cp = s.codePointAt(i);
            appendReadable(out, cp);
            i += Character.charCount(cp);
        }
        return out.toString();
    }

    private static int decodeUnicodeEscape(String s, int backslashPos, StringBuilder out) {
        int v = readHex4(s, backslashPos + 2);
        if (v < 0) {
            return 0;
        }
        if (v >= 0xD800 && v <= 0xDBFF) {

            int j = backslashPos + 6;
            if (j + 1 < s.length() && s.charAt(j) == '\\' && s.charAt(j + 1) == 'u') {
                int lo = readHex4(s, j + 2);
                if (lo >= 0xDC00 && lo <= 0xDFFF) {
                    appendReadable(out, Character.toCodePoint((char) v, (char) lo));
                    return 12;
                }
            }
            appendPlaceholder(out, v);
            return 6;
        }
        if (v >= 0xDC00 && v <= 0xDFFF) {
            appendPlaceholder(out, v);
            return 6;
        }
        appendReadable(out, v);
        return 6;
    }

    private static int readHex4(String s, int start) {
        if (start < 0 || start + 4 > s.length()) {
            return -1;
        }
        int v = 0;
        for (int k = 0; k < 4; k++) {
            int d = Character.digit(s.charAt(start + k), 16);
            if (d < 0) {
                return -1;
            }
            v = (v << 4) | d;
        }
        return v;
    }

    private static void appendReadable(StringBuilder out, int cp) {
        if (isUnreadable(cp)) {
            appendPlaceholder(out, cp);
        } else {
            out.appendCodePoint(cp);
        }
    }

    private static boolean isUnreadable(int cp) {
        if (cp < 0x20 || cp == 0x7F) {
            return true;
        }
        if (cp >= 0xD800 && cp <= 0xDFFF) {
            return true;
        }
        int type = Character.getType(cp);
        return type == Character.FORMAT
                || type == Character.UNASSIGNED
                || type == Character.LINE_SEPARATOR
                || type == Character.PARAGRAPH_SEPARATOR;
    }

    private static void appendPlaceholder(StringBuilder out, int cp) {
        out.append('⟨').append("U+");
        String hex = Integer.toHexString(cp).toUpperCase(java.util.Locale.ROOT);
        for (int k = hex.length(); k < 4; k++) {
            out.append('0');
        }
        out.append(hex).append('⟩');
    }
}
