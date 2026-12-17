package com.taotao.wanxiang.util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class ReplaceRulesTest {

private static int failures = 0;

private ReplaceRulesTest() {
}

private static void check(String name, boolean cond) {
if (cond) {
System.out.println("ok - " + name);
} else {
failures++;
System.out.println("FAIL - " + name);
}
}

private static void checkEquals(String name, Object expected, Object actual) {
boolean ok = expected == null? actual == null: expected.equals(actual);
if (!ok) {
System.out.println(" expected: " + expected);
System.out.println(" actual: " + actual);
}
check(name, ok);
}

private static ReplaceRules.Rule rule(String pattern, String replacement) {
return new ReplaceRules.Rule("t", pattern, replacement, true);
}

public static void main(String[] args) {

List<ReplaceRules.Rule> ordered = Arrays.asList(
rule("foo", "bar"),
rule("bar", "baz"));
checkEquals("顺序应用多条", "baz baz",
ReplaceRules.apply("foo foo", ordered));

checkEquals("$1 分组替换", "第12章 开始",
ReplaceRules.apply("Chapter 12 开始",
Arrays.asList(rule("Chapter\\s+(\\d+)", "第$1章"))));

checkEquals("非法正则跳过", "clean!",
ReplaceRules.apply("dirty!",
Arrays.asList(rule("([", "x"), rule("dirty", "clean"))));

checkEquals("未启用规则不应用", "keep",
ReplaceRules.apply("keep",
Arrays.asList(new ReplaceRules.Rule("t", "keep", "gone", false))));

checkEquals("空 pattern 跳过", "abc",
ReplaceRules.apply("abc", Arrays.asList(rule("", "x"))));

checkEquals("null pattern 跳过", "abc",
ReplaceRules.apply("abc", Arrays.asList(rule(null, "x"))));
checkEquals("null replacement 按空串删除", "ac",
ReplaceRules.apply("abc", Arrays.asList(rule("b", null))));
List<ReplaceRules.Rule> withNull = new ArrayList<ReplaceRules.Rule>();
withNull.add(null);
withNull.add(rule("a", "A"));
checkEquals("null 规则项跳过", "Abc", ReplaceRules.apply("abc", withNull));

checkEquals("null 文本返回 null", null,
ReplaceRules.apply(null, Arrays.asList(rule("a", "b"))));
checkEquals("null 规则表原样返回", "abc", ReplaceRules.apply("abc", null));
checkEquals("空规则表原样返回", "abc",
ReplaceRules.apply("abc", new ArrayList<ReplaceRules.Rule>()));

checkEquals("非法 $ 引用跳过不抛", "abc",
ReplaceRules.apply("abc", Arrays.asList(rule("b", "$9"))));

String ad = "【广告】";
String body = "正文" + ad + "内容";
checkEquals("书源风格 纯正则删除", "正文内容",
ReplaceRules.applySourceStyle(body, ad));

checkEquals("书源风格 ## 替换", "正文[净化]内容",
ReplaceRules.applySourceStyle(body, ad + "##[净化]"));

checkEquals("书源风格 首个 ## 切分 + $1", "a<1##x>b",
ReplaceRules.applySourceStyle("a(1)b", "\\((\\d+)\\)##<$1##x>"));

checkEquals("书源风格 空 replaceRegex 原样", "abc",
ReplaceRules.applySourceStyle("abc", ""));
checkEquals("书源风格 null replaceRegex 原样", "abc",
ReplaceRules.applySourceStyle("abc", null));
checkEquals("书源风格 非法正则跳过", "abc",
ReplaceRules.applySourceStyle("abc", "([##x"));
checkEquals("书源风格 null 文本返回 null", null,
ReplaceRules.applySourceStyle(null, "a##b"));

ReplaceRules.jsEvaluator = null;
checkEquals("@js: 未接线跳过不毁文", "他們每個人",
ReplaceRules.apply("他們每個人",
Arrays.asList(rule("(.|\n)*", "@js:\nvar r = result\nr=r.replace(/們/g,'们')"))));

ReplaceRules.jsEvaluator = (js, matched) -> matched.replace('們', '们').replace('個', '个');
checkEquals("@js: 逐匹配求值", "他们每个人",
ReplaceRules.apply("他們每個人",
Arrays.asList(rule("(.|\n)*", "@js:\nvar r = result"))));

ReplaceRules.jsEvaluator = (js, matched) -> null;
checkEquals("@js: 求值 null 保留原文", "他們",
ReplaceRules.apply("他們",
Arrays.asList(rule("他", "@js:whatever"))));

ReplaceRules.jsEvaluator = (js, matched) -> { throw new RuntimeException("boom"); };
checkEquals("@js: 求值异常跳过", "他們",
ReplaceRules.apply("他們",
Arrays.asList(rule("他", "@js:whatever"))));
ReplaceRules.jsEvaluator = null;

if (failures == 0) {
System.out.println("PASS");
} else {
System.out.println("FAIL (" + failures + " assertions failed)");
System.exit(1);
}
}
}
