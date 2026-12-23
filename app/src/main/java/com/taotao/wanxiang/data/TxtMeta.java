package com.taotao.wanxiang.data;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TxtMeta {

    public static final class Result {
        public String name = "";
        public String author = "";
        public String intro = "";
    }

    private static final Pattern AUTHOR_TAG = Pattern.compile(
            "作者\\s*[:：]\\s*([^\\s\\]】）),，;；]{1,30})");
    private static final Pattern BRACKET_AUTHOR = Pattern.compile(
            "^[\\[【]([^\\]】]{1,30})[\\]】]\\s*(.+)$");
    private static final Pattern DASH_AUTHOR = Pattern.compile(
            "^(.{1,60}?)\\s*[-—–_]\\s*(?:作者\\s*[:：]\\s*)?([^\\s\\-—–_]{1,30})$");
    private static final Pattern HEAD_AUTHOR = Pattern.compile(
            "^\\s*作者\\s*[:：]\\s*(\\S.{0,29})$");
    private static final Pattern HEAD_NAME = Pattern.compile(
            "^\\s*(?:书名|作品名)\\s*[:：]\\s*《?([^》\\n]{1,60})》?\\s*$");
    private static final Pattern HEAD_INTRO = Pattern.compile(
            "^\\s*(?:内容简介|作品简介|简介)\\s*[:：]\\s*(.*)$");
    private static final String[] NAME_TAGS = {
            "完本", "全本", "完结", "精校版", "校对版", "修订版", "未删减",
            "删减版", "txt", "TXT", "小说", "全文", "最新版", "珍藏版"};

    private TxtMeta() {
    }

    public static Result parse(String displayName, String headText) {
        Result r = new Result();
        String base = stripExtension(displayName);
        parseFileName(base, r);
        parseHead(headText, r);
        if (r.name.isEmpty()) {
            r.name = cleanName(base);
        }
        if (r.name.isEmpty()) {
            r.name = "未命名书籍";
        }
        r.author = cleanAuthor(r.author);
        if (r.intro.length() > 1000) {
            r.intro = r.intro.substring(0, 1000).trim();
        }
        return r;
    }

    private static void parseFileName(String base, Result r) {
        String s = base.trim();
        Matcher tag = AUTHOR_TAG.matcher(s);
        if (tag.find()) {
            r.author = tag.group(1);
            s = (s.substring(0, tag.start()) + s.substring(tag.end())).trim();
            s = s.replaceAll("[（(\\[【]\\s*[）)\\]】]", "").trim();
        }
        int open = s.indexOf('《');
        int close = s.indexOf('》', open + 1);
        if (open >= 0 && close > open + 1) {
            r.name = cleanName(s.substring(open + 1, close));
            String rest = (s.substring(0, open) + " "
                    + s.substring(close + 1)).trim();
            if (r.author.isEmpty()) {
                r.author = authorFromRest(rest);
            }
            return;
        }
        Matcher bracket = BRACKET_AUTHOR.matcher(s);
        if (bracket.matches() && !isNameTag(bracket.group(1).trim())) {
            r.author = bracket.group(1).trim();
            r.name = cleanName(bracket.group(2));
            return;
        }
        Matcher dash = DASH_AUTHOR.matcher(s);
        if (dash.matches() && r.author.isEmpty()) {
            String left = cleanName(dash.group(1));
            String right = dash.group(2).trim();
            if (!left.isEmpty() && !isNameTag(right)
                    && !right.matches(".*\\d{4}.*")) {
                r.name = left;
                r.author = right;
                return;
            }
        }
        r.name = cleanName(s);
    }

    private static String authorFromRest(String rest) {
        String s = rest.replaceAll("^[\\s\\-—–_·:：,，]+", "")
                .replaceAll("[\\s\\-—–_·:：,，]+$", "").trim();
        s = s.replaceAll("^(?:作者|著)\\s*[:：]?\\s*", "").trim();
        if (s.isEmpty() || s.length() > 30 || isNameTag(s)) {
            return "";
        }
        return s;
    }

    private static void parseHead(String headText, Result r) {
        if (headText == null || headText.isEmpty()) {
            return;
        }
        String head = headText.length() > 4000
                ? headText.substring(0, 4000) : headText;
        String[] lines = head.split("\n", -1);
        StringBuilder intro = new StringBuilder();
        boolean inIntro = false;
        int scanned = 0;
        for (String raw : lines) {
            if (++scanned > 60) {
                break;
            }
            String line = raw.trim();
            if (inIntro) {
                if (line.isEmpty() || isChapterLine(line)
                        || line.startsWith("***") || line.startsWith("---")) {
                    break;
                }
                if (intro.length() > 0) {
                    intro.append('\n');
                }
                intro.append(line);
                if (intro.length() >= 1000) {
                    break;
                }
                continue;
            }
            if (line.isEmpty()) {
                continue;
            }
            Matcher name = HEAD_NAME.matcher(line);
            if (name.matches()) {
                r.name = cleanName(name.group(1));
                continue;
            }
            Matcher author = HEAD_AUTHOR.matcher(line);
            if (author.matches() && r.author.isEmpty()) {
                r.author = author.group(1).trim();
                continue;
            }
            Matcher introMatcher = HEAD_INTRO.matcher(line);
            if (introMatcher.matches()) {
                inIntro = true;
                String first = introMatcher.group(1).trim();
                if (!first.isEmpty()) {
                    intro.append(first);
                }
                continue;
            }
            if (isChapterLine(line)) {
                break;
            }
        }
        if (intro.length() > 0) {
            r.intro = intro.toString().trim();
        }
    }

    private static boolean isChapterLine(String line) {
        return line.matches("^第[0-9零一二三四五六七八九十百千两]+[章节回卷部篇].*")
                || line.matches("(?i)^chapter\\s+\\d+.*");
    }

    private static boolean isNameTag(String s) {
        if (s == null) {
            return true;
        }
        String t = s.trim();
        for (String tag : NAME_TAGS) {
            if (tag.equalsIgnoreCase(t)) {
                return true;
            }
        }
        return t.matches(".*(完本|全本|完结|精校|校对).*");
    }

    private static String cleanName(String s) {
        if (s == null) {
            return "";
        }
        String out = s.trim();
        out = out.replaceAll("[\\[【（(][^\\]】）)]{0,20}[\\]】）)]\\s*$", "")
                .trim();
        out = out.replaceAll("^[\\[【（(][^\\]】）)]{0,20}[\\]】）)]\\s*", "")
                .trim();
        out = out.replaceAll("^[\\s\\-—–_·:：,，]+", "")
                .replaceAll("[\\s\\-—–_·:：,，]+$", "").trim();
        if (isNameTag(out)) {
            return "";
        }
        return out;
    }

    private static String cleanAuthor(String s) {
        if (s == null) {
            return "";
        }
        String out = s.trim().replaceAll("[\\[【（(\\]】）)]", "").trim();
        out = out.replaceAll("(?i)\\s*(著|作品)$", "").trim();
        if (out.length() > 30 || isNameTag(out)) {
            return "";
        }
        return out;
    }

    private static String stripExtension(String displayName) {
        if (displayName == null || displayName.trim().isEmpty()) {
            return "";
        }
        String name = displayName.trim();
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        return name.trim();
    }
}
