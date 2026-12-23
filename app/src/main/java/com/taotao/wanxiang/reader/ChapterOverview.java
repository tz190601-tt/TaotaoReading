package com.taotao.wanxiang.reader;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ChapterOverview {

    static final int CHARS_PER_MINUTE = 400;
    static final int SUMMARY_MAX_CHARS = 110;
    static final int SUMMARY_MIN_CHARS = 60;
    static final int MAX_TAGS = 4;

    private static final Set<String> STOP_BIGRAMS = new HashSet<String>();

    static {
        String[] stops = {
                "的了", "了的", "是的", "不是", "没有", "什么", "一个", "这个", "那个",
                "我们", "他们", "你们", "自己", "已经", "还是", "就是", "可以", "这样",
                "那样", "时候", "知道", "觉得", "起来", "出来", "进去", "过来", "过去",
                "但是", "因为", "所以", "如果", "虽然", "然后", "而且", "或者", "不过",
                "只是", "只有", "还有", "也是", "都是", "不会", "不能", "不要", "一下",
                "一点", "一些", "一种", "一样", "一起", "一直", "现在", "今天", "明天",
                "昨天", "之后", "之前", "以后", "以前", "这里", "那里", "哪里", "怎么",
                "为什么", "真的", "非常", "十分", "特别", "比较", "有些", "有的", "有人",
                "对方", "大家", "所有", "任何", "其他", "其它", "方面", "问题", "事情",
                "东西", "地方", "样子", "声音", "眼睛", "心里", "身上", "手里", "脸上",
                "看着", "听着", "想着", "走着", "笑着", "说道", "问道", "答道", "笑道",
                "点头", "摇头", "转身", "回头", "抬头", "低头", "开口", "沉默", "片刻",
                "一会", "一会儿", "忽然", "突然", "渐渐", "慢慢", "轻轻", "静静", "缓缓",
                "第一", "第二", "第三", "章节", "本章", "正文", "作者", "读者", "本书",
                "内容", "介绍", "开始", "结束", "继续", "进行", "通过", "对于", "关于",
                "由于", "因此", "然而", "同时", "另外", "此外", "首先", "其次", "最后",
                "总之", "例如", "比如", "包括", "主要", "重要", "不同", "相同", "相关",
                "需要", "应该", "必须", "可能", "也许", "大概", "几乎", "甚至", "尤其",
                "the", "and", "for", "with", "that", "this", "from", "were", "was", "are"
        };
        Collections.addAll(STOP_BIGRAMS, stops);
    }

    public static final int FILTER_ALL = 0;
    public static final int FILTER_UNREAD = 1;
    public static final int FILTER_DOWNLOADED = 2;

    private ChapterOverview() {
    }

    public static boolean matchesFilter(int index, int currentChapter,
                                        Set<Integer> downloaded, int filter) {
        if (index < 0) return false;
        if (filter == FILTER_UNREAD) {
            return currentChapter < 0 || index > currentChapter;
        }
        if (filter == FILTER_DOWNLOADED) {
            return downloaded != null && downloaded.contains(index);
        }
        return true;
    }

    public static List<Integer> filterIndexes(int total, int currentChapter,
                                              Set<Integer> downloaded, int filter) {
        List<Integer> out = new ArrayList<Integer>();
        for (int i = 0; i < total; i++) {
            if (matchesFilter(i, currentChapter, downloaded, filter)) out.add(i);
        }
        return out;
    }

    public static int estimateMinutes(int charCount) {
        if (charCount <= 0) {
            return 0;
        }
        return Math.max(1, (int) Math.round(charCount / (double) CHARS_PER_MINUTE));
    }

    public static String metaLine(int currentChapter, int totalChapters) {
        if (totalChapters <= 0) {
            return currentChapter >= 0 ? "当前第 " + (currentChapter + 1) + " 章" : "";
        }
        if (currentChapter >= 0) {
            return "当前第 " + (currentChapter + 1) + " 章 · 共 " + totalChapters + " 章";
        }
        return "共 " + totalChapters + " 章";
    }

    public static String summarize(String chapterText, String chapterTitle) {
        if (chapterText == null) {
            return "";
        }
        String title = chapterTitle == null ? "" : chapterTitle.trim();
        StringBuilder out = new StringBuilder();
        String[] paragraphs = chapterText.split("\n");
        for (String raw : paragraphs) {
            String p = raw == null ? "" : raw.trim();
            if (p.isEmpty()) {
                continue;
            }
            if (!title.isEmpty() && (p.equals(title) || title.startsWith(p)
                    || p.startsWith(title))) {
                continue;
            }
            appendSentences(out, p);
            if (out.length() >= SUMMARY_MAX_CHARS) {
                break;
            }
        }
        String s = out.toString().trim();
        if (s.length() > SUMMARY_MAX_CHARS) {
            s = s.substring(0, SUMMARY_MAX_CHARS).trim() + "…";
        }
        return s;
    }

    private static void appendSentences(StringBuilder out, String paragraph) {
        int start = 0;
        for (int i = 0; i < paragraph.length(); i++) {
            char c = paragraph.charAt(i);
            if (c == '。' || c == '！' || c == '？' || c == '；'
                    || c == '.' || c == '!' || c == '?') {
                String sentence = paragraph.substring(start, i + 1).trim();
                if (!sentence.isEmpty()) {
                    out.append(sentence);
                }
                start = i + 1;
                if (out.length() >= SUMMARY_MAX_CHARS) {
                    return;
                }
            }
        }
        if (start < paragraph.length()) {
            String rest = paragraph.substring(start).trim();
            if (!rest.isEmpty()) {
                out.append(rest);
            }
        }
    }

    public static List<String> keywords(String chapterText, String chapterTitle) {
        List<String> result = new ArrayList<String>();
        if (chapterText == null || chapterText.isEmpty()) {
            return result;
        }
        Set<String> seen = new HashSet<String>();
        for (String quoted : quotedTerms(chapterText)) {
            if (result.size() >= MAX_TAGS) {
                break;
            }
            if (seen.add(quoted)) {
                result.add(quoted);
            }
        }
        if (result.size() >= MAX_TAGS) {
            return result;
        }

        String title = chapterTitle == null ? "" : chapterTitle;
        Map<String, Integer> counts = new HashMap<String, Integer>();
        String norm = normalizeForKeywords(chapterText);
        for (int i = 0; i + 1 < norm.length(); i++) {
            String bigram = norm.substring(i, i + 2);
            if (bigram.indexOf(' ') >= 0 || STOP_BIGRAMS.contains(bigram)
                    || isAllAscii(bigram)) {
                continue;
            }
            Integer c = counts.get(bigram);
            counts.put(bigram, c == null ? 1 : c + 1);
        }
        List<Map.Entry<String, Integer>> sorted =
                new ArrayList<Map.Entry<String, Integer>>(counts.entrySet());
        Collections.sort(sorted, new Comparator<Map.Entry<String, Integer>>() {
            @Override
            public int compare(Map.Entry<String, Integer> a,
                               Map.Entry<String, Integer> b) {
                int byCount = Integer.compare(b.getValue(), a.getValue());
                return byCount != 0 ? byCount : a.getKey().compareTo(b.getKey());
            }
        });
        for (Map.Entry<String, Integer> e : sorted) {
            if (result.size() >= MAX_TAGS) {
                break;
            }
            if (e.getValue() < 3) {
                break;
            }
            String tag = extendTag(norm, e.getKey(), counts);
            if (title.contains(tag) || seen.contains(tag)) {
                continue;
            }
            boolean overlap = false;
            for (String existing : result) {
                if (existing.contains(tag) || tag.contains(existing)) {
                    overlap = true;
                    break;
                }
            }
            if (overlap) {
                continue;
            }
            seen.add(tag);
            result.add(tag);
        }
        return result;
    }

    private static String extendTag(String norm, String bigram,
                                    Map<String, Integer> counts) {
        String best = bigram;
        int idx = norm.indexOf(bigram);
        while (idx >= 0 && best.length() < 4) {
            int end = idx + best.length();
            if (end >= norm.length()) {
                break;
            }
            String extended = norm.substring(idx, end + 1);
            String tail = extended.substring(extended.length() - 2);
            Integer c = counts.get(tail);
            if (c == null || c < 3) {
                break;
            }
            best = extended;
        }
        return best;
    }

    private static List<String> quotedTerms(String text) {
        List<String> out = new ArrayList<String>();
        collectQuoted(text, '《', '》', out);
        collectQuoted(text, '“', '”', out);
        collectQuoted(text, '「', '」', out);
        return out;
    }

    private static void collectQuoted(String text, char open, char close,
                                      List<String> out) {
        int from = 0;
        while (from < text.length()) {
            int s = text.indexOf(open, from);
            if (s < 0) {
                return;
            }
            int e = text.indexOf(close, s + 1);
            if (e < 0) {
                return;
            }
            String term = text.substring(s + 1, e).trim();
            if (term.length() >= 2 && term.length() <= 8
                    && !term.contains("\n") && !out.contains(term)) {
                out.add(term);
            }
            from = e + 1;
        }
    }

    private static String normalizeForKeywords(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isCjk(c)) {
                sb.append(c);
            } else if (sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ') {
                sb.append(' ');
            }
        }
        return sb.toString();
    }

    private static boolean isCjk(char c) {
        return c >= 0x4E00 && c <= 0x9FFF;
    }

    private static boolean isAllAscii(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) > 127) {
                return false;
            }
        }
        return true;
    }
}
