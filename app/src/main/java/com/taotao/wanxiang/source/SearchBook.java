package com.taotao.wanxiang.source;

import java.util.Map;

public class SearchBook {
    public String name = "";
    public String author = "";
    public String intro = "";
    public String coverUrl = "";

    public String bookUrl = "";
    public String lastChapter = "";

    public String kind = "";

    public String sourceUrl = "";
    public String sourceName = "";

    public int sourceType = 0;

    public boolean healthDemoted = false;

    public String tocUrl = "";

    public Map<String, Object> ruleVars;

    @Override
    public String toString() {
        return "SearchBook{" + name + " / " + author + " <" + bookUrl + ">}";
    }
}
