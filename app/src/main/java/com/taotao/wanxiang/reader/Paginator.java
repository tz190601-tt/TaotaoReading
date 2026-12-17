package com.taotao.wanxiang.reader;

import java.util.ArrayList;
import java.util.List;

public final class Paginator {

    public interface Measurer {

        int fitChars(String s, int start, float maxWidthPx);

        default boolean fits(String s, int start, int end, float maxWidthPx) {
            return true;
        }
    }

    public static class LayoutOptions {
        public int paraGapPx = 0;
        public int firstLineIndentPx = 0;
    }

    public static class Line {
        public int start, end;

        public int indentPx;

        public boolean paraFirst, paraLast;
        public Line() {}
        public Line(int s, int e) { start = s; end = e; }
    }
    public static class Page { public int startOffset, endOffset; public List<Line> lines = new ArrayList<Line>(); }

    private static final String FORBIDDEN_HEAD = "，。！？；：、）］】」』%…·—)]}>.,!?;:";

    private Paginator() {}

    public static List<Page> paginate(String text, Measurer m, int widthPx, int lineHeightPx, int heightPx) {
        return paginate(text, m, widthPx, lineHeightPx, heightPx, null);
    }

    public static List<Page> paginate(String text, Measurer m, int widthPx, int lineHeightPx,
                                      int heightPx, LayoutOptions opts) {
        List<Page> pages = new ArrayList<Page>();
        if (text == null || text.isEmpty() || m == null || widthPx <= 0 || lineHeightPx <= 0 || heightPx <= 0) return pages;
        int paraGap = opts == null ? 0 : Math.max(0, opts.paraGapPx);
        int indent = opts == null ? 0 : Math.max(0, Math.min(opts.firstLineIndentPx, widthPx - 1));

        List<Line> all = new ArrayList<Line>();
        int n = text.length();
        int paraStart = 0;
        while (paraStart <= n) {
            int nl = text.indexOf('\n', paraStart);
            int paraEnd = (nl < 0) ? n : nl;
            if (paraEnd == paraStart) {

                all.add(new Line(paraStart, paraStart));
            } else {
                int pos = paraStart;
                if (indent > 0) {

                    while (pos < paraEnd) {
                        char c = text.charAt(pos);
                        if (c == ' ' || c == '　' || c == '\t') pos++;
                        else break;
                    }
                }
                if (pos >= paraEnd) {

                    all.add(new Line(paraStart, paraStart));
                } else {
                    boolean first = true;
                    Line lastLine = null;
                    while (pos < paraEnd) {
                        int avail = widthPx - (first ? indent : 0);
                        int fit;
                        try { fit = m.fitChars(text, pos, avail); } catch (Exception e) { fit = 1; }
                        if (fit <= 0) fit = 1;
                        int end = Math.min(paraEnd, pos + fit);

                        if (end < paraEnd && end > pos
                                && Character.isHighSurrogate(text.charAt(end - 1))
                                && Character.isLowSurrogate(text.charAt(end))) {
                            end++;
                        }

                        int merged = 0;
                        while (end < paraEnd && merged < 16
                                && FORBIDDEN_HEAD.indexOf(text.charAt(end)) >= 0
                                && m.fits(text, pos, end + 1, avail)) {
                            end++;
                            merged++;
                        }
                        Line ln = new Line(pos, end);
                        ln.indentPx = first ? indent : 0;
                        ln.paraFirst = first;
                        all.add(ln);
                        lastLine = ln;
                        first = false;
                        pos = end;
                    }
                    if (lastLine != null) lastLine.paraLast = true;
                }
            }
            if (nl < 0) break;
            paraStart = nl + 1;
            if (paraStart == n) {

                break;
            }
        }
        if (all.isEmpty()) return pages;

        for (int i = 0; i + 1 < all.size(); i++) {
            Line line = all.get(i);
            Line next = all.get(i + 1);
            if (line.paraLast && next.start == next.end) {
                line.paraLast = false;
            }
        }

        Page cur = null;
        int used = 0;
        for (Line ln : all) {
            if (cur == null || (used + lineHeightPx > heightPx && !cur.lines.isEmpty())) {
                cur = new Page();
                pages.add(cur);
                used = 0;
            }
            cur.lines.add(ln);
            used += lineHeightPx + (ln.paraLast ? paraGap : 0);
        }
        for (Page p : pages) {
            p.startOffset = p.lines.get(0).start;
            p.endOffset = p.lines.get(p.lines.size() - 1).end;
        }
        return pages;
    }
}
