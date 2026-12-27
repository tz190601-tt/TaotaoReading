package com.taotao.wanxiang.util;

import java.util.List;
import java.util.regex.Pattern;

public final class ChapterRulesTest {
    private static final ReplaceRules.Rule SCRIPT = new ReplaceRules.Rule("script", "a", "@js:x", true);

    public static void main(String[] args) {
        ReplaceRules.JsEvaluator previous = ReplaceRules.jsEvaluator;
        try {
            String atLimit = "x".repeat(8_000_000);
            ReplaceRules.jsEvaluator = (js, match) -> atLimit;
            require("ab".equals(ReplaceRules.apply("ab", List.of(SCRIPT))), "保留尾部后超限须回退原文");
            require("ba".equals(ReplaceRules.apply("ba", List.of(SCRIPT))), "保留前缀后超限须回退原文");
            require(atLimit.equals(ReplaceRules.apply("a", List.of(SCRIPT))), "等于上限允许替换");
            ReplaceRules.jsEvaluator = (js, match) -> "$1\\金";
            require("甲$1\\金乙$1\\金丙".equals(ReplaceRules.apply("甲a乙a丙", List.of(SCRIPT))),
                    "脚本结果中的反斜线和美元符号按字面保留");
            String literal = "a" + (char) 0 + Pattern.DOTALL;
            ReplaceRules.compileCached("a", Pattern.DOTALL);
            require(ReplaceRules.compileCached(literal, 0).matcher(literal).matches(), "缓存键不能混淆正则与标志");
            ReplaceRules reader = new ReplaceRules();
            for (String pattern : List.of("ABC", "ABC?", "AB{0,2}", "aBc|abc", "abc.*",
                    "a(?i)bc", "(?i)abc", "甲乙丙*", "^甲乙", "甲乙[丙丁]", "甲乙\\d", "甲乙😀?")) {
                for (String text : List.of("ABC", "abC", "abc", "A", "AB", "甲乙", "甲乙丁3", "甲乙😀")) {
                    var rule = new ReplaceRules.Rule(pattern, pattern, "#", true);
                    String expected = Pattern.compile(pattern).matcher(text).replaceAll("#");
                    require(expected.equals(reader.applyChapter(text, List.of(rule), () -> false)), pattern);
                }
            }
            int[] calls = {0};
            ReplaceRules.jsEvaluator = (js, match) -> {
                calls[0]++;
                return "x";
            };
            var rules = List.of(SCRIPT, new ReplaceRules.Rule("after", "x", "@js:next", true));
            require("aa".equals(reader.applyChapter("aa", rules, () -> true)) && calls[0] == 0,
                    "已取消的章节不运行脚本");
            require("aa".equals(reader.applyChapter("aa", rules, () -> calls[0] > 0)) && calls[0] == 1,
                    "换章停止后续匹配和后续规则，不返回半段结果");
            require("xx".equals(reader.applyChapter("aa", rules, () -> false)) && calls[0] == 5,
                    "当前章节继续正常执行");
            var edited = new ReplaceRules.Rule("edit", "a", "1", true);
            require("1b".equals(reader.applyChapter("ab", List.of(edited), () -> false)), "首次执行");
            edited.replacement = "2";
            require("2b".equals(reader.applyChapter("ab", List.of(edited), () -> false)), "替换内容修改立即生效");
            edited.pattern = "b";
            require("a2".equals(reader.applyChapter("ab", List.of(edited), () -> false)), "正则修改立即生效");
            edited.enabled = false;
            require("ab".equals(reader.applyChapter("ab", List.of(edited), () -> false)), "停用立即生效");
            ReplaceRules.jsEvaluator = (js, match) -> "|";
            var emptyMatch = new ReplaceRules.Rule("empty", "(?=乙)|$", "@js:separator", true);
            require("甲|乙|".equals(reader.applyChapter("甲乙", List.of(emptyMatch), () -> false)),
                    "零长度匹配保留间隔和结尾");
            for (int i = 0; i < 1500; i++) {
                String key = "rule-" + i;
                var rule = new ReplaceRules.Rule(key, key, "OK", true);
                require("OK".equals(reader.applyChapter(key, List.of(rule), () -> false)), "超过缓存容量后继续净化");
            }
            require("甲|乙|".equals(reader.applyChapter("甲乙", List.of(emptyMatch), () -> false)),
                    "淘汰后再次编译仍保持结果一致");
        } finally {
            ReplaceRules.jsEvaluator = previous;
        }
        System.out.println("ChapterRulesTest OK");
    }

    private static void require(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
    }
}
