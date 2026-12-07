package com.taotao.reading.source;

/**
 * 在线阅读章节质量兜底的决策（纯逻辑，v1.8.0）。
 *
 * <p>背景：v1.6.0 多源交叉校验只覆盖整本下载；在线阅读（未下载章节）
 * 遇到汤面/脚手架重污染章时只能靠净化规则整段删，删完正文残缺。
 * 本类决定在线打开一章时是否值得跨源兜底、以及抓回后是否替换：</p>
 *
 * <ul>
 *   <li>触发：开关开 且主源原文命中 {@link ChapterQuality#isHeavilyPolluted}
 *   （🅰/🅱 标记或汤面签名）。轻污染不触发，不为它付跨源抓取的延迟。</li>
 *   <li>替换：备用章原文扣分<b>严格低于</b>主源原文才换（口径与任务定版
 *   一致，不套用下载选优的长度护栏——在线场景主源原文完整在手，护栏
 *   防的是「以下载候选残缺章顶替完整章」，这里替换判据从严即可）。</li>
 *   <li>降级：开关关、未触发、备用抓取失败（null/空）一律保留主源原文，
 *   调用方照常阅读，绝不弹错、绝不阻塞。</li>
 * </ul>
 *
 * <p>打分与触发都作用在<b>原始正文</b>上（与下载链路同口径）：净化规则
 * 应用后标记已被删/还原，分数失真，故兜底必须排在净化之前，胜出原文
 * 再走同一条净化管线展示。</p>
 */
public final class OnlineChapterFallback {

    /** 决策结果：保留主源原文 / 用备用源原文替换本次呈现。 */
    public enum Outcome {
        KEEP_MAIN,
        USE_BACKUP
    }

    private OnlineChapterFallback() {
    }

    /**
     * 是否应发起一次备用源抓取：开关开且主源原文重污染。
     * 网络层只在返回 true 时才动手，避免无谓延迟。
     */
    public static boolean shouldAttempt(boolean enabled, String mainRaw) {
        return enabled && ChapterQuality.isHeavilyPolluted(mainRaw);
    }

    /**
     * 抓回后决策：备用原文扣分严格更低才替换；其余情形（未触发、
     * 备用缺失/为空、备用不更干净）一律保留主源。
     */
    public static Outcome decide(boolean enabled, String mainRaw, String backupRaw) {
        if (!shouldAttempt(enabled, mainRaw)) {
            return Outcome.KEEP_MAIN;
        }
        if (backupRaw == null || backupRaw.isEmpty()) {
            return Outcome.KEEP_MAIN;
        }
        return ChapterQuality.score(backupRaw) < ChapterQuality.score(mainRaw)
                ? Outcome.USE_BACKUP
                : Outcome.KEEP_MAIN;
    }
}
