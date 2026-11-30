package com.taotao.reading.reader;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 本地 TXT 智能分章（纯 Java，无 Android 依赖，可 JVM 独立测试）。
 * 规则见类注释：标题正则 / 特殊独占行 / 不足 3 章时按约 8000 字段落边界切分。
 */
public final class ChapterSplitter {

    public static class Part {
        public String title;
        public int start, end;
        public Part() {}
        public Part(String title, int start, int end) { this.title = title; this.start = start; this.end = end; }
        @Override public String toString() { return "Part{" + title + "," + start + "," + end + "}"; }
    }

    private ChapterSplitter() {}

    // 第X章/回/节/卷/集/部/篇 开头
    private static final Pattern P_NUM = Pattern.compile(
            "^第[0-9零一二三四五六七八九十百千两]+[章回节卷集部篇].*");
    private static final Pattern P_CHAPTER = Pattern.compile("(?i)^chapter\\s+\\d+.*");
    // 特殊标题独占行（可带冒号后缀，如「番外：xxx」「番外篇」等宽松处理）
    private static final Pattern P_SPECIAL = Pattern.compile(
            "^(序章|楔子|前言|引子|番外|尾声|后记|大结局)(篇|卷)?([：:、·\\s].*)?$");

    private static class Hit { String title; int start; }

    private static boolean isTitle(String trimmed) {
        if (trimmed == null || trimmed.isEmpty() || trimmed.length() >= 50) return false;
        return P_NUM.matcher(trimmed).matches()
                || P_CHAPTER.matcher(trimmed).matches()
                || P_SPECIAL.matcher(trimmed).matches();
    }

    public static List<Part> split(String text) {
        List<Part> out = new ArrayList<Part>();
        if (text == null || text.isEmpty()) return out;

        // 按行扫描，记录每行起始偏移
        List<Hit> hits = new ArrayList<Hit>();
        int n = text.length();
        int lineStart = 0;
        while (lineStart <= n) {
            int nl = text.indexOf('\n', lineStart);
            int lineEnd = (nl < 0) ? n : nl;
            // 去掉行尾 \r
            int effEnd = lineEnd;
            if (effEnd > lineStart && text.charAt(effEnd - 1) == '\r') effEnd--;
            String raw = text.substring(lineStart, effEnd);
            String trimmed = raw.trim();
            if (isTitle(trimmed)) {
                Hit h = new Hit(); h.title = trimmed; h.start = lineStart; hits.add(h);
            }
            if (nl < 0) break;
            lineStart = nl + 1;
            if (lineStart == n) {
                // 末尾空行，无需再扫
                break;
            }
            if (lineStart > n) break;
        }

        if (hits.size() >= 3) {
            int firstStart = hits.get(0).start;
            int idx = 0;
            if (firstStart > 0) {
                String preamble = text.substring(0, firstStart).trim();
                if (preamble.length() > 200) {
                    out.add(new Part("前言", 0, firstStart));
                } else {
                    // 前置内容并入第一章：第一章从 0 开始
                    Hit h = hits.get(0);
                    Part p = new Part(h.title, 0, 0);
                    out.add(p);
                    idx = 1;
                    // 后续章节正常追加
                    for (int i = 1; i < hits.size(); i++) {
                        out.add(new Part(hits.get(i).title, hits.get(i).start, 0));
                    }
                    finishEnds(out, n);
                    return out;
                }
            }
            for (Hit h : hits) out.add(new Part(h.title, h.start, 0));
            finishEnds(out, n);
            return out;
        }

        // 章节不足：按约 8000 字在段落边界切分
        final int CHUNK = 8000;
        if (n <= CHUNK) {
            out.add(new Part("第1节", 0, n));
            return out;
        }
        int pos = 0;
        int sec = 1;
        while (pos < n) {
            int end;
            if (n - pos <= CHUNK) {
                end = n;
            } else {
                int target = pos + CHUNK;
                int fwd = text.indexOf('\n', target);
                int back = text.lastIndexOf('\n', target);
                int cut;
                if (fwd < 0 && back <= pos) cut = target;
                else if (fwd < 0) cut = back + 1;
                else if (back <= pos) cut = fwd + 1;
                else cut = (target - back <= fwd - target) ? back + 1 : fwd + 1;
                if (cut <= pos) cut = target;
                end = cut;
            }
            out.add(new Part("第" + sec + "节", pos, end));
            sec++;
            pos = end;
        }
        return out;
    }

    private static void finishEnds(List<Part> parts, int len) {
        for (int i = 0; i < parts.size(); i++) {
            parts.get(i).end = (i + 1 < parts.size()) ? parts.get(i + 1).start : len;
        }
    }
}
