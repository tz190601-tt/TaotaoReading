package com.taotao.reading.source;

import java.util.HashMap;
import java.util.Map;

/**
 * 一次书源操作（搜索 / 详情 / 目录 / 正文）的规则求值上下文。
 *
 * <p>承载 JS 规则需要的全部绑定来源：书源本身（含 jsLib、header）、当前页
 * baseUrl、搜索关键词与页码、书籍字段、章节字段，以及 {@code java.put/get}
 * 与 {@code @put/@get} 共用的变量表。每个操作创建一个实例，在同一线程内
 * 顺序使用；并发搜索时每源一个，互不干扰。</p>
 */
public final class RuleContext {

    /** 所属书源，可为 null（无源的纯规则求值，如单元测试）。 */
    public final BookSource source;

    /** 当前响应页的最终 URL（相对地址解析与 JS 的 baseUrl 绑定）。 */
    public String baseUrl = "";

    /** 搜索关键词（JS 绑定 key；非搜索场景为空串）。 */
    public String key = "";
    /** 搜索页码（JS 绑定 page）。 */
    public int page = 1;

    // ---- 书籍字段（JS 绑定 book 的属性来源） ----
    public String bookName = "";
    public String bookAuthor = "";
    public String bookUrl = "";
    public String tocUrl = "";
    public String bookKind = "";
    public String bookIntro = "";
    public String bookCover = "";
    public String lastChapter = "";

    // ---- 章节字段（JS 绑定 chapter 的属性来源，正文场景使用） ----
    public String chapterUrl = "";
    public String chapterTitle = "";
    public int chapterIndex = 0;

    /** 单次 JS 求值超时（毫秒）。 */
    public long jsTimeoutMs = 10_000L;

    /**
     * 本次操作的 JS 累计预算截止时刻（epoch 毫秒，0 = 不设累计上限）。
     * 1.0.1 新增：单次求值每次都重置 10 秒 deadline，一个源的结果列表里
     * 几十条字段级 @js 规则可以合法地连跑数分钟。列表型链路由
     * SourceEngine 设为「开始 + 12 秒」（搜索 v1.1.3 落地；发现 explore /
     * exploreKinds 于 v1.5.1 补齐同口径），JsEngine 每次求值的 deadline
     * 取 min(单次超时, 累计预算剩余)，到点后该源后续 JS 直接超时收尾。
     */
    public long jsBudgetEndMs = 0L;

    /** 变量表：java.put/get 与后续 @put/@get 共用。 */
    public final Map<String, Object> vars = new HashMap<>();

    private JsEngine jsEngine;

    public RuleContext(BookSource source) {
        this.source = source;
    }

    /** 懒创建的 JS 引擎（jsLib 在引擎首次求值时执行一次）。同步防并发首访建出两个引擎。 */
    public synchronized JsEngine js() {
        if (jsEngine == null) {
            jsEngine = new JsEngine(this);
        }
        return jsEngine;
    }

    /** 是否已创建 JS 引擎（避免为纯非 JS 规则付出初始化成本的判断用）。 */
    public boolean hasJs() {
        return jsEngine != null;
    }
}
