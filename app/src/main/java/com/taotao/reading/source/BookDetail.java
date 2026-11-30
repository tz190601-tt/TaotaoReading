package com.taotao.reading.source;

/** 书籍详情（字段同 SearchBook，仅信息不含目录列表，另带 tocUrl）。 */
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
    /** 目录页 URL（已转绝对地址；规则未给出时等于 bookUrl）。 */
    public String tocUrl = "";

    @Override
    public String toString() {
        return "BookDetail{" + name + " / " + author + " <" + bookUrl + "> toc=<" + tocUrl + ">}";
    }
}
