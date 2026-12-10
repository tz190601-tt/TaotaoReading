package com.taotao.reading.data;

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

    public int type;
    public long lastReadTime;
    public long addTime;

    public Book() {
    }
}
