package com.taotao.wanxiang.data;

public class Bookmark {

    public static final int KIND_BOOKMARK = 0;
    public static final int KIND_HIGHLIGHT = 1;

    public long id;
    public long bookId;
    public int chapterIndex;
    public int charOffset;
    public int endOffset;
    public int kind;
    public String chapterTitle;
    public String excerpt;
    public String note;
    public String anchor;
    public long createTime;
    public long updateTime;

    public Bookmark() {
    }

    public boolean isHighlight() {
        return kind == KIND_HIGHLIGHT;
    }
}
