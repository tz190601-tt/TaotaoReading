package com.taotao.wanxiang.util;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ReplaceRules {

    private static final int MAX_JS_REPLACE_CHARS = 8_000_000;

    private ReplaceRules() {
    }

    public interface JsEvaluator {

        String evalReplace(String js, String matched);

        default String evalReplace(String js, String matched, long deadlineNanos) {
            return evalReplace(js, matched);
        }
    }

    public static volatile JsEvaluator jsEvaluator;

    private static final int PATTERN_CACHE_MAX = 256;
    private static final Map<String, Pattern> PATTERN_CACHE =
            new LinkedHashMap<String, Pattern>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Pattern> eldest) {
                    return size() > PATTERN_CACHE_MAX;
                }
            };

    private static Pattern compileCached(String pattern) {
        return compileCached(pattern, 0);
    }

    public static Pattern compileCached(String pattern, int flags) {
        if (pattern == null) {
            return null;
        }
        String key = flags == 0 ? pattern : pattern + "\u0000" + flags;
        synchronized (PATTERN_CACHE) {
            Pattern p = PATTERN_CACHE.get(key);
            if (p != null) {
                return p;
            }
        }
        Pattern p;
        try {
            p = Pattern.compile(pattern, flags);
        } catch (Throwable e) {
            return null;
        }
        synchronized (PATTERN_CACHE) {
            PATTERN_CACHE.put(key, p);
        }
        return p;
    }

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

    static final long TOTAL_TIMEOUT_MS = 12_000L;

    public static String apply(String text, List<Rule> rules) {
        return applyWithin(text, rules, TOTAL_TIMEOUT_MS);
    }

    static String applyWithin(String text, List<Rule> rules, long timeoutMs) {
        if (text == null) {
            return null;
        }
        String out = text;
        try {
            if (rules == null) {
                return out;
            }
            long deadline = RegexGuard.deadlineAfter(timeoutMs);
            for (Rule r : rules) {
                if (r == null || !r.enabled) {
                    continue;
                }
                if (RegexGuard.expired(deadline)) {
                    break;
                }
                out = applyOne(out, r.pattern, r.replacement, deadline);
            }
        } catch (Throwable ignored) {

        }
        return out;
    }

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

    private static String applyOne(String text, String pattern, String replacement) {
        return applyOne(text, pattern, replacement, 0L);
    }

    private static String applyOne(String text, String pattern, String replacement,
                                   long deadlineNanos) {
        if (text == null) {
            return null;
        }
        if (pattern == null || pattern.isEmpty()) {
            return text;
        }
        Pattern p = compileCached(pattern);
        if (p == null) {
            return text;
        }
        String rep = replacement == null ? "" : replacement;
        try {
            String trimmed = rep.trim();
            if (trimmed.startsWith("@js:")) {
                return applyJsReplace(p, text, trimmed.substring(4), deadlineNanos);
            }
            return deadlineNanos != 0L
                    ? RegexGuard.replaceAllUntil(p, text, rep, deadlineNanos)
                    : RegexGuard.replaceAll(p, text, rep);
        } catch (Throwable e) {

            return text;
        }
    }

    private static String applyJsReplace(Pattern p, String text, String js, long deadlineNanos) {
        JsEvaluator ev = jsEvaluator;
        if (ev == null) {
            return text;
        }
        final long deadline = deadlineNanos != 0L
                ? deadlineNanos : RegexGuard.deadlineAfter(TOTAL_TIMEOUT_MS);
        Matcher m = RegexGuard.matcherUntil(p, text, deadline);
        StringBuffer sb = new StringBuffer();
        boolean any = false;
        while (m.find()) {
            any = true;
            String matched = m.group();
            if (RegexGuard.expired(deadline)) {
                throw new RegexGuard.RegexTimeoutException();
            }
            String r;
            try {
                r = ev.evalReplace(js, matched, deadline);
            } catch (Throwable e) {
                r = null;
            }
            if (RegexGuard.expired(deadline)) {
                throw new RegexGuard.RegexTimeoutException();
            }
            if ((r != null && r.length() > MAX_JS_REPLACE_CHARS)
                    || sb.length() > MAX_JS_REPLACE_CHARS) {
                throw new IllegalStateException("JS 替换结果超过上限");
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(r == null ? matched : r));
            if (sb.length() > MAX_JS_REPLACE_CHARS) {
                throw new IllegalStateException("JS 替换结果超过上限");
            }
        }
        if (!any) {
            return text;
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
