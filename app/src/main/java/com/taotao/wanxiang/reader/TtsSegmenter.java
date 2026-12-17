package com.taotao.wanxiang.reader;

import java.util.ArrayList;
import java.util.List;

public final class TtsSegmenter {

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

    private static void emitLongSplit(String text, int s, int e, List<Segment> out) {
        int pos = s;
        while (e - pos > MAX_LEN) {
            int limit = pos + MAX_LEN;
            int cut = -1;
            for (int k = limit - 1; k > pos; k--) {
                if (SECONDARY.indexOf(text.charAt(k)) >= 0) { cut = k + 1; break; }
            }
            if (cut <= pos) {
                cut = limit;
            } else {

                while (cut < e && CLOSING.indexOf(text.charAt(cut)) >= 0) cut++;
            }
            emit(text, pos, cut, out);
            pos = cut;
        }
        if (pos < e) emit(text, pos, e, out);
    }

    private static void emit(String text, int s, int e, List<Segment> out) {
        while (s < e && Character.isWhitespace(text.charAt(s))) s++;
        while (e > s && Character.isWhitespace(text.charAt(e - 1))) e--;
        if (s >= e) return;
        out.add(new Segment(text.substring(s, e), s));
    }
}
