package com.taotao.reading.source;

/**
 * 漫画自愈的触发策略（纯逻辑，v2.3.16，漫画根治 D 包第 1/2 件）。
 *
 * <p>只回答两个问题：自动换源最多试几家、图片加载坏到什么程度算
 * 「整章失败」值得触发换源。编排（搜索候选、抓目录、验正文、落库）
 * 在 {@link ComicSourceHealer}，本类零依赖可 JVM 自测。</p>
 */
public final class ComicHealPolicy {

    /** 自动换源最多尝试的候选源数：够覆盖主流源冗余，又不让用户等太久。 */
    public static final int MAX_CANDIDATES = 3;

    /** 分页模式下同一章不同页加载失败达此数触发换源（分页逐页看，不能用整章比例）。 */
    public static final int PAGED_FAIL_TRIGGER = 3;

    private ComicHealPolicy() {
    }

    /**
     * 竖读口径：一章图片终局（已加载+已失败）全部落定后，失败占
     * 半数以上或全灭 → 整章判失败、触发换源。少量单图失败（防盗链
     * 抖动、个别图下线）不值当换源——单图已有自己的退避重试与
     * 点击重试。total ≤ 0 或尚无失败一律不触发。
     *
     * @param total  本章图片总数
     * @param failed 其中加载失败的张数（已含加载器内部重试后的终局失败）
     */
    public static boolean shouldHealChapter(int total, int failed) {
        if (total <= 0 || failed <= 0) {
            return false;
        }
        if (failed >= total) {
            return true;
        }
        return failed * 2 >= total;
    }

    /** 分页口径：不同页失败数达门槛触发（同一页反复失败只计一次，由调用方去重）。 */
    public static boolean shouldHealPaged(int distinctFailedPages) {
        return distinctFailedPages >= PAGED_FAIL_TRIGGER;
    }
}
