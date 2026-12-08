package com.taotao.reading.ui;

/**
 * 漫画/文字双语义文案（v2.2.0 纯类，可 JVM 单测）：全 App 涉及
 * 「章/话」「本数构成」的展示文案统一从这里出，避免各页面各写一套
 * 导致漫画被叫成章节、话数被叫成章数。
 */
public final class ComicLabels {

    private ComicLabels() {
    }

    /** Legado bookSourceType：2 = 漫画。 */
    public static boolean isComicType(int sourceType) {
        return sourceType == 2;
    }

    /**
     * 搜索/发现/详情的「最新」行：漫画叫「最新话」，文字叫「最新章节」；
     * lastChapter 为空时返回空串（调用方据此隐藏该行）。
     */
    public static String latestLine(boolean comic, String lastChapter) {
        if (lastChapter == null || lastChapter.isEmpty()) {
            return "";
        }
        return (comic ? "最新话：" : "最新章节：") + lastChapter;
    }

    /**
     * 书架进度文案（不含作者/下载角标，调用方按旧口径拼接）：
     * 漫画优先报话数进度——读过时「读到第 X 话 · 共 Y 话」，未读时
     * 「共 Y 话」；文字沿用旧口径「已读 P%」。信息不足时返回空串。
     *
     * @param lastChapterIndex 已读到的章节下标（0 起；>0 才算读过，
     *                         与书架旧口径一致）
     */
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

    /** 整本下载角标：单位随类型走（漫画=话，文字=章）。 */
    public static String downloadBadge(boolean comic, boolean complete, int done) {
        if (complete) {
            return "已下载";
        }
        return "已缓存 " + done + (comic ? " 话" : " 章");
    }

    /**
     * 书源页计数行：总数带文字/漫画构成，让导入漫画源包后的数量一眼可核。
     * comicCount 为 0 时退回旧文案，不给纯文字用户添噪音。
     */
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

    /** 导入完成提示：总数 + 漫画数（为 0 时不提漫画）。 */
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
