package com.taotao.reading.reader;

import java.util.ArrayList;
import java.util.List;

/**
 * 纯逻辑分页器：仅依赖 Measurer 接口测宽，不依赖 Android。
 * 偏移约定：Line 的 [start,end) 为字符偏移；'\n' 本身可不被任何 Line 覆盖；
 * Page.endOffset 等于该页最后一行 end。
 */
public final class Paginator {

    public interface Measurer {
        /** 从 start 起最多能放入 maxWidthPx 的字符数（应 >=0）。 */
        int fitChars(String s, int start, float maxWidthPx);
    }

    public static class Line { public int start, end; public Line() {} public Line(int s, int e) { start = s; end = e; } }
    public static class Page { public int startOffset, endOffset; public List<Line> lines = new ArrayList<Line>(); }

    // 行首禁则：这些收尾标点不得出现在行首，出现时并入上一行
    private static final String FORBIDDEN_HEAD = "，。！？；：、）］】」』%…·—)]}>.,!?;:";

    private Paginator() {}

    public static List<Page> paginate(String text, Measurer m, int widthPx, int lineHeightPx, int heightPx) {
        List<Page> pages = new ArrayList<Page>();
        if (text == null || text.isEmpty() || m == null || widthPx <= 0 || lineHeightPx <= 0 || heightPx <= 0) return pages;
        int linesPerPage = Math.max(1, heightPx / lineHeightPx);

        List<Line> all = new ArrayList<Line>();
        int n = text.length();
        int paraStart = 0;
        while (paraStart <= n) {
            int nl = text.indexOf('\n', paraStart);
            int paraEnd = (nl < 0) ? n : nl;
            if (paraEnd == paraStart) {
                // 空段落（含段落间空行）：占一行高，start=end
                all.add(new Line(paraStart, paraStart));
            } else {
                int pos = paraStart;
                while (pos < paraEnd) {
                    int fit;
                    try { fit = m.fitChars(text, pos, widthPx); } catch (Exception e) { fit = 1; }
                    if (fit <= 0) fit = 1;
                    int end = Math.min(paraEnd, pos + fit);
                    // 代理对保护：切点落在高/低代理之间会把 emoji 等字符拆成
                    // 两行各画半个（乱码方块），把低代理并入本行
                    if (end < paraEnd && end > pos
                            && Character.isHighSurrogate(text.charAt(end - 1))
                            && Character.isLowSurrogate(text.charAt(end))) {
                        end++;
                    }
                    // 行首禁则：下一行首若为收尾标点，并入本行；
                    // 并入数量设上限，防「整段都是标点」时一行吞掉全段、行宽失控
                    int merged = 0;
                    while (end < paraEnd && merged < 16
                            && FORBIDDEN_HEAD.indexOf(text.charAt(end)) >= 0) {
                        end++;
                        merged++;
                    }
                    all.add(new Line(pos, end));
                    pos = end;
                }
            }
            if (nl < 0) break;
            paraStart = nl + 1;
            if (paraStart == n) {
                // 文本以 '\n' 结尾：尾部空段不额外占行，避免空白末页
                break;
            }
        }
        if (all.isEmpty()) return pages;
        for (int i = 0; i < all.size(); i += linesPerPage) {
            Page p = new Page();
            int to = Math.min(all.size(), i + linesPerPage);
            for (int j = i; j < to; j++) p.lines.add(all.get(j));
            p.startOffset = p.lines.get(0).start;
            p.endOffset = p.lines.get(p.lines.size() - 1).end;
            pages.add(p);
        }
        return pages;
    }
}
