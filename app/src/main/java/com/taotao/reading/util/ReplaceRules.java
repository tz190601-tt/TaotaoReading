package com.taotao.reading.util;

import java.util.List;
import java.util.regex.Pattern;

/**
 * 净化规则引擎（纯 JVM，零 Android 依赖）：把一组正则替换规则按顺序应用到文本。
 * 规则可能来自全局净化规则（data.ReplaceDao）或书源 ruleContent.replaceRegex。
 * 任何一条规则出错（非法正则等）只跳过该条，整体绝不抛异常。
 */
public final class ReplaceRules {

    private ReplaceRules() {
    }

    /** 单条替换规则。 */
    public static class Rule {
        public String name;
        public String pattern;
        public String replacement;
        public boolean enabled;

        public Rule(String name, String pattern, String replacement, boolean enabled) {
            this.name = name;
            this.pattern = pattern;
            this.replacement = replacement;
            this.enabled = enabled;
        }
    }

    /**
     * 按列表顺序逐条应用启用规则。text 为 null 返回 null；
     * 空 pattern / 编译失败的规则跳过；replacement 为 null 按 "" 处理，
     * 其中 $1 等反向引用按 Matcher.replaceAll 语义解释。
     */
    public static String apply(String text, List<Rule> rules) {
        if (text == null) {
            return null;
        }
        String out = text;
        try {
            if (rules == null) {
                return out;
            }
            for (Rule r : rules) {
                if (r == null || !r.enabled) {
                    continue;
                }
                out = applyOne(out, r.pattern, r.replacement);
            }
        } catch (Throwable ignored) {
            // 兜底：返回已处理的部分，绝不抛异常
        }
        return out;
    }

    /**
     * 书源 replaceRegex 的单条风格：{@code pattern##replacement} 按首个 "##" 切分
     * （与 Legado AnalyzeRule 的 ## 语义一致），无 "##" 时 replacement 为 ""（纯删除）。
     * SourceEngine 的详情/正文净化走这里。
     */
    public static String applySourceStyle(String text, String replaceRegex) {
        if (text == null) {
            return null;
        }
        try {
            if (replaceRegex == null || replaceRegex.isEmpty()) {
                return text;
            }
            String pattern = replaceRegex;
            String replacement = "";
            int idx = replaceRegex.indexOf("##");
            if (idx >= 0) {
                pattern = replaceRegex.substring(0, idx);
                replacement = replaceRegex.substring(idx + 2);
            }
            return applyOne(text, pattern, replacement);
        } catch (Throwable ignored) {
            return text;
        }
    }

    /** 应用单条规则：空 pattern / 编译或替换异常时原样返回。 */
    private static String applyOne(String text, String pattern, String replacement) {
        if (text == null) {
            return null;
        }
        if (pattern == null || pattern.isEmpty()) {
            return text;
        }
        Pattern p;
        try {
            p = Pattern.compile(pattern);
        } catch (Throwable e) {
            return text; // 非法正则跳过
        }
        try {
            return p.matcher(text).replaceAll(replacement == null ? "" : replacement);
        } catch (Throwable e) {
            // replacement 中的非法 $ 引用等：跳过该条
            return text;
        }
    }
}
