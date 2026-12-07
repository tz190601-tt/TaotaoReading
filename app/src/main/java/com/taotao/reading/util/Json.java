package com.taotao.reading.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 纯 Java 的 JSON 解析/序列化工具，无第三方依赖。
 *
 * 类型约定：
 * <ul>
 *   <li>对象 -&gt; LinkedHashMap&lt;String, Object&gt;（保留键顺序）</li>
 *   <li>数组 -&gt; ArrayList&lt;Object&gt;</li>
 *   <li>字符串 -&gt; String（支持全部转义与 \\uXXXX，包括代理对）</li>
 *   <li>数字 -&gt; Double（整数也统一为 Double；输出时若为整数值则去掉小数点）</li>
 *   <li>true/false -&gt; Boolean；null -&gt; Java null</li>
 * </ul>
 */
public final class Json {

    private Json() {
    }

    // ------------------------------------------------------------------ 解析

    /** 解析 JSON 文本，非法输入抛 RuntimeException（消息带出错位置）。 */
    public static Object parse(String s) {
        if (s == null) {
            throw new RuntimeException("JSON parse error at position 0: null input");
        }
        Parser p = new Parser(s);
        Object v = p.parseValue();
        p.skipWs();
        if (!p.atEnd()) {
            throw p.error("trailing characters after value");
        }
        return v;
    }

    private static final class Parser {
        private final String s;
        private int pos;

        Parser(String s) {
            this.s = s;
        }

        boolean atEnd() {
            return pos >= s.length();
        }

        RuntimeException error(String msg) {
            return new RuntimeException("JSON parse error at position " + pos + ": " + msg);
        }

        void skipWs() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    pos++;
                } else {
                    break;
                }
            }
        }

        private char peek() {
            if (pos >= s.length()) {
                throw error("unexpected end of input");
            }
            return s.charAt(pos);
        }

        Object parseValue() {
            skipWs();
            char c = peek();
            switch (c) {
                case '{':
                    return parseObject();
                case '[':
                    return parseArray();
                case '"':
                    return parseString();
                case 't':
                    expectLiteral("true");
                    return Boolean.TRUE;
                case 'f':
                    expectLiteral("false");
                    return Boolean.FALSE;
                case 'n':
                    expectLiteral("null");
                    return null;
                default:
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        return parseNumber();
                    }
                    throw error("unexpected character '" + c + "'");
            }
        }

        private void expectLiteral(String lit) {
            if (!s.startsWith(lit, pos)) {
                throw error("invalid literal, expected " + lit);
            }
            pos += lit.length();
        }

        /** 嵌套深度上限：防恶意深层嵌套 JSON 把递归解析打成 StackOverflowError。 */
        private static final int MAX_DEPTH = 256;
        private int depth;

        private void enterDepth() {
            if (++depth > MAX_DEPTH) {
                throw error("JSON nesting deeper than " + MAX_DEPTH);
            }
        }

        private Map<String, Object> parseObject() {
            enterDepth();
            try {
                return parseObjectInner();
            } finally {
                depth--;
            }
        }

        private Map<String, Object> parseObjectInner() {
            LinkedHashMap<String, Object> map = new LinkedHashMap<String, Object>();
            pos++; // '{'
            skipWs();
            if (peek() == '}') {
                pos++;
                return map;
            }
            while (true) {
                skipWs();
                if (peek() != '"') {
                    throw error("expected string key in object");
                }
                String key = parseString();
                skipWs();
                if (peek() != ':') {
                    throw error("expected ':' after object key");
                }
                pos++;
                Object value = parseValue();
                map.put(key, value);
                skipWs();
                char c = peek();
                if (c == ',') {
                    pos++;
                } else if (c == '}') {
                    pos++;
                    return map;
                } else {
                    throw error("expected ',' or '}' in object");
                }
            }
        }

        private List<Object> parseArray() {
            enterDepth();
            try {
                return parseArrayInner();
            } finally {
                depth--;
            }
        }

        private List<Object> parseArrayInner() {
            ArrayList<Object> list = new ArrayList<Object>();
            pos++; // '['
            skipWs();
            if (peek() == ']') {
                pos++;
                return list;
            }
            while (true) {
                list.add(parseValue());
                skipWs();
                char c = peek();
                if (c == ',') {
                    pos++;
                } else if (c == ']') {
                    pos++;
                    return list;
                } else {
                    throw error("expected ',' or ']' in array");
                }
            }
        }

        private String parseString() {
            // 调用方已确认当前字符为 '"'
            pos++; // '"'
            StringBuilder sb = new StringBuilder();
            while (true) {
                if (pos >= s.length()) {
                    throw error("unterminated string");
                }
                char c = s.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c == '\\') {
                    if (pos >= s.length()) {
                        throw error("unterminated escape sequence");
                    }
                    char e = s.charAt(pos++);
                    switch (e) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u': sb.append(parseUnicodeEscape()); break;
                        default:
                            throw error("invalid escape character '\\" + e + "'");
                    }
                } else if (c < 0x20) {
                    throw error("unescaped control character in string");
                } else {
                    sb.append(c);
                }
            }
        }

        private String parseUnicodeEscape() {
            int hi = readHex4();
            // 高代理项后面紧跟 \\uXXXX 低代理项时拼成一个码点
            if (hi >= 0xD800 && hi <= 0xDBFF
                    && pos + 1 < s.length()
                    && s.charAt(pos) == '\\' && s.charAt(pos + 1) == 'u') {
                int save = pos;
                pos += 2;
                int lo = readHex4();
                if (lo >= 0xDC00 && lo <= 0xDFFF) {
                    int cp = 0x10000 + ((hi - 0xD800) << 10) + (lo - 0xDC00);
                    return new String(Character.toChars(cp));
                }
                // 不是合法低代理项：回退，只输出高代理项本身，后半段按普通转义继续解析
                pos = save;
            }
            return String.valueOf((char) hi);
        }

        private int readHex4() {
            if (pos + 4 > s.length()) {
                throw error("incomplete \\u escape");
            }
            int v = 0;
            for (int i = 0; i < 4; i++) {
                char c = s.charAt(pos++);
                int d = Character.digit(c, 16);
                if (d < 0) {
                    throw error("invalid hex digit '" + c + "' in \\u escape");
                }
                v = (v << 4) | d;
            }
            return v;
        }

        private Double parseNumber() {
            int start = pos;
            if (peek() == '-') {
                pos++;
            }
            // 整数部分
            if (pos >= s.length()) {
                throw error("invalid number");
            }
            char c = s.charAt(pos);
            if (c == '0') {
                pos++;
            } else if (c >= '1' && c <= '9') {
                while (pos < s.length() && isDigit(s.charAt(pos))) {
                    pos++;
                }
            } else {
                throw error("invalid number");
            }
            // 小数部分
            if (pos < s.length() && s.charAt(pos) == '.') {
                pos++;
                if (pos >= s.length() || !isDigit(s.charAt(pos))) {
                    throw error("invalid number: digit expected after '.'");
                }
                while (pos < s.length() && isDigit(s.charAt(pos))) {
                    pos++;
                }
            }
            // 指数部分
            if (pos < s.length() && (s.charAt(pos) == 'e' || s.charAt(pos) == 'E')) {
                pos++;
                if (pos < s.length() && (s.charAt(pos) == '+' || s.charAt(pos) == '-')) {
                    pos++;
                }
                if (pos >= s.length() || !isDigit(s.charAt(pos))) {
                    throw error("invalid number: digit expected in exponent");
                }
                while (pos < s.length() && isDigit(s.charAt(pos))) {
                    pos++;
                }
            }
            String num = s.substring(start, pos);
            try {
                double d = Double.parseDouble(num);
                if (Double.isInfinite(d)) {
                    // 1e999 之类：不静默变 Infinity（stringify 会输出 null 篡改数据）
                    throw error("number out of range '" + num + "'");
                }
                return d;
            } catch (NumberFormatException e) {
                throw error("invalid number '" + num + "'");
            }
        }

        private static boolean isDigit(char c) {
            return c >= '0' && c <= '9';
        }
    }

    // ------------------------------------------------------------------ 序列化

    /** 把 Map/List/String/Number/Boolean/null 序列化为 JSON 文本。 */
    public static String stringify(Object o) {
        StringBuilder sb = new StringBuilder();
        writeValue(sb, o, 0);
        return sb.toString();
    }

    private static void writeValue(StringBuilder sb, Object o, int depth) {
        if (depth > 256) {
            // 深层/自引用结构：抛错而非栈溢出
            throw new IllegalArgumentException("JSON structure too deep (cyclic?)");
        }
        if (o == null) {
            sb.append("null");
        } else if (o instanceof String) {
            writeString(sb, (String) o);
        } else if (o instanceof Boolean) {
            sb.append(((Boolean) o).booleanValue() ? "true" : "false");
        } else if (o instanceof Number) {
            sb.append(numberToString((Number) o));
        } else if (o instanceof Map) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) o).entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                writeString(sb, String.valueOf(e.getKey()));
                sb.append(':');
                writeValue(sb, e.getValue(), depth + 1);
            }
            sb.append('}');
        } else if (o instanceof Iterable) {
            sb.append('[');
            boolean first = true;
            for (Object item : (Iterable<?>) o) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                writeValue(sb, item, depth + 1);
            }
            sb.append(']');
        } else {
            // 兜底：其它类型按字符串处理
            writeString(sb, String.valueOf(o));
        }
    }

    /** 位置 i 的代理项是否为孤代理（高代理后未跟低代理 / 低代理前无高代理）。 */
    private static boolean isLoneSurrogate(String s, int i) {
        char c = s.charAt(i);
        if (Character.isHighSurrogate(c)) {
            return i + 1 >= s.length() || !Character.isLowSurrogate(s.charAt(i + 1));
        }
        if (Character.isLowSurrogate(c)) {
            return i == 0 || !Character.isHighSurrogate(s.charAt(i - 1));
        }
        return false;
    }

    private static void writeString(StringBuilder sb, String str) {
        sb.append('"');
        for (int i = 0; i < str.length(); i++) {
            char c = str.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    // v2.0.1：孤代理项（解析 \uD800 类畸形转义的产物）一并转义
                    // 输出——原样直出后按 UTF-8 编码会成非法字节、下游解析失败
                    if (c < 0x20 || isLoneSurrogate(str, i)) {
                        sb.append("\\u");
                        String hex = Integer.toHexString(c);
                        for (int j = hex.length(); j < 4; j++) {
                            sb.append('0');
                        }
                        sb.append(hex);
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
    }

    /**
     * 数字转字符串：Double 若为整数值（且在 long 可精确表示范围内）输出无小数点形式，
     * 避免 3.0 这类输出；NaN/Infinity 按 JSON 规范输出 null。
     */
    static String numberToString(Number n) {
        if (n instanceof Double || n instanceof Float) {
            double d = n.doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                return "null";
            }
            if (d == Math.floor(d) && Math.abs(d) < 1e15) {
                return Long.toString((long) d);
            }
            return Double.toString(d);
        }
        return n.toString();
    }

    // ------------------------------------------------------------------ 类型转换/取值

    /** 转为对象 Map；不是 Map 时返回空 LinkedHashMap（不为 null）。 */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> asObject(Object o) {
        if (o instanceof Map) {
            return (Map<String, Object>) o;
        }
        return new LinkedHashMap<String, Object>();
    }

    /** 转为数组 List；不是 List 时返回空 ArrayList（不为 null）。 */
    @SuppressWarnings("unchecked")
    public static List<Object> asArray(Object o) {
        if (o instanceof List) {
            return (List<Object>) o;
        }
        return new ArrayList<Object>();
    }

    /**
     * 任意值转字符串：null 返回 def；Number 走整数去尾零规则；Boolean 输出 true/false；
     * 其余用 String.valueOf。
     */
    public static String asString(Object o, String def) {
        if (o == null) {
            return def;
        }
        if (o instanceof String) {
            return (String) o;
        }
        if (o instanceof Number) {
            return numberToString((Number) o);
        }
        if (o instanceof Boolean) {
            return ((Boolean) o).booleanValue() ? "true" : "false";
        }
        return String.valueOf(o);
    }

    /** 从 Map 中取字符串值，缺失/为 null 时返回 def。 */
    public static String getString(Map<String, Object> m, String key, String def) {
        if (m == null) {
            return def;
        }
        Object v = m.get(key);
        if (v == null) {
            return def;
        }
        return asString(v, def);
    }

    /** 从 Map 中取布尔值，兼容 Boolean、Number（非 0 为 true）、"true"/"false" 字符串。 */
    public static boolean getBool(Map<String, Object> m, String key, boolean def) {
        if (m == null) {
            return def;
        }
        Object v = m.get(key);
        if (v == null) {
            return def;
        }
        if (v instanceof Boolean) {
            return ((Boolean) v).booleanValue();
        }
        if (v instanceof Number) {
            return ((Number) v).doubleValue() != 0;
        }
        if (v instanceof String) {
            String s = ((String) v).trim();
            if ("true".equalsIgnoreCase(s)) {
                return true;
            }
            if ("false".equalsIgnoreCase(s)) {
                return false;
            }
        }
        return def;
    }
}
