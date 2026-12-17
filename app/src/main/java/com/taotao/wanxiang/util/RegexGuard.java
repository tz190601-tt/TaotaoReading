package com.taotao.wanxiang.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class RegexGuard {

    public static final long DEFAULT_TIMEOUT_MS = 3000;

    public static final class RegexTimeoutException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public RegexTimeoutException() {
            super("正则执行超时（疑似灾难性回溯）");
        }
    }

    public static final int MAX_PATTERN_CHARS = 8192;

    public static final int MAX_RESULT_CHARS = 16 * 1024 * 1024;

    private RegexGuard() {
    }

    public static Pattern compileBounded(String pattern, int flags) {
        if (pattern == null || pattern.length() > MAX_PATTERN_CHARS) {
            return null;
        }
        try {
            return Pattern.compile(pattern, flags);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void requireArgs(Pattern pattern, CharSequence text) {
        if (pattern == null || text == null) {
            throw new IllegalArgumentException("正则 pattern/text 为空");
        }
    }

    private static long clampTimeout(long timeoutMs) {
        return Math.max(1L, Math.min(60_000L, timeoutMs));
    }

    static CharSequence wrap(CharSequence text, long timeoutMs) {
        return new TimeoutCharSequence(text, timeoutMs);
    }

    private static final class TimeoutCharSequence implements CharSequence {
        private final CharSequence inner;
        private final long deadlineNanos;
        private int calls = 0x3FF;

        TimeoutCharSequence(CharSequence inner, long timeoutMs) {
            this.inner = inner;
            this.deadlineNanos = System.nanoTime() + clampTimeout(timeoutMs) * 1_000_000L;
        }

        private TimeoutCharSequence(CharSequence inner, long deadlineNanos, boolean shared) {
            this.inner = inner;
            this.deadlineNanos = deadlineNanos;
        }

        private void check() {
            if ((++calls & 0x3FF) == 0 && System.nanoTime() - deadlineNanos > 0) {
                throw new RegexTimeoutException();
            }
        }

        @Override
        public int length() {
            return inner.length();
        }

        @Override
        public char charAt(int index) {
            check();
            return inner.charAt(index);
        }

        @Override
        public CharSequence subSequence(int start, int end) {

            return new TimeoutCharSequence(inner.subSequence(start, end),
                    deadlineNanos, true);
        }

        @Override
        public String toString() {
            return inner.toString();
        }
    }

    public static String replaceAll(Pattern pattern, CharSequence text, String replacement) {
        return replaceAll(pattern, text, replacement, DEFAULT_TIMEOUT_MS);
    }

    public static String replaceAll(Pattern pattern, CharSequence text, String replacement,
                                    long timeoutMs) {
        requireArgs(pattern, text);
        Matcher m = pattern.matcher(new TimeoutCharSequence(text, timeoutMs));
        String out = m.replaceAll(replacement == null ? "" : replacement);
        if (out.length() > MAX_RESULT_CHARS) {
            throw new RegexTimeoutException();
        }
        return out;
    }

    public static Matcher matcher(Pattern pattern, CharSequence text) {
        return matcher(pattern, text, DEFAULT_TIMEOUT_MS);
    }

    public static Matcher matcher(Pattern pattern, CharSequence text, long timeoutMs) {
        requireArgs(pattern, text);
        return pattern.matcher(new TimeoutCharSequence(text, timeoutMs));
    }

    public static long deadlineAfter(long timeoutMs) {
        return System.nanoTime() + clampTimeout(timeoutMs) * 1_000_000L;
    }

    public static boolean expired(long deadlineNanos) {
        return System.nanoTime() - deadlineNanos > 0;
    }

    public static String replaceAllUntil(Pattern pattern, CharSequence text, String replacement,
                                         long deadlineNanos) {
        requireArgs(pattern, text);
        if (expired(deadlineNanos)) {
            throw new RegexTimeoutException();
        }
        Matcher m = pattern.matcher(new TimeoutCharSequence(text, deadlineNanos, true));
        String out = m.replaceAll(replacement == null ? "" : replacement);
        if (out.length() > MAX_RESULT_CHARS) {
            throw new RegexTimeoutException();
        }
        return out;
    }

    public static Matcher matcherUntil(Pattern pattern, CharSequence text, long deadlineNanos) {
        requireArgs(pattern, text);
        return pattern.matcher(new TimeoutCharSequence(text, deadlineNanos, true));
    }
}
