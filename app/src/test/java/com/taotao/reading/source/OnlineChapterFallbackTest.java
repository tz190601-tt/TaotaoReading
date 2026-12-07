package com.taotao.reading.source;

/**
 * OnlineChapterFallback 纯 JVM 自测：在线章节质量兜底的触发与替换决策。
 * 覆盖：重污染触发、备用更优替换、备用更差/同分不替换、备用抓取失败
 * 降级、开关关闭不触发。样本污染形态与 ChapterQualityTest 同源。
 */
public class OnlineChapterFallbackTest {

    private static int passed = 0;
    private static int failed = 0;

    /** 重污染：🅱/🅰 脚手架标记 + 汤面签名（与 ChapterQualityTest 同一真实样本）。 */
    private static final String SOUP_TEXT =
            "赌博就完全不一样了，🅱？！：补快凌万八九勃勃波插潮成人床洞龟国军黄激"
            + "鸡巴叫春姐姐雷锋陆露撸漏点纳粹奶奶弄嫖乳骚色色身挺腿臀胸西藏硬意识阴阳"
            + "政府中出自慰大法轮强奸情漂亮美眉老色批妈卖批口交兽交牛逼傻逼日逼日你妈"
            + "我操他妈的智障淫欲淫妇淫荡荡屌丝丝赤裸裸女阴道肉穴内射精液体性器uc🅱"
            + "得🅰快感🅰了　，有一股叫我说不出来的舒坦。";

    /** 只有标记、没有汤面签名的重污染。 */
    private static final String MARKER_TEXT = "他笑着说🅰这句话🅱，旁人都不解其意。";

    /** 只有汤面签名、没有标记的重污染。 */
    private static final String SOUP_ONLY_TEXT = "正文里混进了补快凌万八九勃勃波插潮这一串对照表。";

    /** 轻污染：星号乱码段——净化规则可删，不触发跨源兜底。 */
    private static final String STAR_TEXT =
            "他低声骂道：*沂怯滞纯煊纸粽牛毛鹗悄歉鼋*，转身就走，再也不回头。";

    private static final String CLEAN_TEXT =
            "他走在回家的路上，心里想着今天发生的事情，觉得世事无常，"
            + "人这一辈子也就这么回事了。回到家中，母亲已经做好了饭菜，"
            + "一家人围坐在一起，说着笑着，日子平平淡淡地过下去。";

    public static void main(String[] args) {
        // ---------- 重污染判定（ChapterQuality.isHeavilyPolluted） ----------
        check("汤面脚手架段 = 重污染", ChapterQuality.isHeavilyPolluted(SOUP_TEXT));
        check("仅标记 = 重污染", ChapterQuality.isHeavilyPolluted(MARKER_TEXT));
        check("仅汤面签名 = 重污染", ChapterQuality.isHeavilyPolluted(SOUP_ONLY_TEXT));
        check("星号段只是轻污染，不算重污染", !ChapterQuality.isHeavilyPolluted(STAR_TEXT));
        check("干净段不算重污染", !ChapterQuality.isHeavilyPolluted(CLEAN_TEXT));
        check("null/空不算重污染",
                !ChapterQuality.isHeavilyPolluted(null) && !ChapterQuality.isHeavilyPolluted(""));

        // ---------- 触发（shouldAttempt） ----------
        check("开关开 + 重污染 → 触发",
                OnlineChapterFallback.shouldAttempt(true, SOUP_TEXT));
        check("开关开 + 轻污染 → 不触发",
                !OnlineChapterFallback.shouldAttempt(true, STAR_TEXT));
        check("开关开 + 干净章 → 不触发",
                !OnlineChapterFallback.shouldAttempt(true, CLEAN_TEXT));
        check("开关关 + 重污染 → 不触发",
                !OnlineChapterFallback.shouldAttempt(false, SOUP_TEXT));

        // ---------- 替换决策（decide） ----------
        // 备用更优 → 替换
        check("备用干净、主源重污染 → 替换",
                OnlineChapterFallback.decide(true, SOUP_TEXT, CLEAN_TEXT)
                        == OnlineChapterFallback.Outcome.USE_BACKUP);
        // 备用更差 → 不替换（备用也是重污染且分数更高）
        check("备用比重源还脏 → 不替换",
                OnlineChapterFallback.decide(true, MARKER_TEXT, SOUP_TEXT)
                        == OnlineChapterFallback.Outcome.KEEP_MAIN);
        // 同分 → 不替换（要求严格更低）
        check("备用与主源同分 → 不替换",
                OnlineChapterFallback.decide(true, MARKER_TEXT, MARKER_TEXT)
                        == OnlineChapterFallback.Outcome.KEEP_MAIN);
        // 备用抓取失败（null/空）→ 降级保留主源
        check("备用抓取失败(null) → 保留主源",
                OnlineChapterFallback.decide(true, SOUP_TEXT, null)
                        == OnlineChapterFallback.Outcome.KEEP_MAIN);
        check("备用抓回空文本 → 保留主源",
                OnlineChapterFallback.decide(true, SOUP_TEXT, "")
                        == OnlineChapterFallback.Outcome.KEEP_MAIN);
        // 开关关闭 → 即使备用更干净也不替换
        check("开关关 → 不替换",
                OnlineChapterFallback.decide(false, SOUP_TEXT, CLEAN_TEXT)
                        == OnlineChapterFallback.Outcome.KEEP_MAIN);
        // 主源未达重污染 → 即使备用更干净也不替换（不为轻污染付抓取成本后的误换）
        check("主源仅轻污染 → 不替换",
                OnlineChapterFallback.decide(true, STAR_TEXT, CLEAN_TEXT)
                        == OnlineChapterFallback.Outcome.KEEP_MAIN);
        check("主源干净 → 不替换",
                OnlineChapterFallback.decide(true, CLEAN_TEXT, CLEAN_TEXT)
                        == OnlineChapterFallback.Outcome.KEEP_MAIN);

        System.out.println("OnlineChapterFallbackTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL: " + name);
        }
    }
}
