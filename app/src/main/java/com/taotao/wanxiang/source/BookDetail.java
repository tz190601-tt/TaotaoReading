package com.taotao.wanxiang.source;

public class BookDetail {
    public String name = "";
    public String author = "";
    public String intro = "";
    public String coverUrl = "";
    public String bookUrl = "";
    public String lastChapter = "";
    public String kind = "";
    public String sourceUrl = "";
    public String sourceName = "";

    public String tocUrl = "";

    @Override
    public String toString() {
        return "BookDetail{" + name + " / " + author + " <" + bookUrl + "> toc=<" + tocUrl + ">}";
    }
}
