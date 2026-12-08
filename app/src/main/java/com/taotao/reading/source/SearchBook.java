package com.taotao.reading.source;

/** 搜索结果 / 发现列表中的一本书（轻量信息）。 */
public class SearchBook {
    public String name = "";
    public String author = "";
    public String intro = "";
    public String coverUrl = "";
    /** 详情页 URL（已转绝对地址）。 */
    public String bookUrl = "";
    public String lastChapter = "";
    /** 分类 / 标签（Legado 中常以逗号或竖线分隔）。 */
    public String kind = "";
    /** 来源书源标识与名称。 */
    public String sourceUrl = "";
    public String sourceName = "";
    /** 来源书源类型（Legado bookSourceType，2=漫画）；由引擎按书源回填，供发现页分组与标记。 */
    public int sourceType = 0;
    /** 目录页 URL（搜索阶段一般为空，详情阶段回填）。 */
    public String tocUrl = "";

    @Override
    public String toString() {
        return "SearchBook{" + name + " / " + author + " <" + bookUrl + ">}";
    }
}
