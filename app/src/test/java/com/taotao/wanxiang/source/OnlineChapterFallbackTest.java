package com.taotao.wanxiang.source;

public class OnlineChapterFallbackTest {

    private static int passed = 0;
    private static int failed = 0;

    private static final String SOUP_TEXT =
            "赌博就完全不一样了，🅱？！：补快凌万八九勃勃波插潮成人床洞龟国军黄激"
            + "鸡巴叫春姐姐雷锋陆露撸漏点纳粹奶奶弄嫖乳骚色色身挺腿臀胸西藏硬意识阴阳"
            + "政府中出自慰大法轮强奸情漂亮美眉老色批妈卖批口交兽交牛逼傻逼日逼日你妈"
            + "我操他妈的智障淫欲淫妇淫荡荡屌丝丝赤裸裸女阴道肉穴内射精液体性器uc🅱"
            + "得🅰快感🅰了　，有一股叫我说不出来的舒坦。";

    private static final String MARKER_TEXT = "他笑着说🅰这句话🅱，旁人都不解其意。";

    private static final String SOUP_ONLY_TEXT = "正文里混进了补快凌万八九勃勃波插潮这一串对照表。";

    private static final String STAR_TEXT =
            "他低声骂道：*沂怯滞纯煊纸粽牛毛鹗悄歉鼋*，转身就走，再也不回头。";

    private static final String CLEAN_TEXT =
            "他走在回家的路上，心里想着今天发生的事情，觉得世事无常，"
            + "人这一辈子也就这么回事了。回到家中，母亲已经做好了饭菜，"
            + "一家人围坐在一起，说着笑着，日子平平淡淡地过下去。";

    public static void main(String[] args) {

        check("汤面脚手架段 = 重污染", ChapterQuality.isHeavilyPolluted(SOUP_TEXT));
        check("仅标记 = 重污染", ChapterQuality.isHeavilyPolluted(MARKER_TEXT));
        check("仅汤面签名 = 重污染", ChapterQuality.isHeavilyPolluted(SOUP_ONLY_TEXT));
        check("星号段只是轻污染，不算重污染", !ChapterQuality.isHeavilyPolluted(STAR_TEXT));
        check("干净段不算重污染", !ChapterQuality.isHeavilyPolluted(CLEAN_TEXT));
        check("null/空不算重污染",
                !ChapterQuality.isHeavilyPolluted(null) && !ChapterQuality.isHeavilyPolluted(""));

        check("开关开 + 重污染 → 触发",
                OnlineChapterFallback.shouldAttempt(true, SOUP_TEXT));
        check("开关开 + 轻污染 → 不触发",
                !OnlineChapterFallback.shouldAttempt(true, STAR_TEXT));
        check("开关开 + 干净章 → 不触发",
                !OnlineChapterFallback.shouldAttempt(true, CLEAN_TEXT));
        check("开关关 + 重污染 → 不触发",
                !OnlineChapterFallback.shouldAttempt(false, SOUP_TEXT));

        check("备用干净、主源重污染 → 替换",
                OnlineChapterFallback.decide(true, SOUP_TEXT, CLEAN_TEXT)
                        == OnlineChapterFallback.Outcome.USE_BACKUP);

        check("备用比重源还脏 → 不替换",
                OnlineChapterFallback.decide(true, MARKER_TEXT, SOUP_TEXT)
                        == OnlineChapterFallback.Outcome.KEEP_MAIN);

        check("备用与主源同分 → 不替换",
                OnlineChapterFallback.decide(true, MARKER_TEXT, MARKER_TEXT)
                        == OnlineChapterFallback.Outcome.KEEP_MAIN);

        check("备用抓取失败(null) → 保留主源",
                OnlineChapterFallback.decide(true, SOUP_TEXT, null)
                        == OnlineChapterFallback.Outcome.KEEP_MAIN);
        check("备用抓回空文本 → 保留主源",
                OnlineChapterFallback.decide(true, SOUP_TEXT, "")
                        == OnlineChapterFallback.Outcome.KEEP_MAIN);

        check("开关关 → 不替换",
                OnlineChapterFallback.decide(false, SOUP_TEXT, CLEAN_TEXT)
                        == OnlineChapterFallback.Outcome.KEEP_MAIN);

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
