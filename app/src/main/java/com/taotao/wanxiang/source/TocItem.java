package com.taotao.wanxiang.source;

public class TocItem {
    public String title = "";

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
