package com.taotao.wanxiang.ui;

public final class PageKeys {

    public static final String HOME = "HOME";
    public static final String BOOKS = "BOOKS";
    public static final String VIDEO = "VIDEO";
    public static final String MUSIC = "MUSIC";
    public static final String MINE = "MINE";

    public static final String[] ORDER = {HOME, BOOKS, VIDEO, MUSIC, MINE};
    public static final String[] TITLES = {"万象", "书架", "影视", "音乐", "我的"};

    public static final String PREF_START_PAGE = "start_page_key";

    private PageKeys() {}

    public static int indexOf(String key) {
        if (key == null) return -1;
        for (int i = 0; i < ORDER.length; i++) {
            if (ORDER[i].equals(key)) return i;
        }
        return -1;
    }

    public static boolean isValid(String key) {
        return indexOf(key) >= 0;
    }

    public static String keyAt(int index) {
        if (index < 0 || index >= ORDER.length) return BOOKS;
        return ORDER[index];
    }

    public static String fromLegacyIndex(int legacy) {
        switch (legacy) {
            case 0:
                return BOOKS;
            case 1:
                return VIDEO;
            case 2:
                return MINE;
            default:
                return null;
        }
    }

    public static String resolveInitial(String explicitKey, String restoredKey,
                                        String startPageKey) {
        if (isValid(explicitKey)) return explicitKey;
        if (isValid(restoredKey)) return restoredKey;
        if (isValid(startPageKey)) return startPageKey;
        return BOOKS;
    }
}
