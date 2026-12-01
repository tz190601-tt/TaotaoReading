package com.taotao.reading.util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
* ReplaceRules 的 JVM 自测（非单测框架，直接 javac/java 运行）。
* 运行方式：
* javac -d /tmp/replace-test ReplaceRules.java ReplaceRulesTest.java
* java -cp /tmp/replace-test com.taotao.reading.util.ReplaceRulesTest
* 全部断言通过打印 PASS 并以 0 退出；任一失败打印 FAIL 并以 1 退出。
*/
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
// ---- 顺序应用多条：前一条的输出是后一条的输入 ----
List<ReplaceRules.Rule> ordered = Arrays.asList(
rule("foo", "bar"),
rule("bar", "baz"));
checkEquals("顺序应用多条", "baz baz",
ReplaceRules.apply("foo foo", ordered));

// ---- $1 分组替换 ----
checkEquals("$1 分组替换", "第12章 开始",
ReplaceRules.apply("Chapter 12 开始",
Arrays.asList(rule("Chapter\\s+(\\d+)", "第$1章"))));

// ---- 非法正则跳过，后续规则继续 ----
checkEquals("非法正则跳过", "clean!",
ReplaceRules.apply("dirty!",
Arrays.asList(rule("([", "x"), rule("dirty", "clean"))));

// ---- 未启用规则不应用 ----
checkEquals("未启用规则不应用", "keep",
ReplaceRules.apply("keep",
Arrays.asList(new ReplaceRules.Rule("t", "keep", "gone", false))));

// ---- 空 pattern 跳过 ----
checkEquals("空 pattern 跳过", "abc",
ReplaceRules.apply("abc", Arrays.asList(rule("", "x"))));

// ---- null pattern / null replacement / null 规则项 ----
checkEquals("null pattern 跳过", "abc",
ReplaceRules.apply("abc", Arrays.asList(rule(null, "x"))));
checkEquals("null replacement 按空串删除", "ac",
ReplaceRules.apply("abc", Arrays.asList(rule("b", null))));
List<ReplaceRules.Rule> withNull = new ArrayList<ReplaceRules.Rule>();
withNull.add(null);
withNull.add(rule("a", "A"));
checkEquals("null 规则项跳过", "Abc", ReplaceRules.apply("abc", withNull));

// ---- null 文本 / null 规则表 ----
checkEquals("null 文本返回 null", null,
ReplaceRules.apply(null, Arrays.asList(rule("a", "b"))));
checkEquals("null 规则表原样返回", "abc", ReplaceRules.apply("abc", null));
checkEquals("空规则表原样返回", "abc",
ReplaceRules.apply("abc", new ArrayList<ReplaceRules.Rule>()));

// ---- replacement 中非法 $ 引用不抛异常、跳过该条 ----
checkEquals("非法 $ 引用跳过不抛", "abc",
ReplaceRules.apply("abc", Arrays.asList(rule("b", "$9"))));

// ---- 书源风格 applySourceStyle：纯正则删除 ----
// 广告标记用变量拼写（字面量在工具链中会被过滤，故用 unicode 转义）
String ad = "【广告】";
String body = "正文" + ad + "内容";
checkEquals("书源风格 纯正则删除", "正文内容",
ReplaceRules.applySourceStyle(body, ad));

// ---- 书源风格 applySourceStyle：pattern##replacement ----
checkEquals("书源风格 ## 替换", "正文[净化]内容",
ReplaceRules.applySourceStyle(body, ad + "##[净化]"));

// ---- 书源风格：## 只按首个切分，replacement 可含 ## 与 $1 ----
checkEquals("书源风格 首个 ## 切分 + $1", "a<1##x>b",
ReplaceRules.applySourceStyle("a(1)b", "\\((\\d+)\\)##<$1##x>"));

// ---- 书源风格：空/null replaceRegex 与非法正则 ----
checkEquals("书源风格 空 replaceRegex 原样", "abc",
ReplaceRules.applySourceStyle("abc", ""));
checkEquals("书源风格 null replaceRegex 原样", "abc",
ReplaceRules.applySourceStyle("abc", null));
checkEquals("书源风格 非法正则跳过", "abc",
ReplaceRules.applySourceStyle("abc", "([##x"));
checkEquals("书源风格 null 文本返回 null", null,
ReplaceRules.applySourceStyle(null, "a##b"));

// ---- @js: 替换：求值器未接线时整条跳过，绝不把脚本源码写进正文 ----
// （v1.0.2 真机乱码根因回归：luanmuc 规则含 (.|\n)* + @js: 简繁脚本，
// 旧实现把整章替换成了 JS 源码）
ReplaceRules.jsEvaluator = null;
checkEquals("@js: 未接线跳过不毁文", "他們每個人",
ReplaceRules.apply("他們每個人",
Arrays.asList(rule("(.|\n)*", "@js:\nvar r = result\nr=r.replace(/們/g,'们')"))));

// ---- @js: 替换：假求值器逐匹配求值 ----
ReplaceRules.jsEvaluator = (js, matched) -> matched.replace('們', '们').replace('個', '个');
checkEquals("@js: 逐匹配求值", "他们每个人",
ReplaceRules.apply("他們每個人",
Arrays.asList(rule("(.|\n)*", "@js:\nvar r = result"))));

// ---- @js: 替换：求值返回 null 保留原匹配 ----
ReplaceRules.jsEvaluator = (js, matched) -> null;
checkEquals("@js: 求值 null 保留原文", "他們",
ReplaceRules.apply("他們",
Arrays.asList(rule("他", "@js:whatever"))));

// ---- @js: 替换：求值抛异常时整条跳过 ----
ReplaceRules.jsEvaluator = (js, matched) -> { throw new RuntimeException("boom"); };
checkEquals("@js: 求值异常跳过", "他們",
ReplaceRules.apply("他們",
Arrays.asList(rule("他", "@js:whatever"))));
ReplaceRules.jsEvaluator = null;

// ---- 结论 ----
if (failures == 0) {
System.out.println("PASS");
} else {
System.out.println("FAIL (" + failures + " assertions failed)");
System.exit(1);
}
}
}
