package com.taotao.wanxiang.data;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class BookmarkLogic {

    public static final int EXCERPT_MAX = 120;
    public static final int HIGHLIGHT_MAX = 2000;
    public static final int NOTE_MAX = 500;

    private BookmarkLogic() {
    }

    public static final class Segment {
        public final int start;
        public final int end;
        public final String text;

        Segment(int start, int end, String text) {
            this.start = start;
            this.end = end;
            this.text = text;
        }
    }

    public static String clean(String s, int max) {
        if (s == null) return "";
        String out = s.trim();
        if (max > 0 && out.length() > max) {
            int end = max;
            if (end > 0 && Character.isHighSurrogate(out.charAt(end - 1))) {
                end--;
            }
            out = out.substring(0, end);
        }
        return out;
    }

    public static String excerptOf(String text, int offset) {
        if (text == null || text.isEmpty()) return "";
        int start = Math.max(0, Math.min(offset, text.length()));
        while (start < text.length() && isBlank(text.charAt(start))) start++;
        if (start >= text.length()) return "";
        int end = start;
        while (end < text.length() && text.charAt(end) != '\n'
                && end - start < EXCERPT_MAX) {
            end++;
        }
        return collapse(text.substring(start, end));
    }

    public static String collapse(String s) {
        if (s == null) return "";
        return s.replaceAll("\\s+", " ").trim();
    }

    public static List<Segment> paragraphsOf(String text, int from, int to) {
        List<Segment> out = new ArrayList<Segment>();
        if (text == null || text.isEmpty()) return out;
        int lo = Math.max(0, Math.min(from, text.length()));
        int hi = Math.max(lo, Math.min(to, text.length()));
        if (hi <= lo) return out;
        int i = lo;
        while (i < hi) {
            int lineEnd = text.indexOf('\n', i);
            if (lineEnd < 0 || lineEnd > hi) lineEnd = hi;
            int s = i;
            int e = lineEnd;
            while (s < e && isBlank(text.charAt(s))) s++;
            while (e > s && isBlank(text.charAt(e - 1))) e--;
            if (e > s) {
                String seg = text.substring(s, Math.min(e, s + HIGHLIGHT_MAX));
                out.add(new Segment(s, Math.min(e, s + HIGHLIGHT_MAX), seg));
            }
            i = lineEnd + 1;
        }
        if (out.isEmpty() && hi > lo) {
            String seg = clean(text.substring(lo, hi), HIGHLIGHT_MAX);
            if (!seg.isEmpty()) out.add(new Segment(lo, hi, seg));
        }
        return out;
    }

    private static boolean isBlank(char c) {
        return Character.isWhitespace(c) || c == '　' || c == ' ';
    }

    public static List<Bookmark> sorted(List<Bookmark> items) {
        List<Bookmark> out = new ArrayList<Bookmark>();
        if (items != null) {
            for (Bookmark b : items) {
                if (b != null) out.add(b);
            }
        }
        Collections.sort(out, new Comparator<Bookmark>() {
            @Override public int compare(Bookmark a, Bookmark b) {
                if (a.chapterIndex != b.chapterIndex) {
                    return a.chapterIndex < b.chapterIndex ? -1 : 1;
                }
                if (a.charOffset != b.charOffset) {
                    return a.charOffset < b.charOffset ? -1 : 1;
                }
                if (a.kind != b.kind) return a.kind < b.kind ? -1 : 1;
                return a.createTime < b.createTime ? -1
                        : (a.createTime > b.createTime ? 1 : 0);
            }
        });
        return out;
    }

    public static String kindLabel(Bookmark b) {
        return b != null && b.isHighlight() ? "划线" : "书签";
    }

    public static String listLine(Bookmark b) {
        String title = b.chapterTitle == null ? "" : b.chapterTitle.trim();
        String body = b.isHighlight()
                ? collapse(b.excerpt) : collapse(b.excerpt);
        StringBuilder sb = new StringBuilder();
        sb.append(kindLabel(b));
        if (!title.isEmpty()) sb.append(" · ").append(title);
        if (!body.isEmpty()) sb.append('\n').append(body);
        String note = b.note == null ? "" : b.note.trim();
        if (!note.isEmpty()) sb.append('\n').append(note);
        return sb.toString();
    }

    static String dateLine(long ts) {
        if (ts <= 0) return "";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                .format(new Date(ts));
    }

    public static String exportTxt(String bookName, List<Bookmark> items) {
        StringBuilder sb = new StringBuilder();
        sb.append(clean(bookName, 200)).append('\n');
        String lastChapter = null;
        for (Bookmark b : sorted(items)) {
            String title = b.chapterTitle == null ? "" : b.chapterTitle.trim();
            if (!title.equals(lastChapter)) {
                lastChapter = title;
                sb.append('\n');
                if (!title.isEmpty()) sb.append(title).append('\n');
            }
            sb.append('[').append(kindLabel(b)).append("] ");
            String body = b.excerpt == null ? "" : b.excerpt.trim();
            if (!body.isEmpty()) sb.append(body);
            sb.append('\n');
            String note = b.note == null ? "" : b.note.trim();
            if (!note.isEmpty()) sb.append("备注：").append(note).append('\n');
            String date = dateLine(b.createTime);
            if (!date.isEmpty()) sb.append(date).append('\n');
        }
        return sb.toString();
    }

    public static String exportMarkdown(String bookName, List<Bookmark> items) {
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(escapeMd(clean(bookName, 200))).append('\n');
        String lastChapter = null;
        for (Bookmark b : sorted(items)) {
            String title = b.chapterTitle == null ? "" : b.chapterTitle.trim();
            if (!title.equals(lastChapter)) {
                lastChapter = title;
                sb.append('\n');
                if (!title.isEmpty()) {
                    sb.append("## ").append(escapeMd(title)).append("\n\n");
                }
            }
            String body = b.excerpt == null ? "" : b.excerpt.trim();
            if (b.isHighlight() && !body.isEmpty()) {
                for (String line : body.split("\n")) {
                    sb.append("> ").append(escapeMd(line.trim())).append('\n');
                }
            } else {
                sb.append("- ").append(kindLabel(b));
                if (!body.isEmpty()) sb.append("：").append(escapeMd(collapse(body)));
                sb.append('\n');
            }
            String note = b.note == null ? "" : b.note.trim();
            if (!note.isEmpty()) {
                sb.append('\n').append(escapeMd(note)).append('\n');
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    static String escapeMd(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("#", "\\#")
                .replace("*", "\\*")
                .replace("_", "\\_")
                .replace("`", "\\`")
                .replace("[", "\\[")
                .replace("]", "\\]")
                .replace(">", "\\>");
    }

    public static String exportFileName(String bookName, boolean markdown) {
        String name = clean(bookName, 60)
                .replaceAll("[\\\\/:*?\"<>|\\s]+", "_");
        if (name.isEmpty()) name = "书籍";
        return name + "-书签笔记" + (markdown ? ".md" : ".txt");
    }
}
