package com.taotao.wanxiang.reader;

import java.util.List;

public final class JustifyInvariantTest {

    private static int failures = 0;

    private JustifyInvariantTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    public static void main(String[] args) {
        final int charW = 41;
        final int width = 764;
        final int indent = 82;
        final float textSize = 41f;

        Paginator.Measurer m = new Paginator.Measurer() {
            @Override public int fitChars(String s, int start, float maxWidthPx) {
                return Math.max(0, (int) (maxWidthPx / charW));
            }
        };

        String para = "一位真正的作家，只有内心才会真实地告诉他，他的自私、"
                + "他的高尚是多么突出。内心让他真实地了解了自己也就了解了世界。"
                + "很多年前我立志要捍卫这个原则，必须付出艰辛的劳动和长时期的痛苦。"
                + "因为内心并不轻信，它更多的时候倒是封闭起来，于是只有写作，"
                + "不停地把自己置身于发现之中，就像日出的光芒照亮了黑暗，"
                + "灵感这时候才会突然来到。";
        String text = para + "\n「走吧。」他说。";

        Paginator.LayoutOptions opts = new Paginator.LayoutOptions();
        opts.firstLineIndentPx = indent;
        opts.paraGapPx = 37;
        List<Paginator.Page> pages = Paginator.paginate(text, m, width, 74, 1600, opts);
        check("长段落分页非空", !pages.isEmpty());

        boolean widthOk = true;
        boolean justifySane = true;
        int lineCount = 0;
        int preWideLines = 0;
        StringBuilder covered = new StringBuilder();
        for (Paginator.Page p : pages) {
            for (Paginator.Line ln : p.lines) {
                lineCount++;
                covered.append(text, ln.start, ln.end);
                int n = ln.end - ln.start;
                if (n <= 0) continue;
                float natural = n * charW;
                float avail = width - ln.indentPx;
                float em = ln.paraLast ? 0f
                        : Justify.letterSpacingEm(natural, avail, n, textSize);
                float total = ln.indentPx + Justify.drawnWidthPx(natural, n, em, textSize);

                if (natural <= avail) {
                    if (total > width + 0.01f) widthOk = false;
                } else {
                    preWideLines++;
                    if (em != 0f) widthOk = false;
                }
                if (em < 0f || em > Justify.MAX_SPACING_EM + 1e-6f) justifySane = false;
            }
        }
        check("逐行总宽（缩进+自然宽+字距）<= 版心宽（字距不新增溢出）", widthOk);
        System.out.println("info - 禁则合并致自然宽超限行数（字距恒为 0）: " + preWideLines);
        check("逐行字距在 [0, 上限] 内", justifySane);
        check("行数与段落长度匹配（>=10 行）", lineCount >= 10);
        check("无丢字（覆盖 = 原文去换行）",
                covered.toString().equals(para + "「走吧。」他说。"));

        Paginator.Line first = pages.get(0).lines.get(0);
        check("段首行带缩进", first.paraFirst && first.indentPx == indent);
        float firstNatural = (first.end - first.start) * charW;
        float firstEm = Justify.letterSpacingEm(firstNatural, width - indent,
                first.end - first.start, textSize);
        float firstTotal = indent + Justify.drawnWidthPx(
                firstNatural, first.end - first.start, firstEm, textSize);
        check("段首行计划总宽 <= 版心宽", firstTotal <= width + 0.01f);

        if (failures > 0) {
            System.out.println("JustifyInvariantTest FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("JustifyInvariantTest PASS");
    }
}
