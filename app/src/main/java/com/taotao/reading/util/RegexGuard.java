package com.taotao.reading.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 正则灾难性回溯防护（纯 JVM）。
 *
 * <p>原理：java.util.regex 在匹配过程中通过 {@link CharSequence#charAt(int)} 读取输入，
 * 回溯越深调用越频繁。给输入包一层带截止时间的 CharSequence，超时后 charAt 抛
 * {@link RegexTimeoutException}，匹配立即中止——调用方按「该条规则失败、跳过」处理。
 * 这是线程内同步打断，不依赖 interrupt（对回溯无效），也不用另开线程。</p>
 *
 * <p>检查粒度：每 1024 次 charAt 查一次时钟，开销可忽略。</p>
 */
public final class RegexGuard {

    /** 单条正则执行的默认时间预算（毫秒）。正常规则在整章文本上是毫秒级，3 秒足够宽容。 */
    public static final long DEFAULT_TIMEOUT_MS = 3000;

    /** 正则执行超时（被灾难性回溯触发）。RuntimeException，沿用各调用方既有兜底路径。 */
    public static final class RegexTimeoutException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public RegexTimeoutException() {
            super("正则执行超时（疑似灾难性回溯）");
        }
    }

    private RegexGuard() {
    }

    private static final class TimeoutCharSequence implements CharSequence {
        private final CharSequence inner;
        private final long deadlineNanos;
        private int calls;

        TimeoutCharSequence(CharSequence inner, long timeoutMs) {
            this.inner = inner;
            this.deadlineNanos = System.nanoTime() + Math.max(1L, timeoutMs) * 1_000_000L;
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
            // 匹配主循环走 charAt；subSequence 只用于拷贝命中片段，原样透传即可
            return inner.subSequence(start, end);
        }

        @Override
        public String toString() {
            return inner.toString();
        }
    }

    /** 带超时防护的 replaceAll；超时抛 RegexTimeoutException。 */
    public static String replaceAll(Pattern pattern, CharSequence text, String replacement) {
        return replaceAll(pattern, text, replacement, DEFAULT_TIMEOUT_MS);
    }

    /** 带超时防护的 replaceAll（自定义预算）；超时抛 RegexTimeoutException。 */
    public static String replaceAll(Pattern pattern, CharSequence text, String replacement,
                                    long timeoutMs) {
        Matcher m = pattern.matcher(new TimeoutCharSequence(text, timeoutMs));
        return m.replaceAll(replacement);
    }

    /** 带超时防护的 Matcher：find/group 等操作受同一截止时间约束。 */
    public static Matcher matcher(Pattern pattern, CharSequence text) {
        return matcher(pattern, text, DEFAULT_TIMEOUT_MS);
    }

    /** 带超时防护的 Matcher（自定义预算）。 */
    public static Matcher matcher(Pattern pattern, CharSequence text, long timeoutMs) {
        return pattern.matcher(new TimeoutCharSequence(text, timeoutMs));
    }
}
