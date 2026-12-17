package com.taotao.wanxiang.util;

import java.util.Locale;

public final class RuleDisplay {

    public static final String UNGROUPED = "未分组";

    private static final String[] GROUP_ORDER = {
            "广告净化", "内容清理", "禁词过滤", "和谐还原", "错字修正",
            "标点修正", "标题净化", "排版优化", "冗余清理", "内容修正", "英语翻译"
    };

    private RuleDisplay() {
    }

    public static String groupLabel(String group) {
        String g = group == null ? "" : group.trim();
        return g.isEmpty() ? UNGROUPED : g;
    }

    public static int groupRank(String group) {
        String g = groupLabel(group);
        for (int i = 0; i < GROUP_ORDER.length; i++) {
            if (GROUP_ORDER[i].equals(g)) return i;
        }
        return UNGROUPED.equals(g) ? 99 : 50;
    }

    public static String displayName(String name, String pattern, String group) {
        String cleaned = cleanName(name);
        if (cleaned.isEmpty()) return "未命名规则";
        if (needsMask(cleaned, name, pattern, group)) return mask(cleaned);
        return cleaned;
    }

    public static boolean needsMask(String cleaned, String name, String pattern, String group) {
        if ("禁词过滤".equals(groupLabel(group))) return true;
        if (pattern != null && cleaned.equals(pattern.trim())) return true;
        if (name != null && pattern != null && name.trim().equals(pattern.trim())) return true;
        if (cleaned.codePointCount(0, cleaned.length()) > 20) return true;
        for (int i = 0; i < cleaned.length(); i++) {
            char c = cleaned.charAt(i);
            if ("[](){}*+?^$|\\".indexOf(c) >= 0) return true;
        }
        return false;
    }

    public static String mask(String cleaned) {
        int cp = cleaned.codePointAt(0);
        return new String(Character.toChars(cp)) + "•••";
    }

    public static String cleanName(String name) {
        if (name == null) return "";
        String s = name.trim();
        int start = 0;
        while (start < s.length()) {
            int cp = s.codePointAt(start);
            if (Character.isLetterOrDigit(cp)) break;
            start += Character.charCount(cp);
        }
        int end = s.length();
        while (end > start) {
            int cp = s.codePointBefore(end);
            if (Character.isLetterOrDigit(cp) || cp == '）' || cp == '】') break;
            end -= Character.charCount(cp);
        }
        return s.substring(start, end).trim();
    }

    public static String actionLabel(String replacement) {
        if (replacement == null || replacement.isEmpty()) return "删除";
        if (replacement.startsWith("@js:")) return "脚本替换";
        return "替换";
    }

    public static String summary(String group, String replacement) {
        return groupLabel(group) + " · " + actionLabel(replacement);
    }

    public static boolean matches(String name, String group, String pattern,
                                  String replacement, String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return true;
        return contains(name, q) || contains(group, q)
                || contains(pattern, q) || contains(replacement, q);
    }

    private static boolean contains(String s, String q) {
        return s != null && s.toLowerCase(Locale.ROOT).contains(q);
    }
}
