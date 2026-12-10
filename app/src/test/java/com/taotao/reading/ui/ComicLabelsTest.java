package com.taotao.reading.ui;

public class ComicLabelsTest {

    public static void main(String[] args) {

        assertEquals("最新话：第 12 话", ComicLabels.latestLine(true, "第 12 话"));
        assertEquals("最新章节：第一章", ComicLabels.latestLine(false, "第一章"));
        assertEquals("", ComicLabels.latestLine(true, ""));
        assertEquals("", ComicLabels.latestLine(false, null));

        assertEquals("读到第 3 话 · 共 10 话", ComicLabels.shelfProgress(true, 2, 10));
        assertEquals("共 10 话", ComicLabels.shelfProgress(true, 0, 10));
        assertEquals("", ComicLabels.shelfProgress(true, 0, 0));

        assertEquals("读到第 10 话 · 共 10 话", ComicLabels.shelfProgress(true, 15, 10));

        assertEquals("已读 30%", ComicLabels.shelfProgress(false, 2, 10));
        assertEquals("", ComicLabels.shelfProgress(false, 0, 10));

        assertEquals("已下载", ComicLabels.downloadBadge(true, true, 10));
        assertEquals("已缓存 4 话", ComicLabels.downloadBadge(true, false, 4));
        assertEquals("已缓存 4 章", ComicLabels.downloadBadge(false, false, 4));

        assertEquals("共 41 个（文字 8 · 漫画 33），已启用 41 个",
                ComicLabels.sourceCountLine(41, 33, 41));
        assertEquals("共 8 个，已启用 5 个", ComicLabels.sourceCountLine(8, 0, 5));
        assertEquals("尚未导入书源", ComicLabels.sourceCountLine(0, 0, 0));

        assertEquals("成功导入 33 个书源（含漫画 33 个）",
                ComicLabels.importResultLine(33, 33));
        assertEquals("成功导入 5 个书源", ComicLabels.importResultLine(5, 0));
        assertEquals("", ComicLabels.importResultLine(0, 0));

        assertTrue(ComicLabels.isComicType(2));
        assertTrue(!ComicLabels.isComicType(0));

        System.out.println("ComicLabelsTest OK");
    }

    private static void assertEquals(String expected, String actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected <" + expected + "> but was <" + actual + ">");
        }
    }

    private static void assertTrue(boolean v) {
        if (!v) {
            throw new AssertionError("expected true");
        }
    }
}
