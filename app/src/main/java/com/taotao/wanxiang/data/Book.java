package com.taotao.wanxiang.data;

public class Book {

    public long id;
    public String name;
    public String author;
    public String intro;
    public String coverUrl;

    public String localPath;

    public String charset;

    public String sourceUrl;

    public String bookUrl;

    public String tocUrl;
    public String lastChapterTitle;
    public int totalChapters;
    public int lastChapterIndex;

    public int lastReadOffset;

    public String lastReadAnchor;

    public int localKind;

    public static final int LOCAL_KIND_UNKNOWN = 0;
    public static final int LOCAL_KIND_EPUB = 1;
    public static final int LOCAL_KIND_TXT = 2;

    public boolean isEpubLocal() {
        if (type != 0) {
            return false;
        }
        if (localKind == LOCAL_KIND_EPUB) {
            return true;
        }
        if (localKind == LOCAL_KIND_TXT) {
            return false;
        }
        boolean hasCoverFile = coverUrl != null && coverUrl.startsWith("file://");
        boolean hasAuthor = author != null && !author.trim().isEmpty();
        return hasCoverFile || hasAuthor;
    }

    public int type;
    public long lastReadTime;
    public long addTime;

    public Book() {
    }
}
