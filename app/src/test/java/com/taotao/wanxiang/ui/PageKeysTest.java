package com.taotao.wanxiang.ui;

public class PageKeysTest {
    private static int failed;
    private static void check(String name, boolean ok) {
        if (!ok) { failed++; System.out.println("FAIL " + name); }
    }
    public static void main(String[] args) {
        check("order", PageKeys.ORDER.length == 5
                && PageKeys.HOME.equals(PageKeys.ORDER[0])
                && PageKeys.MINE.equals(PageKeys.ORDER[4]));
        check("titles", "万象".equals(PageKeys.TITLES[0])
                && "音乐".equals(PageKeys.TITLES[3]));
        check("legacy", PageKeys.BOOKS.equals(PageKeys.fromLegacyIndex(0))
                && PageKeys.VIDEO.equals(PageKeys.fromLegacyIndex(1))
                && PageKeys.MINE.equals(PageKeys.fromLegacyIndex(2))
                && PageKeys.fromLegacyIndex(3) == null);
        check("default books", PageKeys.BOOKS.equals(
                PageKeys.resolveInitial(null, null, null)));
        check("start page", PageKeys.HOME.equals(
                PageKeys.resolveInitial(null, null, PageKeys.HOME)));
        check("restored wins", PageKeys.MUSIC.equals(PageKeys.resolveInitial(
                null, PageKeys.MUSIC, PageKeys.HOME)));
        check("explicit wins", PageKeys.VIDEO.equals(PageKeys.resolveInitial(
                PageKeys.VIDEO, PageKeys.MUSIC, PageKeys.HOME)));
        check("invalid falls back", PageKeys.BOOKS.equals(
                PageKeys.resolveInitial("nope", "bad", "junk")));
        System.out.println("PageKeysTest failed=" + failed);
        if (failed > 0) System.exit(1);
    }
}
