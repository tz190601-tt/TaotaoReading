package com.taotao.wanxiang.video;

import java.util.List;
import java.util.Locale;

public final class EpisodeMatcher {

    public static final class Identity {
        public final int number;
        public final String marker;

        Identity(int number, String marker) {
            this.number = number;
            this.marker = marker;
        }
    }

    private EpisodeMatcher() {
    }

    public static String normalize(String name) {
        if (name == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(name.length());
        boolean lastSpace = false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c >= '０' && c <= '９') {
                c = (char) ('0' + (c - '０'));
            } else if (c >= 'Ａ' && c <= 'Ｚ') {
                c = (char) ('A' + (c - 'Ａ'));
            } else if (c >= 'ａ' && c <= 'ｚ') {
                c = (char) ('a' + (c - 'ａ'));
            } else if (c == '：') {
                c = ':';
            } else if (c == '　') {
                c = ' ';
            }
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                if (out.length() == 0 || lastSpace) {
                    continue;
                }
                lastSpace = true;
                out.append(' ');
                continue;
            }
            lastSpace = false;
            out.append(c);
        }
        String s = out.toString().trim();
        return s.toLowerCase(Locale.ROOT);
    }

    public static Identity parse(String name) {
        String s = normalize(name);
        if (s.isEmpty()) {
            return new Identity(-1, "");
        }
        String season = "";
        int seasonEnd = -1;
        int seasonStart = -1;
        int seasonNum = -1;
        for (int i = 0; i + 1 < s.length(); i++) {
            if (s.charAt(i) != '第') {
                continue;
            }
            NumSpan span = readNumber(s, i + 1);
            if (span == null) {
                continue;
            }
            int after = skipSpaces(s, span.end);
            if (after < s.length() && s.charAt(after) == '季') {
                seasonNum = span.value;
                seasonStart = i;
                seasonEnd = after + 1;
                break;
            }
        }
        if (seasonNum >= 0) {
            season = "s" + seasonNum;
        }
        NumSpan ep = findEpisodeNumber(s, seasonStart, seasonEnd);
        if (ep == null) {
            return new Identity(-1, markerOf(s, -1, -1, seasonStart, seasonEnd, season));
        }
        return new Identity(ep.value,
                markerOf(s, ep.start, ep.end, seasonStart, seasonEnd, season));
    }

    private static String markerOf(String s, int epStart, int epEnd,
                                   int seasonStart, int seasonEnd, String season) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (epStart >= 0 && i >= epStart && i < epEnd) {
                continue;
            }
            if (seasonStart >= 0 && i >= seasonStart && i < seasonEnd) {
                continue;
            }
            char c = s.charAt(i);
            if (c == ' ' || c == '-' || c == '_' || c == '·' || c == ':' || c == '.'
                    || c == '第' || c == '集' || c == '话' || c == '期' || c == '回') {
                continue;
            }
            out.append(c);
        }
        String rest = out.toString();
        if (rest.equals("ep") || rest.equals("e")) {
            rest = "";
        }
        return season.isEmpty() ? rest : season + "|" + rest;
    }

    private static final class NumSpan {
        final int value;
        final int start;
        final int end;

        NumSpan(int value, int start, int end) {
            this.value = value;
            this.start = start;
            this.end = end;
        }
    }

    private static int skipSpaces(String s, int i) {
        while (i < s.length() && s.charAt(i) == ' ') {
            i++;
        }
        return i;
    }

    private static NumSpan readNumber(String s, int from) {
        int i = skipSpaces(s, from);
        if (i >= s.length()) {
            return null;
        }
        char c = s.charAt(i);
        if (c >= '0' && c <= '9') {
            int start = i;
            long value = 0;
            while (i < s.length() && s.charAt(i) >= '0' && s.charAt(i) <= '9') {
                value = value * 10 + (s.charAt(i) - '0');
                if (value > 100000) {
                    return null;
                }
                i++;
            }
            return new NumSpan((int) value, start, i);
        }
        int cn = chineseValue(c);
        if (cn >= 0 || c == '十' || c == '百') {
            int start = i;
            int value = 0;
            int current = 0;
            boolean any = false;
            while (i < s.length()) {
                char ch = s.charAt(i);
                int d = chineseValue(ch);
                if (d >= 0) {
                    current = d;
                    any = true;
                    i++;
                } else if (ch == '十') {
                    value += (current == 0 ? 1 : current) * 10;
                    current = 0;
                    any = true;
                    i++;
                } else if (ch == '百') {
                    value += (current == 0 ? 1 : current) * 100;
                    current = 0;
                    any = true;
                    i++;
                } else {
                    break;
                }
            }
            value += current;
            if (!any || value <= 0 || value > 100000) {
                return null;
            }
            return new NumSpan(value, start, i);
        }
        return null;
    }

    private static int chineseValue(char c) {
        switch (c) {
            case '零':
                return 0;
            case '一':
                return 1;
            case '二':
            case '两':
                return 2;
            case '三':
                return 3;
            case '四':
                return 4;
            case '五':
                return 5;
            case '六':
                return 6;
            case '七':
                return 7;
            case '八':
                return 8;
            case '九':
                return 9;
            default:
                return -1;
        }
    }

    private static NumSpan findEpisodeNumber(String s, int seasonStart, int seasonEnd) {
        for (int i = 0; i < s.length(); i++) {
            if (seasonStart >= 0 && i >= seasonStart && i < seasonEnd) {
                continue;
            }
            char c = s.charAt(i);
            if (c == '第') {
                NumSpan span = readNumber(s, i + 1);
                if (span != null) {
                    int after = skipSpaces(s, span.end);
                    if (after < s.length() && (s.charAt(after) == '集'
                            || s.charAt(after) == '话' || s.charAt(after) == '期'
                            || s.charAt(after) == '回')) {
                        return new NumSpan(span.value, i, after + 1);
                    }
                    return new NumSpan(span.value, i, span.end);
                }
            }
            if (c == 'e') {
                int j = i + 1;
                if (j < s.length() && s.charAt(j) == 'p') {
                    j++;
                    if (s.startsWith("isode", j)) {
                        j += 5;
                    }
                }
                NumSpan span = readNumber(s, j);
                if (span != null && span.start == skipSpaces(s, j)) {
                    return new NumSpan(span.value, i, span.end);
                }
            }
        }
        NumSpan whole = readNumber(s, 0);
        if (whole != null) {
            int after = skipSpaces(s, whole.end);
            if (after >= s.length()) {
                return whole;
            }
            char tail = s.charAt(after);
            if (tail == '集' || tail == '话') {
                return new NumSpan(whole.value, whole.start, after + 1);
            }
        }
        return null;
    }

    public static boolean sameIdentity(String a, String b) {
        String na = normalize(a);
        String nb = normalize(b);
        if (!na.isEmpty() && na.equals(nb)) {
            return true;
        }
        Identity ia = parse(a);
        Identity ib = parse(b);
        return ia.number >= 0 && ia.number == ib.number
                && ia.marker.equals(ib.marker);
    }

    public static int match(String targetName, int targetLineSize,
                            List<EpisodeParser.Episode> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return -1;
        }
        String target = normalize(targetName);
        int exact = -1;
        for (int i = 0; i < candidates.size(); i++) {
            if (target.equals(normalize(candidates.get(i).name))) {
                exact = i;
                break;
            }
        }
        if (exact >= 0) {
            return exact;
        }
        Identity id = parse(targetName);
        if (id.number >= 0) {
            int found = -1;
            for (int i = 0; i < candidates.size(); i++) {
                Identity other = parse(candidates.get(i).name);
                if (other.number == id.number && other.marker.equals(id.marker)) {
                    if (found >= 0) {
                        return -1;
                    }
                    found = i;
                }
            }
            return found;
        }
        if (targetLineSize == 1 && candidates.size() == 1) {
            return 0;
        }
        return -1;
    }
}
