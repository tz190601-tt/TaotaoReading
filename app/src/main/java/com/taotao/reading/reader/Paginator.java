package com.taotao.reading.reader;

import java.util.ArrayList;
import java.util.List;

/**
 * 纯逻辑分页器：仅依赖 Measurer 接口测宽，不依赖 Android。
 * 偏移约定：Line 的 [start,end) 为字符偏移；'\n' 本身可不被任何 Line 覆盖；
 * Page.endOffset 等于该页最后一行 end。
 *
 * <p>v1.0.8 起支持排版选项 {@link LayoutOptions}：段首缩进（首行可用宽
 * 相应缩减，缩进量记在 Line.indentPx 供绘制偏移；段首原有的全角/半角
 * 空格会被跳过避免双重缩进）与段距（段末行后额外间距，计入分页高度
 * 累加，不再是旧版「仅绘制时视觉追加、可能溢出页底」的近似）。
 * 选项全为 0 时与旧版逐行分组行为完全等价。</p>
 */
public final class Paginator {

    public interface Measurer {
        /** 从 start 起最多能放入 maxWidthPx 的字符数（应 >=0）。 */
        int fitChars(String s, int start, float maxWidthPx);

        /** [start,end) 在实际字形宽度下是否不超过 maxWidthPx；不支持时默认放行。 */
        default boolean fits(String s, int start, int end, float maxWidthPx) {
            return true;
        }
    }

    /** 排版选项（px）；默认全 0 = 旧行为。 */
    public static class LayoutOptions {
        public int paraGapPx = 0;        // 段末行之后的额外间距
        public int firstLineIndentPx = 0; // 段首行缩进（同时缩减该行可用宽）
    }

    public static class Line {
        public int start, end;
        /** 段首行缩进（px），绘制时 x 偏移；非段首行为 0。 */
        public int indentPx;
        /** 是否段落首行 / 段落末行（段距与缩进判定）。 */
        public boolean paraFirst, paraLast;
        public Line() {}
        public Line(int s, int e) { start = s; end = e; }
    }
    public static class Page { public int startOffset, endOffset; public List<Line> lines = new ArrayList<Line>(); }

    // 行首禁则：这些收尾标点不得出现在行首，出现时并入上一行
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
                // 空段落（含段落间空行）：占一行高，start=end；它本身即分隔，
                // 不再叠加段距、也不缩进
                all.add(new Line(paraStart, paraStart));
            } else {
                int pos = paraStart;
                if (indent > 0) {
                    // 段首已有的全角/半角空格跳过（不绘制），统一由 indentPx 缩进，
                    // 避免「原文两格 + 排版两格」的双重缩进
                    while (pos < paraEnd) {
                        char c = text.charAt(pos);
                        if (c == ' ' || c == '　' || c == '\t') pos++;
                        else break;
                    }
                }
                if (pos >= paraEnd) {
                    // 整段都是空格：按空行处理（不产出零宽正文行）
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
                        // 代理对保护：切点落在高/低代理之间会把 emoji 等字符拆成
                        // 两行各画半个（乱码方块），把低代理并入本行
                        if (end < paraEnd && end > pos
                                && Character.isHighSurrogate(text.charAt(end - 1))
                                && Character.isLowSurrogate(text.charAt(end))) {
                            end++;
                        }
                        // 行首禁则：下一行首若为收尾标点，仅在实测宽度仍能容纳时并入。
                        // 数量上限继续防「整段都是标点」时无限吞并。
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
                // 文本以 '\n' 结尾：尾部空段不额外占行，避免空白末页
                break;
            }
        }
        if (all.isEmpty()) return pages;
        // 原文已经用空行分段时，空行自身提供视觉间距，不再叠加段末 gap。
        for (int i = 0; i + 1 < all.size(); i++) {
            Line line = all.get(i);
            Line next = all.get(i + 1);
            if (line.paraLast && next.start == next.end) {
                line.paraLast = false;
            }
        }
        // 按高度累加组页：每行占 lineHeightPx，段末行后再加 paraGap（尾随
        // 间距允许超出页高——它落在页底之下、绘制时不再画后续行，无溢出）。
        // paraGap=0 时累加结果与旧版「每 linesPerPage 行一组」完全等价。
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
