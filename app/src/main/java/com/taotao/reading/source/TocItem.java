package com.taotao.reading.source;

/** 目录中的一章。 */
public class TocItem {
    public String title = "";
    /** 章节页 URL（已转绝对地址）。 */
    public String url = "";

    public TocItem() {
    }

    public TocItem(String title, String url) {
        this.title = title == null ? "" : title;
        this.url = url == null ? "" : url;
    }

    @Override
    public String toString() {
        return "TocItem{" + title + " <" + url + ">}";
    }
}
