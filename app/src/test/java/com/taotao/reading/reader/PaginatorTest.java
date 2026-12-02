package com.taotao.reading.reader;

import java.util.List;

/**
 * Paginator 的 JVM 自测（v1.0.8 新增）：新排版选项（段首缩进 / 段距）
 * 的分页不变量与旧行为等价性。
 * 测宽用定宽字模型：每字符占 charW px，fitChars = 可用宽 / charW。
 * 全部断言通过以 0 退出；任一失败以 1 退出。
 */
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

    /** 收集全部行覆盖的正文（去掉换行与段首被跳过的空格后应与原文一致）。 */
    private static String coveredText(String text, List<Paginator.Page> pages) {
        StringBuilder sb = new StringBuilder();
        for (Paginator.Page p : pages) {
            for (Paginator.Line ln : p.lines) {
                sb.append(text, ln.start, ln.end);
            }
        }
        return sb.toString();
    }

    /** 行偏移严格递增、不重叠、页内行序与全文一致。 */
    private static boolean linesOrdered(List<Paginator.Page> pages) {
        int prevStart = -1;
        int prevEnd = -1;
        for (Paginator.Page p : pages) {
            if (p.lines.isEmpty()) return false;
            if (p.startOffset != p.lines.get(0).start) return false;
            if (p.endOffset != p.lines.get(p.lines.size() - 1).end) return false;
            for (Paginator.Line ln : p.lines) {
                if (ln.start < prevStart) return false;
                if (ln.start < prevEnd) return false; // 与上一行重叠
                if (ln.end < ln.start) return false;
                prevStart = ln.start;
                prevEnd = Math.max(prevEnd, ln.end);
            }
        }
        return true;
    }

    public static void main(String[] args) {
        Paginator.Measurer m = fixedWidth(10); // 每字 10px
        String para1 = "一二三四五六七八九十甲乙丙丁戊己庚辛壬癸"; // 20 字
        String para2 = "子丑寅卯辰巳午未申酉戌亥春夏秋冬东南西北"; // 20 字
        String text = para1 + "\n" + para2;

        // 1) 旧签名 = 选项全 0 的新签名（页数、行数、覆盖一致）
        List<Paginator.Page> legacy = Paginator.paginate(text, m, 100, 30, 95);
        Paginator.LayoutOptions zero = new Paginator.LayoutOptions();
        List<Paginator.Page> withZero = Paginator.paginate(text, m, 100, 30, 95, zero);
        check("选项全 0 与旧签名页数一致", legacy.size() == withZero.size());
        check("旧签名覆盖全文（除换行）",
                coveredText(text, legacy).equals(para1 + para2));
        check("旧签名行有序不重叠", linesOrdered(legacy));

        // 2) 无丢字：缩进开启后，覆盖 = 原文去掉段首空格与换行
        String spaced = "　　" + para1 + "\n  " + para2;
        Paginator.LayoutOptions ind = new Paginator.LayoutOptions();
        ind.firstLineIndentPx = 20;
        List<Paginator.Page> ip = Paginator.paginate(spaced, m, 100, 30, 300, ind);
        check("缩进后无丢字（段首空格除外）",
                coveredText(spaced, ip).equals(para1 + para2));
        check("缩进行有序不重叠", linesOrdered(ip));

        // 3) 缩进计入行宽：段首行可用宽 100-20=80 => 每行 8 字；
        //    20 字段落应排 3 行（8+8+4），且只有首行带 indentPx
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
        // 第一段 3 行、第二段 3 行
        int totalLines = 0;
        for (Paginator.Page p : ip) totalLines += p.lines.size();
        check("缩进后总行数 6（两段各 3 行）", totalLines == 6);

        // 4) 缩进不溢出：indent >= width 时钳制，不死循环、不丢字
        Paginator.LayoutOptions huge = new Paginator.LayoutOptions();
        huge.firstLineIndentPx = 100000;
        List<Paginator.Page> hp = Paginator.paginate(text, m, 100, 30, 300, huge);
        check("超大缩进钳制后仍无丢字", coveredText(text, hp).equals(para1 + para2));

        // 5) 段距计入分页：行高 30、页高 95（容 3 行）、两段各 2 行（每行 10 字宽 100）
        //    无段距：4 行排 2 页（3+1）；段距 40：第一段末行后 used=30+30+40=100，
        //    第二段首行需 100+30>95 => 仍 2 页但第一页只有 2 行
        Paginator.LayoutOptions gap = new Paginator.LayoutOptions();
        gap.paraGapPx = 40;
        List<Paginator.Page> gp = Paginator.paginate(text, m, 100, 30, 95, gap);
        check("段距后仍 2 页", gp.size() == 2);
        check("段距使第一页只容第一段 2 行",
                gp.get(0).lines.size() == 2 && gp.get(0).lines.get(1).paraLast);
        check("段距后无丢字", coveredText(text, gp).equals(para1 + para2));
        check("段距后行有序不重叠", linesOrdered(gp));

        // 6) 大段距把内容推到更多页：页高 95、段距 100 => 每段独占一页以上
        Paginator.LayoutOptions bigGap = new Paginator.LayoutOptions();
        bigGap.paraGapPx = 100;
        List<Paginator.Page> bp = Paginator.paginate(text, m, 100, 30, 95, bigGap);
        check("大段距页数 >= 无段距页数", bp.size() >= legacy.size());
        check("大段距无丢字", coveredText(text, bp).equals(para1 + para2));

        // 7) 空段落（段间空行）不叠加段距、不缩进：文本含 \n\n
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

        // 8) 单字段（短段）缩进：整段一行，paraFirst 与 paraLast 同时成立
        List<Paginator.Page> single = Paginator.paginate("短段。", m, 100, 30, 300, ind);
        Paginator.Line only = single.get(0).lines.get(0);
        check("单行段 paraFirst && paraLast && indent",
                only.paraFirst && only.paraLast && only.indentPx == 20);

        // 9) 对话短段连续：多段短文不丢字、每段首行都缩进
        String dialog = "「走吧。」\n「等等我。」\n他转身离开了。";
        List<Paginator.Page> dp = Paginator.paginate(dialog, m, 100, 30, 1000, ind);
        int firstCount = 0;
        for (Paginator.Page p : dp) for (Paginator.Line ln : p.lines) if (ln.paraFirst) firstCount++;
        check("对话三段各有缩进首行", firstCount == 3);
        check("对话无丢字", coveredText(dialog, dp).equals("「走吧。」「等等我。」他转身离开了。"));

        // 10) 空文本 / 退化参数不崩
        check("空文本 0 页", Paginator.paginate("", m, 100, 30, 95, ind).isEmpty());
        check("零宽 0 页", Paginator.paginate(text, m, 0, 30, 95, ind).isEmpty());

        // 11) 行首禁则只能在实测宽度可容纳时并入，不能为了避头点把行挤出版心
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
