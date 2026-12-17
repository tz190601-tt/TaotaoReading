package com.taotao.wanxiang.reader;

import java.util.List;

public final class PaginatorTest {

    private static int failures = 0;

    private PaginatorTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static Paginator.Measurer fixedWidth(final int charW) {
        return new Paginator.Measurer() {
            @Override public int fitChars(String s, int start, float maxWidthPx) {
                return Math.max(0, (int) (maxWidthPx / charW));
            }

            @Override public boolean fits(String s, int start, int end, float maxWidthPx) {
                return (end - start) * charW <= maxWidthPx + 0.01f;
            }
        };
    }

    private static String coveredText(String text, List<Paginator.Page> pages) {
        StringBuilder sb = new StringBuilder();
        for (Paginator.Page p : pages) {
            for (Paginator.Line ln : p.lines) {
                sb.append(text, ln.start, ln.end);
            }
        }
        return sb.toString();
    }

    private static boolean linesOrdered(List<Paginator.Page> pages) {
        int prevStart = -1;
        int prevEnd = -1;
        for (Paginator.Page p : pages) {
            if (p.lines.isEmpty()) return false;
            if (p.startOffset != p.lines.get(0).start) return false;
            if (p.endOffset != p.lines.get(p.lines.size() - 1).end) return false;
            for (Paginator.Line ln : p.lines) {
                if (ln.start < prevStart) return false;
                if (ln.start < prevEnd) return false;
                if (ln.end < ln.start) return false;
                prevStart = ln.start;
                prevEnd = Math.max(prevEnd, ln.end);
            }
        }
        return true;
    }

    public static void main(String[] args) {
        Paginator.Measurer m = fixedWidth(10);
        String para1 = "一二三四五六七八九十甲乙丙丁戊己庚辛壬癸";
        String para2 = "子丑寅卯辰巳午未申酉戌亥春夏秋冬东南西北";
        String text = para1 + "\n" + para2;

        List<Paginator.Page> legacy = Paginator.paginate(text, m, 100, 30, 95);
        Paginator.LayoutOptions zero = new Paginator.LayoutOptions();
        List<Paginator.Page> withZero = Paginator.paginate(text, m, 100, 30, 95, zero);
        check("选项全 0 与旧签名页数一致", legacy.size() == withZero.size());
        check("旧签名覆盖全文（除换行）",
                coveredText(text, legacy).equals(para1 + para2));
        check("旧签名行有序不重叠", linesOrdered(legacy));

        String spaced = "　　" + para1 + "\n  " + para2;
        Paginator.LayoutOptions ind = new Paginator.LayoutOptions();
        ind.firstLineIndentPx = 20;
        List<Paginator.Page> ip = Paginator.paginate(spaced, m, 100, 30, 300, ind);
        check("缩进后无丢字（段首空格除外）",
                coveredText(spaced, ip).equals(para1 + para2));
        check("缩进行有序不重叠", linesOrdered(ip));

        Paginator.Page firstPage = ip.get(0);
        int paraLines = 0;
        boolean indentFlagsOk = true;
        for (Paginator.Line ln : firstPage.lines) {
            if (ln.paraFirst) {
                paraLines++;
                if (ln.indentPx != 20) indentFlagsOk = false;
                if (ln.end - ln.start > 8) indentFlagsOk = false;
            } else if (ln.indentPx != 0) {
                indentFlagsOk = false;
            }
        }
        check("段首行缩进且按缩减宽排字", indentFlagsOk && paraLines == 2);

        int totalLines = 0;
        for (Paginator.Page p : ip) totalLines += p.lines.size();
        check("缩进后总行数 6（两段各 3 行）", totalLines == 6);

        Paginator.LayoutOptions huge = new Paginator.LayoutOptions();
        huge.firstLineIndentPx = 100000;
        List<Paginator.Page> hp = Paginator.paginate(text, m, 100, 30, 300, huge);
        check("超大缩进钳制后仍无丢字", coveredText(text, hp).equals(para1 + para2));

        Paginator.LayoutOptions gap = new Paginator.LayoutOptions();
        gap.paraGapPx = 40;
        List<Paginator.Page> gp = Paginator.paginate(text, m, 100, 30, 95, gap);
        check("段距后仍 2 页", gp.size() == 2);
        check("段距使第一页只容第一段 2 行",
                gp.get(0).lines.size() == 2 && gp.get(0).lines.get(1).paraLast);
        check("段距后无丢字", coveredText(text, gp).equals(para1 + para2));
        check("段距后行有序不重叠", linesOrdered(gp));

        Paginator.LayoutOptions bigGap = new Paginator.LayoutOptions();
        bigGap.paraGapPx = 100;
        List<Paginator.Page> bp = Paginator.paginate(text, m, 100, 30, 95, bigGap);
        check("大段距页数 >= 无段距页数", bp.size() >= legacy.size());
        check("大段距无丢字", coveredText(text, bp).equals(para1 + para2));

        String withBlank = para1 + "\n\n" + para2;
        List<Paginator.Page> bl = Paginator.paginate(withBlank, m, 100, 30, 1000, gap);
        boolean blankOk = false;
        for (Paginator.Page p : bl) {
            for (Paginator.Line ln : p.lines) {
                if (ln.start == ln.end) {
                    blankOk = !ln.paraLast && !ln.paraFirst && ln.indentPx == 0;
                }
            }
        }
        check("空行不带段距/缩进标记", blankOk);
        boolean noGapBeforeBlank = false;
        for (Paginator.Page p : bl) {
            for (int i = 0; i + 1 < p.lines.size(); i++) {
                Paginator.Line line = p.lines.get(i);
                Paginator.Line next = p.lines.get(i + 1);
                if (next.start == next.end) noGapBeforeBlank = !line.paraLast;
            }
        }
        check("空行前不再叠加段距", noGapBeforeBlank);
        check("含空行无丢字", coveredText(withBlank, bl).equals(para1 + para2));

        List<Paginator.Page> single = Paginator.paginate("短段。", m, 100, 30, 300, ind);
        Paginator.Line only = single.get(0).lines.get(0);
        check("单行段 paraFirst && paraLast && indent",
                only.paraFirst && only.paraLast && only.indentPx == 20);

        String dialog = "「走吧。」\n「等等我。」\n他转身离开了。";
        List<Paginator.Page> dp = Paginator.paginate(dialog, m, 100, 30, 1000, ind);
        int firstCount = 0;
        for (Paginator.Page p : dp) for (Paginator.Line ln : p.lines) if (ln.paraFirst) firstCount++;
        check("对话三段各有缩进首行", firstCount == 3);
        check("对话无丢字", coveredText(dialog, dp).equals("「走吧。」「等等我。」他转身离开了。"));

        check("空文本 0 页", Paginator.paginate("", m, 100, 30, 95, ind).isEmpty());
        check("零宽 0 页", Paginator.paginate(text, m, 0, 30, 95, ind).isEmpty());

        String punctuation = "一二三四五六七八九十，后续";
        List<Paginator.Page> pp = Paginator.paginate(punctuation, m, 100, 30, 300, null);
        boolean punctuationWidthOk = true;
        for (Paginator.Page p : pp) {
            for (Paginator.Line ln : p.lines) {
                if ((ln.end - ln.start) * 10 > 100) punctuationWidthOk = false;
            }
        }
        check("禁则标点不把行宽撑出版心", punctuationWidthOk);
        check("禁则标点场景无丢字", coveredText(punctuation, pp).equals(punctuation));

        if (failures > 0) {
            System.out.println("PaginatorTest FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("PaginatorTest PASS");
    }
}
