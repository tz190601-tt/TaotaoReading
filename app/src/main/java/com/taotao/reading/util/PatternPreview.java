package com.taotao.reading.util;

/**
 * 把净化规则的 pattern / replacement 转成「可读预览」字符串，仅用于列表显示，不改存储值。
 *
 * <p>背景：Legado 生态的净化规则里，pattern 常以正则的 unicode 转义写法存储，
 * 例如 {@code [\\u4e00-\\u9fa5]}、{@code \\u3000}（全角空格）——这是合法存储值，
 * Java 正则引擎可直接识别，但原样显示在列表里就像乱码。本类只做显示层解码：</p>
 * <ul>
 *   <li>字面 {@code \\uXXXX}（反斜杠 + u + 4 位十六进制）解码为对应字符；
 *       高低代理对（如 {@code \\uD83D\\uDE00}）正确合并为一个码点。</li>
 *   <li>解码结果（以及原文中直接存在的字符）若为控制字符（&lt; 0x20 或 0x7F）、
 *       行/段分隔符、不可见格式字符（{@link Character#FORMAT}，如 U+200B 零宽空格、
 *       U+FEFF、U+00AD 软连字符）、未分配码点或孤代理项，统一以占位符
 *       {@code ⟨U+XXXX⟩} 显示，避免方框、空白和布局被控制字符打乱。</li>
 *   <li>转义反斜杠 {@code \\} 原样保留，且其后的 {@code u} 不再构成 unicode 转义：
 *       {@code \\u0041} 在正则语义里是字面文本「\u0041」，预览保持原样。</li>
 *   <li>其他转义（{@code \\d}、{@code \\s}、字面两字符的 {@code \\n}、{@code \\.} 等
 *       正则写法）一律原样保留，不做任何改动；不完整的 {@code \\u} 序列（如
 *       {@code \\u12}、{@code \\uZZZZ}）同样原样保留。</li>
 *   <li>输入 null 返回 ""。</li>
 * </ul>
 */
public final class PatternPreview {

    private PatternPreview() {
    }

    /** 生成可读预览；null 返回 ""。 */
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
                    // 转义反斜杠：原样保留两个字符，其后的 u 不再构成 \\u 转义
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
                    // 不是合法的 \\uXXXX：落入下方按普通字符原样输出反斜杠
                }
                // 其他转义：只输出反斜杠本身，下一字符走正常流程（\\d \\n \\. 等保持原样）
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

    /**
     * 尝试解码 s 中从 backslashPos 开始的 {@code \\uXXXX}（backslashPos 处为反斜杠、下一位为 u）。
     * 成功则把可读结果追加到 out 并返回消耗的字符数（普通 6；代理对 12）；4 位十六进制不合法返回 0。
     */
    private static int decodeUnicodeEscape(String s, int backslashPos, StringBuilder out) {
        int v = readHex4(s, backslashPos + 2);
        if (v < 0) {
            return 0;
        }
        if (v >= 0xD800 && v <= 0xDBFF) {
            // 高代理项：紧跟合法低代理项的 \\uXXXX 才合并
            int j = backslashPos + 6;
            if (j + 1 < s.length() && s.charAt(j) == '\\' && s.charAt(j + 1) == 'u') {
                int lo = readHex4(s, j + 2);
                if (lo >= 0xDC00 && lo <= 0xDFFF) {
                    appendReadable(out, Character.toCodePoint((char) v, (char) lo));
                    return 12;
                }
            }
            appendPlaceholder(out, v); // 孤高代理项：占位显示，不输出残缺字符
            return 6;
        }
        if (v >= 0xDC00 && v <= 0xDFFF) {
            appendPlaceholder(out, v); // 孤低代理项
            return 6;
        }
        appendReadable(out, v);
        return 6;
    }

    /** 读 4 位十六进制，任一位非法或越界返回 -1。 */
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

    /** 可读则原样追加，不可读（控制/不可见/未分配/代理项）则追加 ⟨U+XXXX⟩ 占位符。 */
    private static void appendReadable(StringBuilder out, int cp) {
        if (isUnreadable(cp)) {
            appendPlaceholder(out, cp);
        } else {
            out.appendCodePoint(cp);
        }
    }

    private static boolean isUnreadable(int cp) {
        if (cp < 0x20 || cp == 0x7F) {
            return true; // C0/C1(DEL) 控制字符
        }
        if (cp >= 0xD800 && cp <= 0xDFFF) {
            return true; // 孤代理项，渲染为方框
        }
        int type = Character.getType(cp);
        return type == Character.FORMAT        // 不可见格式字符：零宽空格、双向控制、软连字符等
                || type == Character.UNASSIGNED // 未分配码点，字体无字形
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
