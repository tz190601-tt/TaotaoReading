package com.taotao.wanxiang.util;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ReplaceRules {

    private static final int MAX_JS_REPLACE_CHARS = 8_000_000;

    private static final ReplaceRules SHARED = new ReplaceRules(256);
    private static java.lang.ref.SoftReference<ReplaceRules> readerCache = new java.lang.ref.SoftReference<>(null);
    private static final int MAX_CACHE_CHARS = 96 * 1024;
    private final int maxEntries;
    private final Map<String, Pattern> patterns = new LinkedHashMap<>(64, 0.75f, true);
    private int cachedChars;

    public ReplaceRules() {
        this(1280);
    }

    public static synchronized ReplaceRules forReader() {
        ReplaceRules cached = readerCache.get();
        if (cached == null) {
            cached = new ReplaceRules();
            readerCache = new java.lang.ref.SoftReference<>(cached);
        }
        return cached;
    }

    private ReplaceRules(int maxEntries) {
        this.maxEntries = maxEntries;
    }

    public interface JsEvaluator {

        String evalReplace(String js, String matched);

        default JsEvaluator forMatches() {
            return this;
        }

        default String evalReplace(String js, String matched, long deadlineNanos) {
            return evalReplace(js, matched);
        }
    }

    public static volatile JsEvaluator jsEvaluator;

    public static Pattern compileCached(String pattern, int flags) {
        return SHARED.compile(pattern, flags);
    }

    private Pattern compile(String pattern, int flags) {
        if (pattern == null) {
            return null;
        }
        String key = flags == 0 && pattern.indexOf('\0') < 0 ? pattern : flags + "\u0000" + pattern;
        synchronized (patterns) {
            Pattern hit = patterns.get(key);
            if (hit != null) return hit;
        }
        Pattern p;
        try {
            p = Pattern.compile(pattern, flags);
        } catch (Throwable e) {
            return null;
        }
        if (key.length() > RegexGuard.MAX_PATTERN_CHARS) return p;
        synchronized (patterns) {
            if (patterns.put(key, p) == null) cachedChars += key.length();
            while (patterns.size() > maxEntries || cachedChars > MAX_CACHE_CHARS) {
                String oldest = patterns.keySet().iterator().next();
                patterns.remove(oldest);
                cachedChars -= oldest.length();
            }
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

    public String applyChapter(String text, List<Rule> rules, BooleanSupplier cancelled) {
        return applyWithin(text, rules, TOTAL_TIMEOUT_MS, cancelled);
    }

    static String applyWithin(String text, List<Rule> rules, long timeoutMs) {
        return SHARED.applyWithin(text, rules, timeoutMs, () -> false);
    }

    private String applyWithin(String text, List<Rule> rules, long timeoutMs, BooleanSupplier cancelled) {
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
                if (cancelled.getAsBoolean()) return text;
                if (r == null || !r.enabled) {
                    continue;
                }
                if (RegexGuard.expired(deadline)) {
                    break;
                }
                out = applyOne(out, r.pattern, r.replacement, deadline, cancelled);
            }
            if (cancelled.getAsBoolean()) return text;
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
            return SHARED.applyOne(text, pattern, replacement, 0L, () -> false);
        } catch (Throwable ignored) {
            return text;
        }
    }

    private String applyOne(String text, String pattern, String replacement,
                            long deadlineNanos, BooleanSupplier cancelled) {
        if (text == null) {
            return null;
        }
        if (pattern == null || pattern.isEmpty()) {
            return text;
        }
        if (missingLiteralPrefix(pattern, text)) return text;
        Pattern p = compile(pattern, 0);
        if (p == null) {
            return text;
        }
        String rep = replacement == null ? "" : replacement;
        try {
            String trimmed = rep.trim();
            if (trimmed.startsWith("@js:")) {
                return applyJsReplace(p, text, trimmed.substring(4), deadlineNanos, cancelled);
            }
            return deadlineNanos != 0L
                    ? RegexGuard.replaceAllUntil(p, text, rep, deadlineNanos)
                    : RegexGuard.replaceAll(p, text, rep);
        } catch (Throwable e) {

            return text;
        }
    }

    private static boolean missingLiteralPrefix(String regex, String text) {
        if (regex.length() < 2 || regex.indexOf('|') >= 0 || regex.contains("(?")) return false;
        int n = 0;
        while (n < regex.length()) {
            char c = regex.charAt(n);
            if (Character.isSurrogate(c) || "\\.^$[](){}*+?".indexOf(c) >= 0) break;
            n++;
        }
        if (n < regex.length() && "*?{".indexOf(regex.charAt(n)) >= 0) n--;
        return n >= 2 && !text.contains(regex.substring(0, n));
    }

    private static String applyJsReplace(Pattern p, String text, String js, long deadlineNanos,
                                         BooleanSupplier cancelled) {
        JsEvaluator ev = jsEvaluator;
        if (ev == null) {
            return text;
        }
        final long deadline = deadlineNanos != 0L
                ? deadlineNanos : RegexGuard.deadlineAfter(TOTAL_TIMEOUT_MS);
        Matcher m = RegexGuard.matcherUntil(p, text, deadline);
        StringBuilder sb = null;
        int end = 0;
        while (m.find()) {
            if (cancelled.getAsBoolean()) return text;
            if (sb == null) ev = ev.forMatches();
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
            if (cancelled.getAsBoolean()) return text;
            if (r == null) r = matched;
            if (sb == null) sb = new StringBuilder();
            if ((long) sb.length() + m.start() - end + r.length() > MAX_JS_REPLACE_CHARS) return text;
            sb.append(text, end, m.start()).append(r);
            end = m.end();
        }
        if (sb == null || text.length() - end > MAX_JS_REPLACE_CHARS - sb.length()) return text;
        return sb.append(text, end, text.length()).toString();
    }
}
