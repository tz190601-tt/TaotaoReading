package com.taotao.reading.reader;

/**
 * 两端对齐的字距计算（纯函数，JVM 可测）。
 *
 * <p><b>背景（v1.0.9 问题 A 根因）</b>：{@code Paint.setLetterSpacing} 的单位是
 * <b>em（字号的倍数）</b>，不是 px。API 31 实测（textSize=41）：setLetterSpacing(2.0)
 * 后单字前进量 41 -&gt; 123，即每字实际追加 2.0 * textSize px；且 measureText /
 * breakText 都按同口径计入该字距（每个字符、含末字，各追加一份）。
 * v1.0.7/v1.0.8 的对齐代码把 px 数值（如 slack/(n-1) = 3.3）直接传进去，
 * 实际字距被放大 textSize 倍（41 倍量级），整行溢出屏幕、行尾字被切；
 * 绘制后残留在 Paint 上的大字距又污染紧接着一行的 measureText（测宽虚高
 * -&gt; 该行 spacing 被算成 0 并复位），形成「展宽行与正常行交替、
 * 段末行恒正常」的连锁故障（tao v1.0.8 真机截图实证）。</p>
 *
 * <p>本类按平台真实语义计算：一行在字距 e（em）下的计划总宽
 * = 自然宽 + 字数 * e * textSize（末字也追加一份，其尾随空白落在版心内，
 * 字形右缘 = 总宽 - 一份字距，恒不溢出）。单 gap 追加设上限
 * {@link #MAX_SPACING_EM}：需要超过上限才能撑满的行（短行、大空隙）
 * 直接放弃对齐、按左对齐自然排，避免「一 位 真 正」式稀疏。</p>
 */
public final class Justify {

    /** 单 gap 追加字距上限（字号的比例）：超过即不对齐。 */
    public static final float MAX_SPACING_EM = 0.30f;

    private Justify() {}

    /**
     * 计算应传给 {@code Paint.setLetterSpacing} 的 em 值。
     *
     * @param naturalWidthPx letterSpacing=0 时该行的自然宽（measureText 口径）
     * @param availPx        该行可用宽（已扣缩进）
     * @param charCount      行内字符数
     * @param textSizePx     当前字号 px（Paint.getTextSize）
     * @return em 值；0 表示不对齐（左对齐自然排）
     */
    public static float letterSpacingEm(float naturalWidthPx, float availPx,
                                        int charCount, float textSizePx) {
        if (charCount <= 1 || textSizePx <= 0f) return 0f;
        if (Float.isNaN(naturalWidthPx) || Float.isNaN(availPx)) return 0f;
        float slack = availPx - naturalWidthPx;
        if (!(slack > 0.5f)) return 0f;
        // 每字（含末字）都追加一份字距：per 字 px = slack / charCount，
        // 计划总宽恰为 availPx，字形右缘比 availPx 再少一份字距，恒不溢出
        float perPx = slack / charCount;
        float em = perPx / textSizePx;
        if (em > MAX_SPACING_EM) return 0f;
        return em;
    }

    /** 字距 e 下一行的计划总宽（与平台 measureText 同口径，供自测断言不变量）。 */
    public static float drawnWidthPx(float naturalWidthPx, int charCount,
                                     float spacingEm, float textSizePx) {
        return naturalWidthPx + charCount * spacingEm * textSizePx;
    }

    /** 平台字距按可绘制字符簇近似；至少不能把代理对当成两个独立字形。 */
    public static int glyphCount(String s, int start, int end) {
        if (s == null || start < 0 || end < start || end > s.length()) return 0;
        return Character.codePointCount(s, start, end);
    }
}
