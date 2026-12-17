package com.taotao.wanxiang.source;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ChapterQuality {

    public static final int MARKER_PENALTY = 100;

    public static final int SOUP_PENALTY = 100;

    public static final int STAR_SEGMENT_PENALTY = 30;

    public static final int STAR_CHAR_PENALTY = 10;

    public static final int REPLACEMENT_CHAR_PENALTY = 50;

    public static final int AD_PENALTY = 20;

    public static final int SHORT_PENALTY = 40;

    private static final String SOUP_SIGNATURE = "补快凌万八九勃勃波插潮";
    private static final String[] AD_WORDS = {"请收藏", "推荐票", "求月票", "加入书签", "最新网址"};

    private static final Pattern STAR_SEGMENT =
            Pattern.compile("[\\*⚹＊][^\\*⚹＊\n]{2,40}?[\\*⚹＊]");

    public static final class Candidate {
        public final String text;
        public final boolean main;

        public Candidate(String text, boolean main) {
            this.text = text;
            this.main = main;
        }
    }

    private ChapterQuality() {
    }

    public static boolean isHeavilyPolluted(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        if (text.contains(SOUP_SIGNATURE)) {
            return true;
        }
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (cp == 0x1F170 || cp == 0x1F171) {
                return true;
            }
            i += Character.charCount(cp);
        }
        return false;
    }

    public static int countHeavilyPolluted(List<String> texts) {
        if (texts == null) {
            return 0;
        }
        int n = 0;
        for (String t : texts) {
            if (isHeavilyPolluted(t)) {
                n++;
            }
        }
        return n;
    }

    public static final int EMPTY_PENALTY = 100000;

    public static int score(String text) {
        if (text == null || text.trim().isEmpty()) {
            return EMPTY_PENALTY;
        }
        int s = 0;

        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (cp == 0x1F170 || cp == 0x1F171) {
                s += MARKER_PENALTY;
            }
            i += Character.charCount(cp);
        }
        if (text.contains(SOUP_SIGNATURE)) {
            s += SOUP_PENALTY;
        }
        Matcher m = STAR_SEGMENT.matcher(text);
        while (m.find()) {
            if (cjkCount(m.group()) >= 2) {
                s += STAR_SEGMENT_PENALTY;
            }
        }
        int len = text.length();
        int rare = 0;
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c == '⚹') {
                s += STAR_CHAR_PENALTY;
            } else if (c == '�') {
                s += REPLACEMENT_CHAR_PENALTY;
            }

            if ((c >= '㐀' && c <= '䶿') || (c >= '龦' && c <= '鿿')) {
                rare++;
            }
        }

        if (len > 0) {
            double ratio = (double) rare / len;
            if (ratio > 0.02) {
                s += (int) Math.ceil((ratio - 0.02) * 2000);
            }
        }
        for (String w : AD_WORDS) {
            int idx = 0;
            while ((idx = text.indexOf(w, idx)) >= 0) {
                s += AD_PENALTY;
                idx += w.length();
            }
        }
        return s;
    }

    public static int pickBest(List<Candidate> cands) {
        if (cands == null || cands.isEmpty()) {
            return -1;
        }
        int n = cands.size();
        int[] scores = new int[n];
        int longest = 0;
        for (int i = 0; i < n; i++) {

            Candidate ci = cands.get(i);
            String t = ci == null ? null : ci.text;
            scores[i] = score(t);
            int len = t == null ? 0 : t.length();
            Candidate cl = cands.get(longest);
            String lt = cl == null ? null : cl.text;
            if (len > (lt == null ? 0 : lt.length())) {
                longest = i;
            }
        }
        Candidate cLong = cands.get(longest);
        int maxLen = cLong == null || cLong.text == null ? 0 : cLong.text.length();
        int[] adj = scores.clone();
        if (maxLen > 0) {
            for (int i = 0; i < n; i++) {
                if (i == longest) {
                    continue;
                }
                Candidate ci = cands.get(i);
                String t = ci == null ? null : ci.text;
                int len = t == null ? 0 : t.length();

                if (len < maxLen * 0.75 && scores[longest] <= scores[i]) {
                    adj[i] += SHORT_PENALTY;
                }
            }
        }
        int best = 0;
        for (int i = 1; i < n; i++) {
            Candidate ci = cands.get(i);
            Candidate cb = cands.get(best);
            boolean iMain = ci != null && ci.main;
            boolean bestMain = cb != null && cb.main;
            if (adj[i] < adj[best]
                    || (adj[i] == adj[best] && iMain && !bestMain)) {
                best = i;
            }
        }
        return best;
    }

    private static int cjkCount(String s) {
        int c = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);

            if ((ch >= '一' && ch <= '鿿') || (ch >= '㐀' && ch <= '䶿')) {
                c++;
            }
        }
        return c;
    }
}
