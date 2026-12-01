package com.taotao.reading.reader;

import java.util.ArrayList;
import java.util.List;

/**
 * 听书文本分段（纯 Java、零 Android 依赖，可 JVM 单测）。
 *
 * <p>规则：先按 '\n' 分段；段内按句末标点（。！？；…!?; 及引号/括号收尾组合）切分；
 * 单片最长 {@link #MAX_LEN} 字，超长句先在次级标点（，、：等）处再切、无标点则硬切；
 * 跳过空白片。每片的 {@link Segment#startOffset} 为其（去首尾空白后）在原文中的精确
 * 起始偏移——全程用下标累进定位，不靠 indexOf 搜索猜测，保证
 * {@code text.substring(seg.startOffset, seg.startOffset + seg.text.length()).equals(seg.text)}。</p>
 */
public final class TtsSegmenter {

    /** 单片最长字数（约）。 */
    public static final int MAX_LEN = 140;

    private static final String SENTENCE_END = "。！？；!?;";
    private static final String SECONDARY = "，、：:,—·";
    private static final String CLOSING = "”’」』）)】]》\"'〕〉";

    public static final class Segment {
        public final String text;
        public final int startOffset;

        public Segment(String text, int startOffset) {
            this.text = text;
            this.startOffset = startOffset;
        }
    }

    private TtsSegmenter() {}

    public static List<Segment> segment(String text) {
        List<Segment> out = new ArrayList<Segment>();
        if (text == null || text.isEmpty()) return out;
        int n = text.length();
        int paraStart = 0;
        while (paraStart < n) {
            int nl = text.indexOf('\n', paraStart);
            int paraEnd = nl < 0 ? n : nl;
            if (paraEnd > paraStart) segmentParagraph(text, paraStart, paraEnd, out);
            if (nl < 0) break;
            paraStart = nl + 1;
        }
        return out;
    }

    /** 段内切分：先按句末标点切成句，再把超长句拆到 MAX_LEN 以内，每句（或其拆分片）为一片。 */
    private static void segmentParagraph(String text, int start, int end, List<Segment> out) {
        int sentStart = start;
        int i = start;
        while (i < end) {
            int sentEnd = sentenceEndAt(text, i, end);
            if (sentEnd > 0) {
                emitLongSplit(text, sentStart, sentEnd, out);
                sentStart = sentEnd;
                i = sentEnd;
            } else {
                i++;
            }
        }
        if (sentStart < end) emitLongSplit(text, sentStart, end, out);
    }

    /**
     * 若 text[i] 是句末标点，返回该句的结束下标（标点之后，连带连续句末标点、
     * 省略号与随后的引号/括号收尾一并吞入）；否则返回 -1。
     */
    private static int sentenceEndAt(String text, int i, int end) {
        char c = text.charAt(i);
        int j;
        if (c == '…') {
            j = i;
            while (j < end && text.charAt(j) == '…') j++;
        } else if (SENTENCE_END.indexOf(c) >= 0) {
            j = i + 1;
        } else {
            return -1;
        }
        // 吞入紧随的收尾组合：更多句末标点 / 省略号 / 引号括号收尾，如 。" 、？！" 、。” 等
        while (j < end) {
            char d = text.charAt(j);
            if (d == '…') {
                while (j < end && text.charAt(j) == '…') j++;
            } else if (SENTENCE_END.indexOf(d) >= 0 || CLOSING.indexOf(d) >= 0) {
                j++;
            } else {
                break;
            }
        }
        return j;
    }

    /** 把 [s,e) 输出为一片；超长时在次级标点处再切，无标点则按 MAX_LEN 硬切。 */
    private static void emitLongSplit(String text, int s, int e, List<Segment> out) {
        int pos = s;
        while (e - pos > MAX_LEN) {
            int limit = pos + MAX_LEN;
            int cut = -1;
            for (int k = limit - 1; k > pos; k--) {
                if (SECONDARY.indexOf(text.charAt(k)) >= 0) { cut = k + 1; break; }
            }
            if (cut <= pos) {
                cut = limit; // 无可用标点：硬切
            } else {
                // 次级标点后的引号/括号收尾并入本片
                while (cut < e && CLOSING.indexOf(text.charAt(cut)) >= 0) cut++;
            }
            emit(text, pos, cut, out);
            pos = cut;
        }
        if (pos < e) emit(text, pos, e, out);
    }

    /** 去首尾空白后输出一片；纯空白片跳过。偏移随去首空白精确前移。 */
    private static void emit(String text, int s, int e, List<Segment> out) {
        while (s < e && Character.isWhitespace(text.charAt(s))) s++;
        while (e > s && Character.isWhitespace(text.charAt(e - 1))) e--;
        if (s >= e) return;
        out.add(new Segment(text.substring(s, e), s));
    }
}
