package com.taotao.wanxiang.reader;

public class PositionAnchorTest {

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
        String text = "第一章 开端\n\n"
                + "夜色渐深，江面上浮着一层薄雾。船夫把篙一撑，小船缓缓离岸。"
                + "他站在船头，望着远处灯火，心里想着明天要走的路。\n\n"
                + "第二段开始了。风从江面吹来，带着水汽和芦苇的清香。"
                + "他裹紧了衣衫，决定先找个地方落脚，歇一歇再赶路。";

        int anchorPos = text.indexOf("第二段开始了");
        String anchor = PositionAnchor.extract(text, anchorPos);
        check("extract non-empty", anchor != null && anchor.startsWith("第二段开始了"));

        checkEq("same source resolve keeps offset", anchorPos,
                PositionAnchor.resolve(text, anchorPos, anchor));

        String shifted = "序言：本书为虚构作品，人物与事件均为虚构。\n\n" + text;
        int shiftedPos = shifted.indexOf("第二段开始了");
        checkEq("shifted text re-finds anchor", shiftedPos,
                PositionAnchor.resolve(shifted, anchorPos, anchor));

        String reflowed = text.replace("\n\n", "\n").replace("。", "。\n");
        int reflowPos = reflowed.indexOf("第二段开始了");
        checkEq("reflowed whitespace re-finds anchor", reflowPos,
                PositionAnchor.resolve(reflowed, anchorPos, anchor));

        String edited = text.replace("第二段开始了。风从江面吹来，带着水汽和芦苇的清香。",
                "第二段开始了。江风扑面，水汽里混着芦苇的清香。");
        int editedPos = edited.indexOf("第二段开始了");
        checkEq("edited tail falls back to shorter anchor", editedPos,
                PositionAnchor.resolve(edited, anchorPos, anchor));

        checkEq("missing anchor falls back to offset", 10,
                PositionAnchor.resolve(text, 10, "这段文字在正文中完全不存在xyz"));

        checkEq("empty anchor falls back to offset", 25,
                PositionAnchor.resolve(text, 25, ""));

        checkEq("null anchor falls back to offset", 25,
                PositionAnchor.resolve(text, 25, null));

        checkEq("offset clamped to length", text.length(),
                PositionAnchor.resolve(text, 999999, ""));

        String dup = "他点了点头，说道：好，就这么定了。众人散去。"
                + "过了许久，他点了点头，说道：好，就这么定了。这次没有人反对。";
        int secondPos = dup.lastIndexOf("他点了点头");
        String dupAnchor = PositionAnchor.extract(dup, secondPos);
        checkEq("duplicate phrase resolves nearest to offset", secondPos,
                PositionAnchor.resolve(dup, secondPos, dupAnchor));

        check("extract at end returns empty or tail",
                PositionAnchor.extract(text, text.length()) != null);

        check("extract skips leading whitespace",
                PositionAnchor.extract(text, text.indexOf("\n\n第二段") + 1)
                        .startsWith("第二段"));

        System.out.println("PositionAnchorTest passed=" + passed + " failed=" + failed);
        if (failed > 0) {
            throw new AssertionError("PositionAnchorTest failed=" + failed);
        }
    }
}
