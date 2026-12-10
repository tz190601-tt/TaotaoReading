package com.taotao.reading.source;

import java.util.Map;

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
    /**
     * 搜索健康折叠标记（v2.3.16，D 包第 4 件）：来源源在真机四环统计里
     * 处于「连续失败」状态、本条结果已被折叠到列表末尾时为 true，
     * 供结果行标注「近期多次失败」。瞬时字段，不落库、每次搜索重算。
     */
    public boolean healthDemoted = false;
    /** 目录页 URL（搜索阶段一般为空，详情阶段回填）。 */
    public String tocUrl = "";
    /**
     * 本书在搜索/发现阶段由 java.put / @put 写入的规则变量（v2.3.11）。
     * Legado 里这类变量随书条目走、详情/目录阶段可 java.get 回读
     * （漫客栈 comic_id、看漫画 bid 即此形态）；此前本引擎搜索上下文
     * 用完即弃，变量恒丢失。同时也镜像进 SourceRuleState（按书 URL
     * 索引），书架重开本书时详情链可再载入。
     */
    public Map<String, Object> ruleVars;

    @Override
    public String toString() {
        return "SearchBook{" + name + " / " + author + " <" + bookUrl + ">}";
    }
}
