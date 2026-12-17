package com.taotao.wanxiang.reader;

import java.util.Locale;

public final class ComicProgress {

    public static final class Pos {
        public int page;
        public float ratio;

        public Pos(int page, float ratio) {
            this.page = page;
            this.ratio = ratio;
        }
    }

    private ComicProgress() {
    }

    public static String encode(int page, float ratio) {
        int p = Math.max(0, page);
        float r = ratio;
        if (Float.isNaN(r) || r < 0f) {
            r = 0f;
        }
        if (r > 1f) {
            r = 1f;
        }
        return "p" + p + "@" + String.format(Locale.ROOT, "%.3f", r);
    }

    public static Pos decode(String s) {
        if (s == null) {
            return new Pos(0, 0f);
        }
        String t = s.trim();
        if (t.length() < 3 || t.charAt(0) != 'p') {
            return new Pos(0, 0f);
        }
        int at = t.indexOf('@');
        if (at <= 1) {
            return new Pos(0, 0f);
        }
        try {
            int page = Integer.parseInt(t.substring(1, at).trim());
            float ratio = Float.parseFloat(t.substring(at + 1).trim());
            if (page < 0) {
                page = 0;
            }
            if (Float.isNaN(ratio) || ratio < 0f) {
                ratio = 0f;
            }
            if (ratio > 1f) {
                ratio = 1f;
            }
            return new Pos(page, ratio);
        } catch (NumberFormatException e) {
            return new Pos(0, 0f);
        }
    }
}
