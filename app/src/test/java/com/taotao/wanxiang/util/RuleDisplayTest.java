package com.taotao.wanxiang.util;

import com.taotao.wanxiang.data.ReplaceRule;

import java.util.List;

public final class RuleDisplayTest {

    private static int failures = 0;

    private RuleDisplayTest() {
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
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (!ok) {
            System.out.println("  expected=" + expected + " actual=" + actual);
        }
        check(name, ok);
    }

    public static void main(String[] args) {
        checkEquals("descriptive name kept",
                "正文非首尾的广告",
                RuleDisplay.displayName("🌈正文非首尾的广告", "(?<=\\n)广告", "广告净化"));
        checkEquals("hash prefix stripped",
                "网站净化",
                RuleDisplay.displayName("#网站净化", "x", "广告净化"));
        checkEquals("banned group always masked",
                "劳•••",
                RuleDisplay.displayName("劳资", "\\Q劳资\\E", "禁词过滤"));
        checkEquals("name equals pattern masked",
                "某•••",
                RuleDisplay.displayName("某词组", "某词组", "错字修正"));
        checkEquals("decor prefix cleaned",
                "八九",
                RuleDisplay.displayName("**/八九", "\\*\\*", "和谐还原"));
        checkEquals("regex meta name masked",
                "词•••",
                RuleDisplay.displayName("词[组]", "词[组]", "内容清理"));
        checkEquals("long raw name masked",
                "这•••",
                RuleDisplay.displayName("这是一个超过二十个字的原始句子片段拿来当规则名用啊", "x", "内容清理"));
        checkEquals("empty name fallback",
                "未命名规则",
                RuleDisplay.displayName("", "x", ""));
        checkEquals("summary delete",
                "广告净化 · 删除",
                RuleDisplay.summary("广告净化", ""));
        checkEquals("summary replace",
                "错字修正 · 替换",
                RuleDisplay.summary("错字修正", "正字"));
        checkEquals("summary script",
                "内容清理 · 脚本替换",
                RuleDisplay.summary("内容清理", "@js:result"));
        checkEquals("summary ungrouped",
                "未分组 · 删除",
                RuleDisplay.summary(null, null));
        check("group rank known order",
                RuleDisplay.groupRank("广告净化") < RuleDisplay.groupRank("禁词过滤"));
        check("ungrouped rank last",
                RuleDisplay.groupRank("") > RuleDisplay.groupRank("自定义组"));
        check("search matches pattern internally",
                RuleDisplay.matches("规则甲", "广告净化", "abcXYZ", "", "xyz"));
        check("search rejects miss",
                !RuleDisplay.matches("规则甲", "广告净化", "abc", "", "zzz"));
        check("empty query matches all",
                RuleDisplay.matches(null, null, null, null, " "));

        List<ReplaceRule> pack = BuiltinRulePack.builtinRules();
        checkEquals("builtin pack size", 1132, pack.size());
        int grouped = 0;
        int masked = 0;
        for (ReplaceRule r : pack) {
            if (r.group != null && !r.group.trim().isEmpty()) grouped++;
            String shown = RuleDisplay.displayName(r.name, r.pattern, r.group);
            if (shown.endsWith("•••")) masked++;
            String sum = RuleDisplay.summary(r.group, r.replacement);
            if (r.pattern != null && r.pattern.length() > 8 && sum.contains(r.pattern)) {
                check("summary never contains pattern", false);
                break;
            }
        }
        checkEquals("builtin pack all grouped", 1132, grouped);
        check("banned names masked in pack", masked >= 597);

        if (failures > 0) {
            System.out.println("RuleDisplayTest FAILED: " + failures);
            System.exit(1);
        }
        System.out.println("RuleDisplayTest OK");
    }
}
