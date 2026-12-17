package com.taotao.wanxiang.util;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class IntroCleaner {

    private static final String[] DROP_LABELS = {
            "最后更新时间", "更新时间", "更新日期"
    };

    private static final String[] KEEP_LABELS = {
            "内容简介", "书籍简介", "作品简介", "小说简介", "图书简介", "简介"
    };

    private static final Pattern LABEL_PATTERN = buildLabelPattern();

    private static Pattern buildLabelPattern() {

        StringBuilder sb = new StringBuilder("(^|[\\s\\p{P}\\p{S}])(");
        boolean first = true;
        for (String l : DROP_LABELS) {
            if (!first) sb.append('|');
            sb.append(Pattern.quote(l));
            first = false;
        }
        for (String l : KEEP_LABELS) {
            sb.append('|').append(Pattern.quote(l));
        }
        sb.append(")\\s*[:：]");
        return Pattern.compile(sb.toString());
    }

    private IntroCleaner() {}

    public static String clean(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return "";
        }
        Matcher m = LABEL_PATTERN.matcher(s);
        List<String> kept = new ArrayList<>();
        int prevEnd = 0;
        String prevLabel = null;
        boolean found = false;
        while (m.find()) {
            found = true;
            addSegment(kept, prevLabel, s.substring(prevEnd, m.start(2)));
            prevLabel = m.group(2);
            prevEnd = m.end();
        }
        if (!found) {

            String only = stripLeadingSymbols(s);
            return only.trim();
        }
        addSegment(kept, prevLabel, s.substring(prevEnd));
        StringBuilder out = new StringBuilder();
        for (String seg : kept) {
            if (seg.isEmpty()) continue;
            if (out.length() > 0) out.append('\n');
            out.append(seg);
        }
        return out.toString().trim();
    }

    private static void addSegment(List<String> kept, String label, String segment) {
        if (label != null && isDropLabel(label)) {
            return;
        }
        String seg = stripLeadingSymbols(segment).trim();
        if (!seg.isEmpty()) {
            kept.add(seg);
        }
    }

    private static boolean isDropLabel(String label) {
        for (String l : DROP_LABELS) {
            if (l.equals(label)) return true;
        }
        return false;
    }

    static String stripLeadingSymbols(String s) {

        int i = 0;
        while (i < s.length()) {
            int cp = s.codePointAt(i);
            if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)
                    || cp == 0xFEFF || cp == 0xFE0F) {
                i += Character.charCount(cp);
                continue;
            }
            int type = Character.getType(cp);
            if (type == Character.OTHER_SYMBOL || type == Character.MATH_SYMBOL) {
                i += Character.charCount(cp);
                continue;
            }
            break;
        }
        return s.substring(i);
    }
}
