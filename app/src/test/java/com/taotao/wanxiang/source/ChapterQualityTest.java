package com.taotao.wanxiang.source;

import java.util.ArrayList;
import java.util.List;

public class ChapterQualityTest {

    private static int passed = 0;
    private static int failed = 0;

    private static final String SOUP_TEXT =
            "赌博就完全不一样了，🅱？！：补快凌万八九勃勃波插潮成人床洞龟国军黄激"
            + "鸡巴叫春姐姐雷锋陆露撸漏点纳粹奶奶弄嫖乳骚色色身挺腿臀胸西藏硬意识阴阳"
            + "政府中出自慰大法轮强奸情漂亮美眉老色批妈卖批口交兽交牛逼傻逼日逼日你妈"
            + "我操他妈的智障淫欲淫妇淫荡荡屌丝丝赤裸裸女阴道肉穴内射精液体性器uc🅱"
            + "得🅰快感🅰了　，有一股叫我说不出来的舒坦。";

    private static final String STAR_TEXT =
            "他低声骂道：*沂怯滞纯煊纸粽牛毛鹗悄歉鼋*，转身就走，再也不回头。";

    private static final String CLEAN_TEXT =
            "他走在回家的路上，心里想着今天发生的事情，觉得世事无常，"
            + "人这一辈子也就这么回事了。回到家中，母亲已经做好了饭菜，"
            + "一家人围坐在一起，说着笑着，日子平平淡淡地过下去。";

    public static void main(String[] args) {

        checkEq("干净段 0 分", 0, ChapterQuality.score(CLEAN_TEXT));

        checkEq("null/空文本最差分", ChapterQuality.EMPTY_PENALTY * 2,
                ChapterQuality.score(null) + ChapterQuality.score(""));
        check("汤面脚手架段高分(>=300)", ChapterQuality.score(SOUP_TEXT) >= 300);
        int star = ChapterQuality.score(STAR_TEXT);
        check("星号乱码段计分(30<=s<100, 实际 " + star + ")", star >= 30 && star < 100);
        checkEq("单个 🅰 标记 +100", 100, ChapterQuality.score("他🅰笑"));
        checkEq("单个 U+FFFD +50", 50, ChapterQuality.score("abc�def"));
        checkEq("单个 ⚹ +10", 10, ChapterQuality.score("他⚹笑"));
        checkEq("广告词一处 +20", 20, ChapterQuality.score("看到这里请收藏本页，谢谢"));

        StringBuilder dense = new StringBuilder();
        for (int i = 0; i < 90; i++) dense.append('人');
        for (int i = 0; i < 10; i++) dense.append('㐀');
        checkEq("生僻字密度 10% 记 160", 160, ChapterQuality.score(dense.toString()));

        StringBuilder sparse = new StringBuilder();
        for (int i = 0; i < 99; i++) sparse.append('人');
        sparse.append('㐀');
        checkEq("生僻字密度 1% 不计分", 0, ChapterQuality.score(sparse.toString()));

        checkEq("汤面主源 vs 干净备用 → 备用胜", 1, ChapterQuality.pickBest(cands(
                new ChapterQuality.Candidate(SOUP_TEXT, true),
                new ChapterQuality.Candidate(CLEAN_TEXT, false))));

        checkEq("同分主源胜", 0, ChapterQuality.pickBest(cands(
                new ChapterQuality.Candidate(CLEAN_TEXT, true),
                new ChapterQuality.Candidate(CLEAN_TEXT, false))));

        checkEq("星号主源 vs 干净备用 → 备用胜", 1, ChapterQuality.pickBest(cands(
                new ChapterQuality.Candidate(STAR_TEXT, true),
                new ChapterQuality.Candidate(CLEAN_TEXT, false))));

        String full = repeat(CLEAN_TEXT, 10);
        String shortClean = repeat(CLEAN_TEXT, 6);
        checkEq("残缺短章不靠干净胜出", 0, ChapterQuality.pickBest(cands(
                new ChapterQuality.Candidate(full, true),
                new ChapterQuality.Candidate(shortClean, false))));

        String fullDirty = repeat(STAR_TEXT, 10);
        checkEq("长章更脏时短章仍胜", 1, ChapterQuality.pickBest(cands(
                new ChapterQuality.Candidate(fullDirty, true),
                new ChapterQuality.Candidate(shortClean, false))));

        checkEq("单候选胜出", 0, ChapterQuality.pickBest(cands(
                new ChapterQuality.Candidate(CLEAN_TEXT, true))));
        checkEq("空列表 -1", -1, ChapterQuality.pickBest(new ArrayList<ChapterQuality.Candidate>()));

        List<ChapterQuality.Candidate> withNullCand = new ArrayList<ChapterQuality.Candidate>();
        withNullCand.add(null);
        withNullCand.add(new ChapterQuality.Candidate(CLEAN_TEXT, false));
        checkEq("null 候选元素不炸且落败", 1, ChapterQuality.pickBest(withNullCand));

        String extAStar = CLEAN_TEXT + "他低声骂道：*㐀㐁*。" + CLEAN_TEXT;
        checkEq("扩展A星号段 +30", 30, ChapterQuality.score(extAStar));

        List<String> mixed = new ArrayList<String>();
        mixed.add(SOUP_TEXT);
        mixed.add(CLEAN_TEXT);
        mixed.add("他笑着说🅰这句话🅱，旁人都不解其意。");
        checkEq("混合列表重污染计数 = 2", 2, ChapterQuality.countHeavilyPolluted(mixed));

        List<String> clean = new ArrayList<String>();
        clean.add(CLEAN_TEXT);
        clean.add(STAR_TEXT);
        checkEq("全干净/轻污染列表计数 = 0", 0, ChapterQuality.countHeavilyPolluted(clean));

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
