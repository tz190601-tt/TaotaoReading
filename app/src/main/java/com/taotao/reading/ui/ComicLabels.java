package com.taotao.reading.ui;

public final class ComicLabels {

    private ComicLabels() {
    }

    public static boolean isComicType(int sourceType) {
        return sourceType == 2;
    }

    public static String latestLine(boolean comic, String lastChapter) {
        if (lastChapter == null || lastChapter.isEmpty()) {
            return "";
        }
        return (comic ? "最新话：" : "最新章节：") + lastChapter;
    }

    public static String shelfProgress(boolean comic, int lastChapterIndex, int totalChapters) {
        if (totalChapters <= 0) {
            return "";
        }
        if (comic) {
            if (lastChapterIndex > 0) {
                int cur = Math.min(lastChapterIndex + 1, totalChapters);
                return "读到第 " + cur + " 话 · 共 " + totalChapters + " 话";
            }
            return "共 " + totalChapters + " 话";
        }
        if (lastChapterIndex > 0) {
            int pct = (int) Math.min(100, (lastChapterIndex + 1) * 100f / totalChapters);
            return "已读 " + pct + "%";
        }
        return "";
    }

    public static String downloadBadge(boolean comic, boolean complete, int done) {
        if (complete) {
            return "已下载";
        }
        return "已缓存 " + done + (comic ? " 话" : " 章");
    }

    public static String sourceCountLine(int total, int comicCount, long enabled) {
        if (total <= 0) {
            return "尚未导入书源";
        }
        StringBuilder sb = new StringBuilder("共 ").append(total).append(" 个");
        if (comicCount > 0) {
            sb.append("（文字 ").append(total - comicCount)
                    .append(" · 漫画 ").append(comicCount).append("）");
        }
        sb.append("，已启用 ").append(enabled).append(" 个");
        return sb.toString();
    }

    public static String importResultLine(int total, int comicCount) {
        if (total <= 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder("成功导入 ").append(total).append(" 个书源");
        if (comicCount > 0) {
            sb.append("（含漫画 ").append(comicCount).append(" 个）");
        }
        return sb.toString();
    }
}
