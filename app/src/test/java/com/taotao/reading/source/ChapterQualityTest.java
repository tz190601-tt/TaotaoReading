package com.taotao.reading.source;

import java.util.ArrayList;
import java.util.List;

/**
 * ChapterQuality 纯 JVM 自测：洁净度打分与整章选优。
 * 样本包含真实污染形态：汤面脚手架残留、星号乱码段、正常段、缺段短章。
 */
public class ChapterQualityTest {

    private static int passed = 0;
    private static int failed = 0;

    /** 今晚真实形态：净化脚手架原样漏出（标记 + 汤面对照表 + 线索段）。 */
    private static final String SOUP_TEXT =
            "赌博就完全不一样了，🅱？！：补快凌万八九勃勃波插潮成人床洞龟国军黄激"
            + "鸡巴叫春姐姐雷锋陆露撸漏点纳粹奶奶弄嫖乳骚色色身挺腿臀胸西藏硬意识阴阳"
            + "政府中出自慰大法轮强奸情漂亮美眉老色批妈卖批口交兽交牛逼傻逼日逼日你妈"
            + "我操他妈的智障淫欲淫妇淫荡荡屌丝丝赤裸裸女阴道肉穴内射精液体性器uc🅱"
            + "得🅰快感🅰了　，有一股叫我说不出来的舒坦。";

    /** 今晚真实形态：源站把被屏蔽词换成随机字再用星号包裹。 */
    private static final String STAR_TEXT =
            "他低声骂道：*沂怯滞纯煊纸粽牛毛鹗悄歉鼋*，转身就走，再也不回头。";

    private static final String CLEAN_TEXT =
            "他走在回家的路上，心里想着今天发生的事情，觉得世事无常，"
            + "人这一辈子也就这么回事了。回到家中，母亲已经做好了饭菜，"
            + "一家人围坐在一起，说着笑着，日子平平淡淡地过下去。";

    public static void main(String[] args) {
        // ---------- score ----------
        checkEq("干净段 0 分", 0, ChapterQuality.score(CLEAN_TEXT));
        // v2.3.19 审查 M19：空文本改最差扣分（原 0 分会让空章选优胜出）
        checkEq("null/空文本最差分", ChapterQuality.EMPTY_PENALTY * 2,
                ChapterQuality.score(null) + ChapterQuality.score(""));
        check("汤面脚手架段高分(>=300)", ChapterQuality.score(SOUP_TEXT) >= 300);
        int star = ChapterQuality.score(STAR_TEXT);
        check("星号乱码段计分(30<=s<100, 实际 " + star + ")", star >= 30 && star < 100);
        checkEq("单个 🅰 标记 +100", 100, ChapterQuality.score("他🅰笑"));
        checkEq("单个 U+FFFD +50", 50, ChapterQuality.score("abc�def"));
        checkEq("单个 ⚹ +10", 10, ChapterQuality.score("他⚹笑"));
        checkEq("广告词一处 +20", 20, ChapterQuality.score("看到这里请收藏本页，谢谢"));
        // 生僻字密度：100 字含 10 个扩展 A 区字 → 占比 10%，密度分 ceil(0.08*2000)=160
        StringBuilder dense = new StringBuilder();
        for (int i = 0; i < 90; i++) dense.append('人');
        for (int i = 0; i < 10; i++) dense.append('㐀');
        checkEq("生僻字密度 10% 记 160", 160, ChapterQuality.score(dense.toString()));
        // 占比 1% 不计分
        StringBuilder sparse = new StringBuilder();
        for (int i = 0; i < 99; i++) sparse.append('人');
        sparse.append('㐀');
        checkEq("生僻字密度 1% 不计分", 0, ChapterQuality.score(sparse.toString()));

        // ---------- pickBest ----------
        // 主源是汤面段、备用干净 → 备用胜
        checkEq("汤面主源 vs 干净备用 → 备用胜", 1, ChapterQuality.pickBest(cands(
                new ChapterQuality.Candidate(SOUP_TEXT, true),
                new ChapterQuality.Candidate(CLEAN_TEXT, false))));
        // 两边都干净同分 → 主源胜
        checkEq("同分主源胜", 0, ChapterQuality.pickBest(cands(
                new ChapterQuality.Candidate(CLEAN_TEXT, true),
                new ChapterQuality.Candidate(CLEAN_TEXT, false))));
        // 主源星号段、备用干净 → 备用胜
        checkEq("星号主源 vs 干净备用 → 备用胜", 1, ChapterQuality.pickBest(cands(
                new ChapterQuality.Candidate(STAR_TEXT, true),
                new ChapterQuality.Candidate(CLEAN_TEXT, false))));
        // 长度护栏：备用干净但短 40%（残缺），主源完整干净 → 主源胜（短章被 +40）
        String full = repeat(CLEAN_TEXT, 10);          // 长且干净
        String shortClean = repeat(CLEAN_TEXT, 6);      // 短 40% 且干净
        checkEq("残缺短章不靠干净胜出", 0, ChapterQuality.pickBest(cands(
                new ChapterQuality.Candidate(full, true),
                new ChapterQuality.Candidate(shortClean, false))));
        // 护栏不触发：最长者更脏时，短而干净者照常胜
        String fullDirty = repeat(STAR_TEXT, 10);       // 长但有星号段
        checkEq("长章更脏时短章仍胜", 1, ChapterQuality.pickBest(cands(
                new ChapterQuality.Candidate(fullDirty, true),
                new ChapterQuality.Candidate(shortClean, false))));
        // 单候选与空列表
        checkEq("单候选胜出", 0, ChapterQuality.pickBest(cands(
                new ChapterQuality.Candidate(CLEAN_TEXT, true))));
        checkEq("空列表 -1", -1, ChapterQuality.pickBest(new ArrayList<ChapterQuality.Candidate>()));
        // v2.0.1：候选元素本身为 null 不得 NPE，按最差（空文本）处理、干净者胜
        List<ChapterQuality.Candidate> withNullCand = new ArrayList<ChapterQuality.Candidate>();
        withNullCand.add(null);
        withNullCand.add(new ChapterQuality.Candidate(CLEAN_TEXT, false));
        checkEq("null 候选元素不炸且落败", 1, ChapterQuality.pickBest(withNullCand));
        // v2.0.1：星号段汉字计数含 CJK 扩展 A——扩展 A 堆砌的星号段也应 +30
        // （前后垫足干净正文使生僻字密度 ≤2% 不另计分，总分恰为 30）
        String extAStar = CLEAN_TEXT + "他低声骂道：*㐀㐁*。" + CLEAN_TEXT;
        checkEq("扩展A星号段 +30", 30, ChapterQuality.score(extAStar));

        // ---------- countHeavilyPolluted（v1.9.0 残留污染计数） ----------
        // Z>0 路：2 章重污染（汤面段 + 仅标记段）混 1 章干净 → 2
        List<String> mixed = new ArrayList<String>();
        mixed.add(SOUP_TEXT);
        mixed.add(CLEAN_TEXT);
        mixed.add("他笑着说🅰这句话🅱，旁人都不解其意。");
        checkEq("混合列表重污染计数 = 2", 2, ChapterQuality.countHeavilyPolluted(mixed));
        // Z=0 路：全干净（含轻污染星号段——不算重污染）→ 0
        List<String> clean = new ArrayList<String>();
        clean.add(CLEAN_TEXT);
        clean.add(STAR_TEXT);
        checkEq("全干净/轻污染列表计数 = 0", 0, ChapterQuality.countHeavilyPolluted(clean));
        // null 列表与含 null 元素都不炸、按不污染处理
        checkEq("null 列表计数 = 0", 0, ChapterQuality.countHeavilyPolluted(null));
        List<String> withNull = new ArrayList<String>();
        withNull.add(null);
        withNull.add("");
        checkEq("含 null/空元素计数 = 0", 0, ChapterQuality.countHeavilyPolluted(withNull));

        System.out.println("ChapterQualityTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static List<ChapterQuality.Candidate> cands(ChapterQuality.Candidate... cs) {
        List<ChapterQuality.Candidate> out = new ArrayList<ChapterQuality.Candidate>();
        for (ChapterQuality.Candidate c : cs) {
            out.add(c);
        }
        return out;
    }

    private static String repeat(String s, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(s);
        }
        return sb.toString();
    }

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL: " + name);
        }
    }

    private static void checkEq(String name, long expect, long actual) {
        if (expect == actual) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL: " + name + " expect=" + expect + " actual=" + actual);
        }
    }
}
