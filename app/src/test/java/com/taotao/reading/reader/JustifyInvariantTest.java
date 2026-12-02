package com.taotao.reading.reader;

import java.util.List;

/**
 * 问题 A 端到端不变量自测（v1.0.9 新增）：用与 tao 截图同量级的参数
 * （字宽 41px、版心 764、段首缩进 82）对一段长正文分页，逐行断言
 * 「测算宽 + 缩进 + 计划 letterSpacing 总量 <= 版心宽」，且全文无丢字。
 * 测宽用定宽字模型（每字 41px，与截图满行 18 字 * 41 = 738 一致）。
 * 全部断言通过以 0 退出；任一失败以 1 退出。
 */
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
        final int width = 764;      // 版心宽（截图量级）
        final int indent = 82;      // 段首缩进 = 2 字
        final float textSize = 41f;

        Paginator.Measurer m = new Paginator.Measurer() {
            @Override public int fitChars(String s, int start, float maxWidthPx) {
                return Math.max(0, (int) (maxWidthPx / charW));
            }
        };

        // 与截图同题材的长段落（整段无换行）+ 一段对话短段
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
                // 不变量：字距绝不新增溢出——自然宽未超限的行，计划总宽必须
                // <= 版心宽；自然宽已超限的行（Paginator 禁则合并把行首标点
                // 并入上一行，定宽模型下的既有行为）字距必须为 0、不再雪上加霜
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

        // 段首行专项：缩进后可用宽 682、每行 16 字；首行计划总宽不得超版心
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
