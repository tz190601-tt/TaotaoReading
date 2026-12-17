package com.taotao.wanxiang.reader;

import java.util.List;

public class ChapterOverviewTest {

    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    private static void checkEq(String name, int expected, int actual) {
        if (expected == actual) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + name + " expected=" + expected + " actual=" + actual);
        }
    }

    public static void main(String[] args) {
        checkEq("minutes zero chars", 0, ChapterOverview.estimateMinutes(0));
        checkEq("minutes small chapter at least 1", 1,
                ChapterOverview.estimateMinutes(100));
        checkEq("minutes 400 chars", 1, ChapterOverview.estimateMinutes(400));
        checkEq("minutes 2000 chars", 5, ChapterOverview.estimateMinutes(2000));
        checkEq("minutes 4000 chars", 10, ChapterOverview.estimateMinutes(4000));

        check("meta current and total",
                "当前第 3 章 · 共 10 章".equals(ChapterOverview.metaLine(2, 10)));
        check("meta total only", "共 10 章".equals(ChapterOverview.metaLine(-1, 10)));
        check("meta current only",
                "当前第 1 章".equals(ChapterOverview.metaLine(0, 0)));
        check("meta empty", "".equals(ChapterOverview.metaLine(-1, 0)));

        String chapter = "第一章 江边夜话\n\n"
                + "夜色渐深，江面上浮着一层薄雾。船夫把篙一撑，小船缓缓离岸。"
                + "他站在船头，望着远处灯火，心里想着明天要走的路。\n\n"
                + "第二段开始了。风从江面吹来，带着水汽和芦苇的清香。"
                + "他裹紧了衣衫，决定先找个地方落脚。";
        String summary = ChapterOverview.summarize(chapter, "第一章 江边夜话");
        check("summary skips title paragraph", !summary.startsWith("第一章"));
        check("summary starts with first sentence", summary.startsWith("夜色渐深"));
        check("summary capped", summary.length() <= 111);
        check("summary non-empty", summary.length() >= 40);

        String longPara = "这是一个很长的段落，讲述了主人公在江边的经历。"
                + "他回忆起小时候在江边玩耍的时光，那些日子简单而快乐。"
                + "后来他离开了家乡，去往远方的城市打拼，一晃就是十年。"
                + "如今再次站在江边，他感慨万千，决定留下来陪伴父母。"
                + "江水依旧流淌，岁月却已改变了许多东西，包括他自己。";
        String longSummary = ChapterOverview.summarize(longPara, "某章");
        check("long summary truncated with ellipsis",
                longSummary.endsWith("…") && longSummary.length() <= 111);

        check("empty text summary empty",
                ChapterOverview.summarize("", "t").isEmpty());
        check("null text summary empty",
                ChapterOverview.summarize(null, "t").isEmpty());

        String nonFiction = "本章讨论《认知觉醒》中提到的元认知概念。"
                + "元认知是认知的认知，它帮助我们观察自己的思维过程。"
                + "通过元认知训练，学习者可以更好地监控学习状态。"
                + "元认知能力强的学习者，往往能更快发现自己的理解盲区。"
                + "本章还介绍了《刻意练习》中的反馈机制，强调及时反馈的重要性。"
                + "反馈机制与元认知结合，可以形成有效的学习闭环。"
                + "学习闭环的建立，需要持续的刻意练习与反思。";
        List<String> tags = ChapterOverview.keywords(nonFiction, "第一章 学习的本质");
        check("keywords non-empty", !tags.isEmpty());
        check("keywords at most 4", tags.size() <= 4);
        check("quoted term prioritized", tags.contains("认知觉醒"));
        check("frequent term present",
                tags.contains("元认知") || tags.contains("元认") || tags.contains("认知"));
        boolean noStop = true;
        for (String t : tags) {
            if (t.contains("的") && t.length() <= 2) {
                noStop = false;
            }
        }
        check("no stopword tags", noStop);

        List<String> emptyTags = ChapterOverview.keywords("", "t");
        check("empty text no tags", emptyTags.isEmpty());

        String shortText = "他笑了笑，没有说话。";
        List<String> shortTags = ChapterOverview.keywords(shortText, "t");
        check("short text few or no tags", shortTags.size() <= 4);

        System.out.println("ChapterOverviewTest passed=" + passed + " failed=" + failed);
        if (failed > 0) {
            throw new AssertionError("ChapterOverviewTest failed=" + failed);
        }
    }
}
