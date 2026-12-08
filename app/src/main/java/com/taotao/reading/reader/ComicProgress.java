package com.taotao.reading.reader;

import java.util.Locale;

/**
 * 漫画阅读进度编码（v2.1.0，纯类，JVM 可测）。
 *
 * <p>漫画进度无法复用文字书的字符偏移：口径是「看到本章第几页、页内
 * 滚到什么比例」。按既定方案零改表——章序仍走 books 表的
 * last_chapter_index（BookDao.updateProgress），页位置编码成字符串
 * {@code p{页号}@{页内比例}} 存 Prefs（键 comic_pos_{bookId}_{chapterIndex}）。
 * 解码容错：空/非法一律回 (0, 0)，绝不因坏数据崩溃或跳错页。</p>
 */
public final class ComicProgress {

    /** 页位置：page 从 0 起；ratio 为页内滚动比例 0..1（分页模式恒 0）。 */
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

    /** 编码：{@code p{page}@{ratio}}，ratio 保留 3 位小数并钳制到 [0,1]。 */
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

    /** 解码；null/空/格式非法返回 (0, 0)。 */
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
