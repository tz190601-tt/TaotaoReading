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

    /** 把文本包上超时防护（包内可见，供自测与本包复用）。 */
    static CharSequence wrap(CharSequence text, long timeoutMs) {
        return new TimeoutCharSequence(text, timeoutMs);
    }

    private static final class TimeoutCharSequence implements CharSequence {
        private final CharSequence inner;
        private final long deadlineNanos;
        private int calls;

        TimeoutCharSequence(CharSequence inner, long timeoutMs) {
            this.inner = inner;
            this.deadlineNanos = System.nanoTime() + Math.max(1L, timeoutMs) * 1_000_000L;
        }

        /** 子序列用：沿用父序列的同一截止时钟，不重新起算。 */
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
            // v1.5.1 修复：切片也包一层并沿用同一 deadline。原实现原样透传
            // inner 的子串，切出来的片段（如 Matcher.group() 的结果被再拿去
            // 做匹配/替换，或引擎内部对子序列继续读取）脱离截止时钟保护，
            // 回溯可绕过超时。包装后片段的 charAt 仍受同一截止时间约束。
            return new TimeoutCharSequence(inner.subSequence(start, end),
                    deadlineNanos, true);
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

    // ---------- v2.0.1：多条正则共享一个总截止时间（操作级累计预算） ----------
    // 原先只有单次调用预算：一组上千条规则逐条 apply 时，每条都重新起算
    // 3 秒，理论总时长 = 条数 × 3 秒。批量入口（ReplaceRules.apply）改用
    // 同一绝对截止时间贯穿全部规则，与 JsEngine 的累计预算口径对齐。

    /** 由相对预算换算绝对截止时间（System.nanoTime 域）。 */
    public static long deadlineAfter(long timeoutMs) {
        return System.nanoTime() + Math.max(1L, timeoutMs) * 1_000_000L;
    }

    /** 截止时间是否已过。 */
    public static boolean expired(long deadlineNanos) {
        return System.nanoTime() - deadlineNanos > 0;
    }

    /** 带共享截止时间的 replaceAll；截止后抛 RegexTimeoutException。 */
    public static String replaceAllUntil(Pattern pattern, CharSequence text, String replacement,
                                         long deadlineNanos) {
        Matcher m = pattern.matcher(new TimeoutCharSequence(text, deadlineNanos, true));
        return m.replaceAll(replacement);
    }

    /** 带共享截止时间的 Matcher。 */
    public static Matcher matcherUntil(Pattern pattern, CharSequence text, long deadlineNanos) {
        return pattern.matcher(new TimeoutCharSequence(text, deadlineNanos, true));
    }
}
