package com.taotao.reading.util;

import java.util.List;
import java.util.Map;

/**
 * Json 的 JVM 自测（非单测框架，直接 javac/java 运行）。
 * 运行方式：
 *   javac -d /tmp/json-test Json.java JsonTest.java
 *   java -cp /tmp/json-test com.taotao.reading.util.JsonTest
 * 全部断言通过打印 PASS 并以 0 退出；任一失败打印 FAIL 并以 1 退出。
 */
public final class JsonTest {

    private static int failures = 0;

    private JsonTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok   - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static void checkEquals(String name, Object expected, Object actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (!ok) {
            System.out.println("     expected: " + expected);
            System.out.println("     actual  : " + actual);
        }
        check(name, ok);
    }

    public static void main(String[] args) {
        // ---- 基本解析 ----
        Object v = Json.parse("{\"a\":1,\"b\":\"x\",\"c\":[1,2.5,true,null],\"d\":{\"e\":\"f\"}}");
        Map<String, Object> m = Json.asObject(v);
        checkEquals("parse number as Double", 1.0d, m.get("a"));
        checkEquals("parse string", "x", m.get("b"));
        List<Object> arr = Json.asArray(m.get("c"));
        checkEquals("array size", 4, arr.size());
        checkEquals("array double", 2.5d, arr.get(1));
        checkEquals("array boolean", Boolean.TRUE, arr.get(2));
        check("array null", arr.get(3) == null);
        checkEquals("nested object", "f", Json.asObject(m.get("d")).get("e"));

        // ---- 字符串转义与 \\u ----
        checkEquals("escapes", "a\nb\t\"c\"\\d/e\bf\fg\rh",
                Json.parse("\"a\\nb\\t\\\"c\\\"\\\\d\\/e\\bf\\fg\\rh\""));
        checkEquals("unicode escape", "中文", Json.parse("\"\\u4e2d\\u6587\""));
        checkEquals("surrogate pair", "\uD83D\uDE00", Json.parse("\"\\ud83d\\ude00\""));
        checkEquals("empty string", "", Json.parse("\"\""));
        checkEquals("empty object", 0, Json.asObject(Json.parse("{}")).size());
        checkEquals("empty array", 0, Json.asArray(Json.parse("[]")).size());
        checkEquals("top-level null", null, Json.parse(" null "));
        checkEquals("top-level true", Boolean.TRUE, Json.parse("true"));
        checkEquals("negative/exponent number", -1250.0d, Json.parse("-1.25e3"));

        // ---- stringify 与往返 ----
        String src = "{\"name\":\"涛涛\",\"n\":3,\"f\":1.5,\"ok\":true,\"no\":false,"
                + "\"nil\":null,\"list\":[1,\"二\",{\"k\":\"v\"}]}";
        Object parsed = Json.parse(src);
        String out = Json.stringify(parsed);
        checkEquals("roundtrip stringify", src, out);
        Object reparsed = Json.parse(out);
        checkEquals("roundtrip re-parse equal", out, Json.stringify(reparsed));

        checkEquals("stringify escapes quote/newline", "\"a\\\"b\\nc\"",
                Json.stringify("a\"b\nc"));
        checkEquals("stringify control char", "\"\\u0001\"",
                Json.stringify("\u0001"));
        // v2.0.1：孤代理项序列化必须转义输出，不得直出非法字符
        checkEquals("stringify lone high surrogate escaped", "\"\\ud800\"",
                Json.stringify("\ud800"));
        checkEquals("stringify lone low surrogate escaped", "\"\\udc00\"",
                Json.stringify("\udc00"));
        checkEquals("stringify valid surrogate pair untouched", "\"😀\"",
                Json.stringify("\uD83D\uDE00"));
        checkEquals("stringify integer Double no decimal", "42",
                Json.stringify(42.0d));
        checkEquals("stringify fractional Double", "4.25",
                Json.stringify(4.25d));
        checkEquals("stringify Long", "7", Json.stringify(7L));
        checkEquals("stringify null", "null", Json.stringify(null));

        // ---- asString 整数处理 ----
        checkEquals("asString integer Double", "3", Json.asString(3.0d, "x"));
        checkEquals("asString negative integer Double", "-12", Json.asString(-12.0d, "x"));
        checkEquals("asString fractional Double", "3.5", Json.asString(3.5d, "x"));
        checkEquals("asString null -> def", "def", Json.asString(null, "def"));
        checkEquals("asString plain string", "hi", Json.asString("hi", "def"));
        checkEquals("asString boolean", "true", Json.asString(Boolean.TRUE, "def"));
        checkEquals("asString Integer", "9", Json.asString(9, "def"));

        // ---- getString / getBool ----
        Map<String, Object> gm = Json.asObject(Json.parse(
                "{\"s\":\"v\",\"n\":5,\"t\":true,\"one\":1,\"ts\":\"true\",\"fs\":\"false\"}"));
        checkEquals("getString hit", "v", Json.getString(gm, "s", "d"));
        checkEquals("getString number", "5", Json.getString(gm, "n", "d"));
        checkEquals("getString missing -> def", "d", Json.getString(gm, "zz", "d"));
        check("getBool Boolean", Json.getBool(gm, "t", false));
        check("getBool Number 1", Json.getBool(gm, "one", false));
        check("getBool string true", Json.getBool(gm, "ts", false));
        check("getBool string false", !Json.getBool(gm, "fs", true));
        check("getBool missing -> def", Json.getBool(gm, "zz", true));

        // ---- 非法输入必须抛带位置信息的 RuntimeException ----
        String[] bad = {
                "", "{", "{\"a\":}", "{\"a\":1,}", "[1,2", "\"unterminated",
                "tru", "01", "{\"a\" 1}", "[1,,2]", "\"bad\\x\"", "{'a':1}",
                "{\"a\":1} extra", "-"
        };
        for (String b : bad) {
            boolean threw = false;
            String msg = null;
            try {
                Json.parse(b);
            } catch (RuntimeException e) {
                threw = true;
                msg = e.getMessage();
            }
            check("invalid input throws: [" + b + "]", threw);
            check("error has position: [" + b + "]",
                    msg != null && msg.contains("position"));
        }

        // ---- 结论 ----
        if (failures == 0) {
            System.out.println("PASS");
        } else {
            System.out.println("FAIL (" + failures + " assertions failed)");
            System.exit(1);
        }
    }
}
