package com.taotao.wanxiang.reader;

public final class PositionAnchor {

    static final int ANCHOR_LENGTH = 48;
    static final int MIN_ANCHOR_LENGTH = 12;

    private PositionAnchor() {
    }

    public static String extract(String text, int offset) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        int start = Math.max(0, Math.min(offset, text.length()));
        while (start < text.length() && isSkippable(text.charAt(start))) {
            start++;
        }
        if (start >= text.length()) {
            return "";
        }
        int end = Math.min(text.length(), start + ANCHOR_LENGTH);
        return text.substring(start, end);
    }

    public static int resolve(String text, int offset, String anchor) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int clamped = Math.max(0, Math.min(offset, text.length()));
        int found = resolveAnchor(text, clamped, anchor);
        return found >= 0 ? found : clamped;
    }

    public static double fractionOf(String text, int offset) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int clamped = Math.max(0, Math.min(offset, text.length()));
        return clamped / (double) text.length();
    }

    public static int resolveWithFraction(String text, String anchor,
                                          double fraction) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        double f = Double.isNaN(fraction) ? 0
                : Math.max(0, Math.min(1, fraction));
        int hint = (int) Math.round(f * text.length());
        int found = resolveAnchor(text, hint, anchor);
        return found >= 0 ? found : hint;
    }

    private static int resolveAnchor(String text, int nearOffset,
                                     String anchor) {
        String normAnchor = normalize(anchor);
        if (normAnchor.length() < MIN_ANCHOR_LENGTH) {
            return -1;
        }
        Normalized norm = normalizeWithMap(text);
        int found = findNearest(norm.text, normAnchor,
                normIndexOf(norm, nearOffset));
        if (found < 0) {
            String shorter = normAnchor.substring(0,
                    Math.min(normAnchor.length(), 24));
            if (shorter.length() >= MIN_ANCHOR_LENGTH) {
                found = findNearest(norm.text, shorter,
                        normIndexOf(norm, nearOffset));
            }
        }
        return found < 0 ? -1 : norm.map[found];
    }

    private static int findNearest(String haystack, String needle, int nearIndex) {
        int best = -1;
        int bestDist = Integer.MAX_VALUE;
        int from = 0;
        while (from <= haystack.length() - needle.length()) {
            int idx = haystack.indexOf(needle, from);
            if (idx < 0) {
                break;
            }
            int dist = Math.abs(idx - nearIndex);
            if (dist < bestDist) {
                bestDist = dist;
                best = idx;
            }
            from = idx + 1;
        }
        return best;
    }

    private static int normIndexOf(Normalized norm, int originalOffset) {
        int lo = 0;
        int hi = norm.map.length - 1;
        int result = norm.map.length;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (norm.map[mid] >= originalOffset) {
                result = mid;
                hi = mid - 1;
            } else {
                lo = mid + 1;
            }
        }
        return result;
    }

    private static String normalize(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!isSkippable(c)) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static Normalized normalizeWithMap(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        int[] map = new int[text.length()];
        int n = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!isSkippable(c)) {
                sb.append(c);
                map[n++] = i;
            }
        }
        int[] trimmed = new int[n];
        System.arraycopy(map, 0, trimmed, 0, n);
        return new Normalized(sb.toString(), trimmed);
    }

    private static boolean isSkippable(char c) {
        return Character.isWhitespace(c) || c == '　' || c == ' ' || c == '​';
    }

    private static final class Normalized {
        final String text;
        final int[] map;

        Normalized(String text, int[] map) {
            this.text = text;
            this.map = map;
        }
    }
}
