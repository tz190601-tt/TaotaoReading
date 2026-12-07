package com.taotao.reading.util;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 净化规则引擎（纯 JVM，零 Android 依赖）：把一组正则替换规则按顺序应用到文本。
 * 规则可能来自全局净化规则（data.ReplaceDao）或书源 ruleContent.replaceRegex。
 * 任何一条规则出错（非法正则等）只跳过该条，整体绝不抛异常。
 *
 * <p>防护：编译结果按 pattern 做 LRU 缓存（全局规则可达上千条，避免每章重复编译）；
 * 每条规则的执行走 {@link RegexGuard} 的超时 CharSequence，灾难性回溯超时即跳过该条，
 * 不会挂死阅读线程。</p>
 *
 * <p>Legado 的 replacement 可以是 {@code @js:} 脚本（脚本内 {@code result} 绑定为
 * 当前匹配串，返回值作替换文本，如简繁转换规则）。这类替换经 {@link #jsEvaluator}
 * 求值（由 source 层 JsEngine 接线）；求值器未接线时整条跳过——绝不能把脚本源码
 * 当普通替换字符串写进正文（v1.0.2 真机「打开书还是乱码」的根因）。</p>
 */
public final class ReplaceRules {

    private ReplaceRules() {
    }

    /** Legado {@code @js:} 替换脚本的求值器（由 source 层 JsEngine 接线）。 */
    public interface JsEvaluator {
        /**
         * 对单个匹配串执行脚本（脚本内 {@code result} 绑定为 matched），
         * 返回替换文本；返回 null 表示保留原匹配。
         */
        String evalReplace(String js, String matched);
    }

    /**
     * {@code @js:} 替换的求值器钩子；为 null（未接线）时 {@code @js:} 规则一律跳过，
     * 绝不把脚本源码当替换文本。
     */
    public static volatile JsEvaluator jsEvaluator;

    /** 已编译 Pattern 的 LRU 缓存（键为 pattern 原文），多线程访问需同步。 */
    private static final int PATTERN_CACHE_MAX = 256;
    private static final Map<String, Pattern> PATTERN_CACHE =
            new LinkedHashMap<String, Pattern>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Pattern> eldest) {
                    return size() > PATTERN_CACHE_MAX;
                }
            };

    /** 取缓存的编译结果；非法正则返回 null。 */
    private static Pattern compileCached(String pattern) {
        return compileCached(pattern, 0);
    }

    /**
     * 带 flags 的编译缓存（v1.5.1 公开给规则引擎复用）：书源规则里的
     * {@code ##正则} 在结果列表上逐条目重复求值，原先每次 Pattern.compile；
     * 与净化共用同一 LRU 缓存后，同一 pattern 只编译一次。缓存键含 flags，
     * 不同 flags 互不串扰。非法正则返回 null（不入缓存，调用方按原有
     * 兜底语义处理）。
     */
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
     *
     * <p>v2.0.1：整组共享一个总预算（{@link #TOTAL_TIMEOUT_MS}，与规则引擎
     * JS 累计预算同为 12 秒）——原先每条规则各自起算 RegexGuard 的 3 秒
     * 单次预算，上千条规则同灾时理论总时长为条数×3 秒；现在总预算耗尽后
     * 停止应用剩余规则、保留已处理文本（单条自身的 3 秒上限仍由共享截止
     * 时间自然收紧）。</p>
     */
    static final long TOTAL_TIMEOUT_MS = 12_000L;

    public static String apply(String text, List<Rule> rules) {
        if (text == null) {
            return null;
        }
        String out = text;
        try {
            if (rules == null) {
                return out;
            }
            long deadline = RegexGuard.deadlineAfter(TOTAL_TIMEOUT_MS);
            for (Rule r : rules) {
                if (r == null || !r.enabled) {
                    continue;
                }
                if (RegexGuard.expired(deadline)) {
                    break; // 总预算耗尽：剩余规则不再应用，保留已处理部分
                }
                out = applyOne(out, r.pattern, r.replacement, deadline);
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
        return applyOne(text, pattern, replacement, 0L);
    }

    /** 同上，但正则执行受共享截止时间约束（deadlineNanos=0 表示用单次默认预算）。 */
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
            return text; // 非法正则跳过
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
            // replacement 中的非法 $ 引用、正则超时（灾难性回溯）等：跳过该条
            return text;
        }
    }

    /**
     * Legado {@code @js:} 替换：replacement 是脚本而非字面文本。对每个匹配以
     * {@code result}=匹配串求值，返回值作替换文本；求值器未接线时整条跳过，
     * 单次求值失败（返回 null / 抛异常）时保留该处原匹配，整体异常则整条跳过。
     * 任何情况下都不把脚本源码写进正文。
     */
    private static String applyJsReplace(Pattern p, String text, String js, long deadlineNanos) {
        JsEvaluator ev = jsEvaluator;
        if (ev == null) {
            return text;
        }
        Matcher m = deadlineNanos != 0L
                ? RegexGuard.matcherUntil(p, text, deadlineNanos)
                : RegexGuard.matcher(p, text);
        StringBuffer sb = new StringBuffer();
        boolean any = false;
        while (m.find()) {
            any = true;
            String matched = m.group();
            String r;
            try {
                r = ev.evalReplace(js, matched);
            } catch (Throwable e) {
                r = null;
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(r == null ? matched : r));
        }
        if (!any) {
            return text;
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
