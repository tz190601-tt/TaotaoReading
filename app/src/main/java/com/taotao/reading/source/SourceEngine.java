package com.taotao.reading.source;

import com.taotao.reading.util.FriendlyError;
import com.taotao.reading.util.Http;
import com.taotao.reading.util.IntroCleaner;
import com.taotao.reading.util.Json;
import com.taotao.reading.util.ReplaceRules;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

import java.io.IOException;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 书源执行引擎：搜索 / 详情 / 目录 / 正文。
 *
 * <p>全部为同步阻塞方法，调用方负责放到后台线程。网络统一走 util.Http，
 * 响应按规则判断走 JSON（AnalyzeRule JSON 模式）还是 HTML（jsoup）路径。</p>
 */
public final class SourceEngine {

    static {
        // 净化规则的 @js: 替换需要 JS 求值能力：引擎类一加载即接线，
        // 保证 applySourceReplace 等路径与阅读页 purify 共用同一求值器
        JsEngine.installIntoReplaceRules();
    }

    private SourceEngine() {
    }

    /**
     * 引擎诊断日志：走 System.out（Android 上进 logcat，JVM 自测环境亦可见），
     * 只打关键失败点（解析不出根节点等），避免逐源逐规则刷屏。
     */
    static void log(String msg) {
        System.out.println("[TaotaoSource] " + msg);
    }

    /**
     * 需要登录异常（v1.1.2）：抓取被站点以 401/403 或跳转登录页拦截时抛出。
     * 实际提示机制是异常消息本身：消息是给用户看的干净中文，FriendlyError
     * 原样保留、上层按普通错误文案展示。（v2.0.1 更正：原注释称「UI 层据此
     * 提示」并不属实——全仓没有任何 instanceof 本类的消费点，search/explore
     * 还会把它包成普通 Exception 再抛；不要据旧注释去找不存在的分支。）
     */
    public static class LoginRequiredException extends Exception {
        public LoginRequiredException(BookSource src, String what, int code) {
            super("书源[" + srcName(src) + "]" + what + "被拦截（HTTP " + code
                    + "）：该源需要登录，请到「书源」页对该源点『登录』，登录后再试");
        }
    }

    /**
     * 分型数据失败（v2.3.15，漫画根治 A 包第 1/3 件）：请求已通的前提下，
     * 把「源站没数据」与「数据异常」与网络层请求失败明确分开——
     * 此前三者混在同一批「为空」异常里，MangaDex 的「该条目在源站
     * 无托管图片」被报成网络异常、漫客栈 sign 失败产出的坏目录被
     * 当成功，都是口径不分型的后果。本类不挂 IOException cause，
     * FriendlyError 不会把它的文案改写成网络口径；各环 catch 到
     * 本类一律原样上抛，不再二次包装。
     */
    public static class SourceDataException extends Exception {
        public enum Kind {
            /** 请求已通，但源站没有返回可用数据（下架/无托管/接口正常返回空）。 */
            EMPTY,
            /** 返回了数据，但关键字段缺失或未过校验（规则过时/中间链断裂）。 */
            INVALID
        }

        public final Kind kind;

        public SourceDataException(Kind kind, String message) {
            super(message);
            this.kind = kind;
        }
    }

    /** 「源站没数据」型失败：文案固定含「源站没数据」，与请求失败区分。 */
    static SourceDataException emptyData(String message) {
        return new SourceDataException(SourceDataException.Kind.EMPTY, message);
    }

    /** 「数据异常」型失败：文案固定含「数据异常」，与请求失败区分。 */
    static SourceDataException invalidData(String message) {
        return new SourceDataException(SourceDataException.Kind.INVALID, message);
    }

    /**
     * 四环调用观察者（v2.3.16，漫画根治 D 包第 3 件）：真机健康统计的
     * 数据入口。引擎五个公开入口（search/fetchDetail/fetchToc/
     * fetchContent/fetchComicImages）在出口统一回调一次，把成败与
     * 失败分型报给观察者；观察者由 App 层注册（落盘到
     * data.SourceStatsStore），引擎本身不碰存储——JVM harness 无
     * 观察者时静默跳过。观察者抛任何异常都被吞掉：统计是旁路，
     * 绝不能反过来带崩抓取。
     */
    public interface FetchObserver {
        void onFetch(String sourceUrl, SourceStats.Ring ring, boolean success,
                     SourceStats.FailKind kind);
    }

    private static volatile FetchObserver fetchObserver;

    /** 注册四环观察者（App 启动时调用一次；传 null 注销）。 */
    public static void setFetchObserver(FetchObserver observer) {
        fetchObserver = observer;
    }

    /** 出口统一上报：无观察者/无源 URL 时跳过；观察者异常一律吞掉。 */
    static void notifyFetch(BookSource src, SourceStats.Ring ring, boolean success,
                            Throwable error) {
        FetchObserver o = fetchObserver;
        if (o == null || src == null || src.bookSourceUrl == null
                || src.bookSourceUrl.isEmpty()) {
            return;
        }
        try {
            o.onFetch(src.bookSourceUrl, ring, success,
                    success ? SourceStats.FailKind.NONE : SourceStats.classify(error));
        } catch (Throwable ignored) {
            // 统计旁路故障不影响抓取主流程
        }
    }

    /** 响应是否表现为「需要登录」：401，或最终地址被跳到登录页。 */
    static boolean looksLikeLoginBlock(Http.Response resp, String requestUrl) {
        if (resp == null) {
            return false;
        }
        if (resp.code == 401) {
            return true;
        }
        String f = resp.finalUrl == null ? "" : resp.finalUrl.toLowerCase(Locale.ROOT);
        return !f.isEmpty() && !f.equals(requestUrl == null ? "" : requestUrl.toLowerCase(Locale.ROOT))
                && (f.contains("/login") || f.contains("passport") || f.contains("signin")
                || f.contains("user/login") || f.contains("account/login"));
    }

    /**
     * 统一页面抓取（v1.1.2）：解析 URL 自带的 Legado 选项后缀（charset 等）、
     * 带源 Cookie、按选项 charset 解码，并做登录拦截判定。详情/目录/正文
     * 共用——旧实现三处都是裸 Http.get，选项 charset 永远到不了抓取层。
     */
    static Http.Response fetchPage(BookSource src, String rawUrl, String what)
            throws Exception {
        CharsetDecider.UrlOptions opt = CharsetDecider.parseUrlOptions(rawUrl);
        Map<String, String> headers = parseHeader(src == null ? null : src.header);
        headers.putAll(opt.headers);
        Http.Response resp;
        try {
            // v2.2.4 诊断修复：选项里的 method/body 此前被丢弃、一律发 GET，
            // 与搜索链 doRequest 的口径不一致；带 POST 选项的详情/目录 URL
            // （Legado 常见写法）在本链永远拿不到数据，现同口径分发。
            if (opt.body != null
                    || (opt.method != null && !"GET".equalsIgnoreCase(opt.method))) {
                resp = Http.request(opt.url,
                        opt.method == null ? "POST" : opt.method,
                        headers, opt.body, opt.charset, TIMEOUT_MS,
                        src == null ? null : src.bookSourceUrl);
            } else {
                resp = Http.get(opt.url, headers, TIMEOUT_MS, opt.charset,
                        src == null ? null : src.bookSourceUrl);
            }
        } catch (IOException e) {
            throw e;
        }
        if (looksLikeLoginBlock(resp, opt.url)) {
            throw new LoginRequiredException(src, what, resp.code);
        }
        if (resp.code == 403 && src != null && LoginUrlResolver.hasLogin(src)) {
            // 403 且该源声明了登录入口：大概率是未登录被拦，给明确提示；
            // 未声明登录的源 403 多为站点风控，不误报登录。
            throw new LoginRequiredException(src, what, resp.code);
        }
        // v2.3.19 审查 H1：HTTP 错误状态不再当成功解析——404/500 错误页
        // 此前会被解析成空目录/假正文并记健康成功。抛网络型错误带状态码。
        if (resp.code >= 400) {
            throw new IOException("书源[" + srcName(src) + "]" + what
                    + "请求失败：HTTP " + resp.code);
        }
        return resp;
    }

    private static final int TIMEOUT_MS = 15000;
    /** 搜索专用单源请求超时（v1.1.3，C 组）：详情/正文维持 15 秒，
     *  搜索收紧到 8 秒——慢源不再独占搜索池线程拖长整体收尾。 */
    private static final int SEARCH_TIMEOUT_MS = 8000;
    /** 列表型链路（搜索 / 发现）的单源 JS 累计预算（毫秒）：字段级 @js
     *  逐条重置单次超时，靠累计预算封顶整源 JS 总时长。v1.1.3 搜索先行
     *  落地 12 秒；v1.5.1 补齐发现两处（explore 与 exploreKinds 的
     *  exploreUrl JS 求值），与搜索同口径共用本常量。 */
    private static final long LIST_JS_BUDGET_MS = 12_000L;
    /** 单源搜索结果上限（v1.1.3，C 组）：只取搜索第一页本就如此；
     *  平台源一次模糊命中可回几百条，60 条足够覆盖单源真实候选，
     *  超出部分多为蹭词噪声，截断可显著降低聚合/排序/渲染压力。 */
    private static final int MAX_SEARCH_RESULTS_PER_SOURCE = 60;
    private static final int MAX_TOC_PAGES = 20;
    private static final int MAX_CONTENT_PAGES = 10;
    // v2.3.19 审查 H6：产物总量上限（单页 body 上限挡不住条目数膨胀）
    private static final int MAX_EXPLORE_RESULTS_PER_SOURCE = 300;
    private static final int MAX_TOC_ITEMS = 30000;
    private static final int MAX_CONTENT_CHARS = 4_000_000;
    private static final int MAX_COMIC_IMAGES = 2000;

    /** 块级标签集合：htmlToText 时在其前后产生换行。 */
    private static final Set<String> BLOCK_TAGS = new HashSet<>(Arrays.asList(
            "p", "div", "li", "tr", "h1", "h2", "h3", "h4", "h5", "h6",
            "blockquote", "section", "article", "header", "footer", "pre",
            "table", "ul", "ol", "dl", "dd", "dt", "figure", "figcaption",
            "main", "nav", "aside", "fieldset", "form", "hr", "td", "th"));

    // ------------------------------------------------------------------
    // 搜索
    // ------------------------------------------------------------------

    /**
     * 用关键字搜索单源。
     *
     * @throws Exception 请求或解析失败时抛出，消息带书源名
     */
    public static List<SearchBook> search(BookSource src, String keyword) throws Exception {
        try {
            List<SearchBook> r = searchInternal(src, keyword);
            notifyFetch(src, SourceStats.Ring.SEARCH, true, null);
            return r;
        } catch (Exception e) {
            notifyFetch(src, SourceStats.Ring.SEARCH, false, e);
            throw e;
        }
    }

    private static List<SearchBook> searchInternal(BookSource src, String keyword)
            throws Exception {
        try {
            RuleContext ctx = new RuleContext(src);
            // 1.0.1：给单源搜索设 JS 累计预算——字段级 @js 规则逐条重置
            // 单次 10 秒 deadline，几十条结果的源能连跑数分钟拖住搜索池。
            // v1.1.3：预算由 25 秒收紧到 12 秒，与 8 秒请求超时合围单源总耗时。
            ctx.jsBudgetEndMs = System.currentTimeMillis() + LIST_JS_BUDGET_MS;
            ctx.key = keyword == null ? "" : keyword;
            ctx.page = 1;
            ctx.baseUrl = src.bookSourceUrl == null ? "" : src.bookSourceUrl;
            RequestSpec spec = buildSearchRequest(ctx, src, ctx.key);
            spec.timeoutMs = SEARCH_TIMEOUT_MS;
            Http.Response resp = doRequest(spec);
            if (looksLikeLoginBlock(resp, spec.url)
                    || (resp.code == 403 && LoginUrlResolver.hasLogin(src))) {
                throw new LoginRequiredException(src, "搜索", resp.code);
            }
            if (resp.code >= 400) {
                throw new IOException("书源[" + srcName(src) + "]搜索请求失败：HTTP "
                        + resp.code);
            }
            String body = resp.body == null ? "" : resp.body;
            String baseUrl = resp.finalUrl != null && !resp.finalUrl.isEmpty()
                    ? resp.finalUrl : spec.url;
            ctx.baseUrl = baseUrl;

            Map<String, String> rule = src.ruleSearch;
            String bookListRule = rule.get("bookList");
            List<SearchBook> out = new ArrayList<>();
            if (bookListRule == null || bookListRule.trim().isEmpty()) {
                return out;
            }
            Object root = prepareRoot(body, baseUrl, bookListRule);
            if (root == null) {
                // v2.3.15（A1）：JSON 规则却解析不出根节点 = 返回内容
                // 不是合法 JSON（多为被拦截页/接口已变更）——这是故障
                // 不是「没搜到」，判数据异常抛出，不再无声返回空集把
                // 故障伪装成无结果（v2.0.1 起只有日志留痕，不够）。
                throw invalidData("书源[" + srcName(src) + "]搜索数据异常："
                        + "接口返回内容无法按 JSON 解析（可能被拦截或接口已变更）");
            }
            int rawCount = 0;
            int droppedCount = 0;
            for (Object item : AnalyzeRule.getElements(ctx, root, bookListRule)) {
                rawCount++;
                Map<String, Object> varsBefore = new LinkedHashMap<>(ctx.vars);
                SearchBook book = new SearchBook();
                book.name = AnalyzeRule.getString(ctx, item, rule.get("name"));
                book.author = AnalyzeRule.getString(ctx, item, rule.get("author"));
                book.intro = AnalyzeRule.getString(ctx, item, rule.get("intro"));
                book.coverUrl = resolve(baseUrl, AnalyzeRule.getString(ctx, item, rule.get("coverUrl")));
                book.bookUrl = resolve(baseUrl, AnalyzeRule.getString(ctx, item, rule.get("bookUrl")));
                book.lastChapter = AnalyzeRule.getString(ctx, item, rule.get("lastChapter"));
                book.kind = AnalyzeRule.getString(ctx, item, rule.get("kind"));
                book.sourceUrl = src.bookSourceUrl;
                book.sourceName = src.bookSourceName;
                book.sourceType = src.bookSourceType;
                cleanDisplayFields(book);
                if (book.name.isEmpty() || book.bookUrl.isEmpty()) {
                    droppedCount++;
                    continue;
                }
                captureItemVars(src, book, varsBefore, ctx);
                out.add(book);
                if (out.size() >= MAX_SEARCH_RESULTS_PER_SOURCE) {
                    break; // 单源上限：截断模糊命中的长尾噪声
                }
            }
            // v2.3.15（A1）：接口正常返回 0 条仍是合法空结果（站内
            // 真没这本书），照常返回空集；但「解析出条目却全部因缺
            // 书名/链接被丢」是规则与接口脱节，判数据异常抛出。
            if (rawCount > 0 && out.isEmpty()) {
                throw invalidData("书源[" + srcName(src) + "]搜索数据异常："
                        + "共解析到 " + rawCount + " 条结果，但全部缺少书名或链接"
                        + "（规则可能已过时）");
            }
            if (droppedCount > 0) {
                log("search 丢弃缺书名/链接条目 " + droppedCount + "/" + rawCount
                        + ": " + srcName(src));
            }
            return out;
        } catch (SourceDataException e) {
            throw e;
        } catch (Exception e) {
            e.printStackTrace();
            throw new Exception("书源[" + srcName(src) + "]搜索失败: " + FriendlyError.of(e), e);
        }
    }

    /**
     * 展示字段统一 HTML 清洗：name / author / intro / kind / lastChapter
     * 若含 HTML 标签（如详情 intro 规则用了 {@code @html} 提取器，取到
     * {@code <span>最新章节：</span><a ...>第29章</a>} 这类带标签内容），
     * 用 {@link AnalyzeRule#stripHtml} 去标签留纯文本。URL 类字段不清洗；
     * 正文 content 不走这里（有自己的 htmlToText 管线）。
     */
    static void cleanDisplayFields(SearchBook book) {
        if (book == null) {
            return;
        }
        book.name = AnalyzeRule.stripHtml(book.name);
        book.author = AnalyzeRule.stripHtml(book.author);
        book.intro = IntroCleaner.clean(AnalyzeRule.stripHtml(book.intro));
        book.lastChapter = AnalyzeRule.stripHtml(book.lastChapter);
        book.kind = AnalyzeRule.stripHtml(book.kind);
    }

    /**
     * 捕获一条搜索/发现结果求值期间新增或变更的规则变量（java.put/@put），
     * 挂到该书条目上并合并进 SourceRuleState（v2.3.11）。Legado 里这类
     * 变量随书走：漫客栈 ruleSearch.name 里 java.put("comic_id")、
     * 看漫画搜索阶段 @put 的 bid，都要在详情/目录阶段读回；此前搜索
     * 上下文用完即弃，跨阶段状态（v2.3.5）只覆盖了详情 init 一条路径，
     * 搜索阶段写入的变量恒丢失。
     */
    private static void captureItemVars(BookSource src, SearchBook book,
                                        Map<String, Object> varsBefore, RuleContext ctx) {
        Map<String, Object> changed = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : ctx.vars.entrySet()) {
            if (!varsBefore.containsKey(e.getKey())
                    || !Objects.equals(varsBefore.get(e.getKey()), e.getValue())) {
                changed.put(e.getKey(), e.getValue());
            }
        }
        if (changed.isEmpty()) {
            return;
        }
        book.ruleVars = changed;
        String stateKey = SourceRuleState.key(src, book.bookUrl);
        if (stateKey != null) {
            Map<String, Object> merged = SourceRuleState.snapshot(stateKey);
            merged.putAll(changed);
            SourceRuleState.saveFrom(stateKey, merged);
        }
    }

    /** 详情版展示字段清洗，字段集与 {@link #cleanDisplayFields(SearchBook)} 一致。 */
    static void cleanDisplayFields(BookDetail detail) {
        if (detail == null) {
            return;
        }
        detail.name = AnalyzeRule.stripHtml(detail.name);
        detail.author = AnalyzeRule.stripHtml(detail.author);
        detail.intro = IntroCleaner.clean(AnalyzeRule.stripHtml(detail.intro));
        detail.lastChapter = AnalyzeRule.stripHtml(detail.lastChapter);
        detail.kind = AnalyzeRule.stripHtml(detail.kind);
    }

    // ------------------------------------------------------------------
    // 发现（explore）
    // ------------------------------------------------------------------

    /** 发现分类：标题 + URL 模板（可含 {{page}}，可为相对地址，拉取时解析）。 */
    public static class ExploreKind {
        public String title = "";
        public String url = "";

        public ExploreKind() {
        }

        public ExploreKind(String title, String url) {
            this.title = title == null ? "" : title;
            this.url = url == null ? "" : url;
        }
    }

    /**
     * 解析书源的发现分类，优先级：
     * 1) 书源 JSON 自带 exploreKinds 字段（数组 [{title,url}] 或单个对象）；
     * 2) exploreUrl 本身是 JSON 数组（Legado 常见写法）；
     * 3) exploreUrl 是文本形态：每行一个「标题::url」（或纯 url），多个分类
     *    也可用 {@code &&} 分隔（luanmuc 合集里普通型 exploreUrl 实际多为此形态）；
     * 4) exploreUrl 是 JS（@js:/&lt;js&gt;），严格求值后按 2)/3) 解析结果；
     *    求值失败或结果为空返回空列表——不把整段 JS 原文伪造成分类
     *    （旧行为会生成一个 URL 为 JS 源码的「全部」分类，点开必然无数据）；
     * 5) exploreUrl 是单个普通 URL 模板 → 单个「全部」分类。
     * 无 exploreUrl 返回空列表。本方法只做本地解析（JS 求值除外），不主动发
     * 网络请求（JS 内部调用 java.ajax 的属书源自身行为）。
     */
    public static List<ExploreKind> exploreKinds(BookSource src) {
        return cleanKinds(exploreKindsRaw(src));
    }

    private static List<ExploreKind> exploreKindsRaw(BookSource src) {
        List<ExploreKind> out = new ArrayList<>();
        if (src == null) {
            return out;
        }
        if (src.exploreKinds != null && !src.exploreKinds.trim().isEmpty()) {
            out.addAll(parseKindsAuto(src.exploreKinds));
            if (!out.isEmpty()) {
                return out;
            }
        }
        String raw = src.exploreUrl == null ? "" : src.exploreUrl.trim();
        if (raw.isEmpty()) {
            return out;
        }
        String lower = raw.toLowerCase(Locale.ROOT);
        if (lower.startsWith("@js:") || lower.contains("<js>")) {
            RuleContext ctx = new RuleContext(src);
            // v1.5.1：与搜索同口径设 JS 累计预算（此前发现链路未设）
            ctx.jsBudgetEndMs = System.currentTimeMillis() + LIST_JS_BUDGET_MS;
            ctx.baseUrl = src.bookSourceUrl == null ? "" : src.bookSourceUrl;
            String evaluated = evalUrlJsStrict(ctx, raw);
            if (evaluated == null || evaluated.trim().isEmpty()) {
                return out;
            }
            evaluated = evaluated.trim();
            out.addAll(parseKindsAuto(evaluated));
            return out;
        }
        out.addAll(parseKindsAuto(raw));
        if (out.isEmpty() && !raw.startsWith("[") && !raw.startsWith("{")) {
            out.add(new ExploreKind("全部", raw));
        }
        return out;
    }

    /**
     * 分类文本统一入口：先 JSON 解析（含坏条目抢救），解析不出才回退文本
     * 形态——但 JSON 形态（[ / { 开头）绝不回退文本切行：多行美化 JSON 一旦
     * 整串解析失败，逐行切开会把每个 JSON 碎片行造一条假分类（真实数据
     * 「免费小说1」曾产出 1778 条碎片行，真机上即整屏无用条目）。
     */
    private static List<ExploreKind> parseKindsAuto(String text) {
        List<ExploreKind> out = new ArrayList<>(parseKindsJson(text));
        if (out.isEmpty() && text != null) {
            String t = text.trim();
            if (!t.startsWith("[") && !t.startsWith("{")) {
                out.addAll(parseKindsText(text));
            }
        }
        return out;
    }

    /**
     * 文本形态的分类列表解析（Legado 常见写法）：以换行或 {@code &&} 分隔，
     * 每段为「标题::url」或纯 url（标题缺省为「全部」）；url 为空的段跳过。
     * 含 "::" 时 {@code &&} 视为分隔符；不含 "::" 时只按行拆分，避免把
     * URL 查询串里的 {@code &&} 误拆。解析不出任何分类返回空列表。
     */
    static List<ExploreKind> parseKindsText(String text) {
        List<ExploreKind> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        String t = text.trim();
        if (t.isEmpty()) {
            return out;
        }
        String[] segments = t.contains("::")
                ? t.split("&&|\\r?\\n") : t.split("\\r?\\n");
        for (String seg : segments) {
            String s = seg.trim();
            if (s.isEmpty()) {
                continue;
            }
            int idx = s.indexOf("::");
            if (idx >= 0) {
                String title = s.substring(0, idx).trim();
                String url = s.substring(idx + 2).trim();
                if (!url.isEmpty()) {
                    out.add(new ExploreKind(title.isEmpty() ? "全部" : title, url));
                }
            } else {
                out.add(new ExploreKind("全部", s));
            }
        }
        return out;
    }

    /**
     * 严格版 URL JS 求值（仅供 exploreKinds）：JS 形态求值失败 / 结果为空
     * 返回空串，绝不像 {@link #evalUrlJs} 那样回退原文——发现分类若把 JS
     * 源码当 URL 就会造出点开无数据的假分类。非 JS 形态原样返回入参。
     * {@code 前缀<js>...</js>} 形态只求值 JS 段并拼回前缀。
     */
    private static String evalUrlJsStrict(RuleContext ctx, String urlPart) {
        if (urlPart == null) {
            return "";
        }
        String t = urlPart.trim();
        String lower = t.toLowerCase(Locale.ROOT);
        try {
            if (lower.startsWith("@js:")) {
                return JsEngine.stringify(ctx.js().eval(t.substring(4), null));
            }
            int jsStart = lower.indexOf("<js>");
            int jsEnd = lower.lastIndexOf("</js>");
            if (jsStart >= 0 && jsEnd > jsStart) {
                String prefix = t.substring(0, jsStart);
                String code = t.substring(jsStart + 4, jsEnd);
                String evaluated = JsEngine.stringify(ctx.js().eval(code, null));
                if (evaluated.isEmpty()) {
                    return "";
                }
                return prefix + evaluated;
            }
        } catch (Throwable ignored) {
            return "";
        }
        return t;
    }

    /** 把 JSON 文本解析为分类列表：数组逐项取 title/name 与 url；单对象视为一个分类。 */
    private static List<ExploreKind> parseKindsJson(String text) {
        List<ExploreKind> out = new ArrayList<>();
        Object root;
        try {
            root = Json.parse(text);
        } catch (RuntimeException e) {
            // 容错抢救：合集数据里个别条目损坏（如标题缺了个引号）会让整串
            // 解析失败——逐个顶层对象单独解析、坏的跳过，别让一个坏条目
            // 拖垮整个源的分类（实测「免费小说1」40517 字节数组因此全废）
            if (text != null && text.trim().startsWith("[")) {
                for (String frag : splitTopLevelObjects(text)) {
                    try {
                        Object o = Json.parse(frag);
                        if (o instanceof Map) {
                            ExploreKind k = kindFromMap(Json.asObject(o));
                            if (k != null) {
                                out.add(k);
                            }
                        }
                    } catch (RuntimeException ignored) {
                        // 坏条目跳过，其余继续
                    }
                }
            }
            return out;
        }
        if (root instanceof Map) {
            ExploreKind k = kindFromMap(Json.asObject(root));
            if (k != null) {
                out.add(k);
            }
            return out;
        }
        if (root instanceof List) {
            for (Object item : (List<?>) root) {
                if (item instanceof Map) {
                    ExploreKind k = kindFromMap(Json.asObject(item));
                    if (k != null) {
                        out.add(k);
                    }
                }
            }
        }
        return out;
    }

    /** 把文本按顶层 {@code {...}} 对象切开（跟踪字符串与转义），供 JSON 抢救解析用。 */
    private static List<String> splitTopLevelObjects(String text) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        int start = -1;
        boolean inStr = false;
        boolean esc = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inStr) {
                if (esc) {
                    esc = false;
                } else if (c == '\\') {
                    esc = true;
                } else if (c == '"') {
                    inStr = false;
                }
                continue;
            }
            if (c == '"') {
                inStr = true;
            } else if (c == '{') {
                if (depth == 0) {
                    start = i;
                }
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0 && start >= 0) {
                    out.add(text.substring(start, i + 1));
                    start = -1;
                } else if (depth < 0) {
                    depth = 0;
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 分类标题清洗与回退命名（1.0.1）
    //
    // 背景（真实数据 1735 源 / 29763 分类全量复现）：解析器结构上不会产出
    // 空标题，但 3720 个分类（12.5%）都叫兜底名「全部」、31 个源过半分类
    // 同名，弹窗里整列无区分度的行被用户感知为「空白」；另有 JS 源写死的
    // 纯符号分隔行（"------"、url 含 undefined）混在列表里。此处在
    // exploreKinds 唯一出口统一处理：清洗不可见字符 → 丢坏行 →
    // 「全部」按 URL 回退命名/编号 → 同名消歧。
    // ------------------------------------------------------------------

    /** 分类列表出口清洗：丢弃坏行、清洗标题、回退命名、同名消歧。包内可见以便自测。 */
    static List<ExploreKind> cleanKinds(List<ExploreKind> in) {
        List<ExploreKind> out = new ArrayList<>();
        if (in != null) {
            for (ExploreKind k : in) {
                if (k == null) {
                    continue;
                }
                String url = k.url == null ? "" : k.url.trim();
                if (url.isEmpty()) {
                    continue;
                }
                if (url.contains("undefined")) {
                    continue; // JS 产物坏行（书源脚本未定义变量拼出的 URL）
                }
                if (!url.contains("/")) {
                    continue; // 不是 URL：书源文本里的装饰分隔行（如「----分类----」
                    // 「.*.*.*人气.*.*.」）被当成纯 URL 行解析了进来，点开必然无数据
                }
                String title = cleanKindTitle(k.title);
                if (!title.isEmpty() && isSymbolOnly(title)) {
                    continue; // 纯符号分隔行（如 "------"）
                }
                out.add(new ExploreKind(title, url));
            }
        }
        if (out.size() > 1) {
            // 回退命名：空标题必改；「全部」只保留第一条（多为作者写的真·全分类，
            // 如八一中文首行），其余同名「全部」是逐行缺标题兜底出来的，
            // 整列同名无区分度——按 URL 末段回退命名，取不到就编号
            int seq = 0;
            boolean quanbuKept = false;
            for (ExploreKind k : out) {
                if ("全部".equals(k.title) && !quanbuKept) {
                    quanbuKept = true;
                    continue;
                }
                if (k.title.isEmpty() || "全部".equals(k.title)) {
                    String derived = deriveKindName(k.url);
                    k.title = derived != null ? derived : ("分类 " + (++seq));
                }
            }
        } else if (out.size() == 1 && out.get(0).title.isEmpty()) {
            out.get(0).title = "全部";
        }
        // 去完全重复（同名同址）；同名不同址的后续条目加序号消歧
        List<ExploreKind> dedup = new ArrayList<>();
        Set<String> seenPair = new HashSet<>();
        Map<String, Integer> seenTitle = new LinkedHashMap<>();
        for (ExploreKind k : out) {
            if (!seenPair.add(k.title + "\n" + k.url)) {
                continue;
            }
            Integer n = seenTitle.get(k.title);
            if (n == null) {
                seenTitle.put(k.title, 1);
            } else {
                seenTitle.put(k.title, n + 1);
                k.title = k.title + "（" + (n + 1) + "）";
            }
            dedup.add(k);
        }
        return dedup;
    }

    /**
     * 分类标题清洗：剥零宽/格式/控制字符，Unicode 空白（U+00A0、U+3000 等
     * Java trim 处理不了的）统一成普通空格并折叠，含标签时去 HTML。
     */
    static String cleanKindTitle(String title) {
        if (title == null) {
            return "";
        }
        String t = title;
        if (t.contains("<")) {
            t = AnalyzeRule.stripHtml(t);
        }
        StringBuilder sb = new StringBuilder(t.length());
        boolean lastWasSpace = true; // 顺带去首部空格
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '\u200B' || c == '\u200C' || c == '\u200D' || c == '\uFEFF'
                    || c == '\u2060' || c == '\u00AD') {
                continue; // 零宽与格式符：肉眼不可见但会让标题“看起来是空的”
            }
            if (c < 0x20 || c == 0x7F || c == '\u00A0' || c == '\u3000') {
                c = ' ';
            }
            if (c == ' ') {
                if (lastWasSpace) {
                    continue;
                }
                lastWasSpace = true;
            } else {
                lastWasSpace = false;
            }
            sb.append(c);
        }
        int len = sb.length();
        if (len > 0 && sb.charAt(len - 1) == ' ') {
            sb.setLength(len - 1);
        }
        return sb.toString();
    }

    /** 标题是否纯符号（无任何字母/数字）：这类行是分隔符而非分类。 */
    private static boolean isSymbolOnly(String s) {
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            if (Character.isLetterOrDigit(cp)) {
                return false;
            }
            i += Character.charCount(cp);
        }
        return true;
    }

    /** URL 路径通用段（无分类语义），回退命名时跳过。 */
    private static final Set<String> GENERIC_SEGMENTS = new HashSet<>(Arrays.asList(
            "class", "sort", "list", "category", "type", "channel", "index", "page",
            "book", "novel", "show", "more", "fenlei", "html", "htm", "php", "aspx"));

    /**
     * 从分类 URL 回退推导名字：取路径自末尾起第一个有语义的段（跳过
     * {{page}} 模板、扩展名、纯数字段与通用段名）；全是无语义段返回 null，
     * 由调用方编号。拼音段（如 xuanhuan）保留——对中文用户即分类名。
     */
    private static String deriveKindName(String url) {
        String u = url;
        int q = u.indexOf('?');
        if (q >= 0) {
            u = u.substring(0, q);
        }
        int h = u.indexOf('#');
        if (h >= 0) {
            u = u.substring(0, h);
        }
        u = u.replaceAll("\\{\\{[^}]*\\}\\}", "");
        String[] parts = u.split("/");
        for (int i = parts.length - 1; i >= 0; i--) {
            String seg = parts[i].trim();
            if (seg.isEmpty()) {
                continue;
            }
            int dot = seg.lastIndexOf('.');
            if (dot > 0) {
                seg = seg.substring(0, dot);
            }
            seg = cleanKindTitle(seg);
            // 剥掉两端的装饰字符（横线/星点等）：「----排行----」应还原为「排行」
            int a = 0, b = seg.length();
            while (a < b && !Character.isLetterOrDigit(seg.charAt(a))) {
                a++;
            }
            while (b > a && !Character.isLetterOrDigit(seg.charAt(b - 1))) {
                b--;
            }
            seg = seg.substring(a, b);
            if (seg.isEmpty() || isSymbolOnly(seg)) {
                continue;
            }
            if (GENERIC_SEGMENTS.contains(seg.toLowerCase(Locale.ROOT))) {
                continue;
            }
            boolean allDigits = true;
            for (int j = 0; j < seg.length(); j++) {
                if (!Character.isDigit(seg.charAt(j))) {
                    allDigits = false;
                    break;
                }
            }
            if (allDigits) {
                continue;
            }
            return seg.length() > 12 ? seg.substring(0, 12) : seg;
        }
        return null;
    }

    private static ExploreKind kindFromMap(Map<String, Object> m) {
        String url = Json.getString(m, "url", "");
        if (url.trim().isEmpty()) {
            return null;
        }
        String title = Json.getString(m, "title", "");
        if (title.trim().isEmpty()) {
            title = Json.getString(m, "name", "全部");
        }
        return new ExploreKind(title, url);
    }

    /**
     * 发现实际使用的规则组（Legado 行为）：ruleExplore 缺失或其 bookList
     * 为空时回退 ruleSearch——合集里有 exploreUrl 却没 ruleExplore 的源
     * 占三成左右，靠回退才能出数据。包内可见以便自测。
     */
    static Map<String, String> effectiveExploreRule(BookSource src) {
        if (src == null) {
            return null;
        }
        Map<String, String> rule = src.ruleExplore;
        String bookList = rule == null ? null : rule.get("bookList");
        if (bookList == null || bookList.trim().isEmpty()) {
            return src.ruleSearch;
        }
        return rule;
    }

    /**
     * 分类 URL 转绝对地址，但不破坏 Legado 的 URL 附加语法：
     * JS 形态（{@code @js:} / 含 {@code <js>}) 原样交给 buildListRequest 求值；
     * 带 {@code ,{...}} 请求选项后缀时只 resolve 逗号前的 URL 部分再拼回后缀
     * （整串 resolve 会把后缀里的字符卷进路径）。{@code {{page}}} 等占位符
     * 不受 resolve 影响，仍由 buildListRequest 替换。
     */
    static String resolveKindUrl(String baseUrl, String kindUrl) {
        if (kindUrl == null) {
            return "";
        }
        String t = kindUrl.trim();
        if (t.isEmpty()) {
            return "";
        }
        String lower = t.toLowerCase(Locale.ROOT);
        if (lower.startsWith("@js:") || lower.contains("<js>")) {
            return t;
        }
        int optIdx = t.indexOf(",{");
        if (optIdx > 0 && t.endsWith("}")) {
            return resolve(baseUrl, t.substring(0, optIdx)) + t.substring(optIdx);
        }
        return resolve(baseUrl, t);
    }

    /**
     * 拉取某发现分类的第 page 页（从 1 起），按发现规则解析（字段与 ruleSearch
     * 同名：bookList/name/author/intro/coverUrl/bookUrl/lastChapter/kind；
     * 规则组选择见 {@link #effectiveExploreRule}），
     * 规则管线与搜索完全一致（含 JS/XPath/JSONPath/@put/@get）。
     * 返回空列表表示无更多数据（分页到底）或规则缺失。
     *
     * @throws Exception 请求失败时抛出，消息带书源名
     */
    public static List<SearchBook> explore(BookSource src, ExploreKind kind, int page)
            throws Exception {
        try {
            Map<String, String> rule = effectiveExploreRule(src);
            String bookListRule = rule == null ? null : rule.get("bookList");
            List<SearchBook> out = new ArrayList<>();
            if (kind == null || kind.url == null || kind.url.trim().isEmpty()
                    || bookListRule == null || bookListRule.trim().isEmpty()) {
                return out;
            }
            RuleContext ctx = new RuleContext(src);
            // v1.5.1：与搜索同口径设 JS 累计预算（此前发现链路未设，
            // 几十条结果的字段级 @js 可逐条重置单次超时连跑数分钟）
            ctx.jsBudgetEndMs = System.currentTimeMillis() + LIST_JS_BUDGET_MS;
            ctx.page = Math.max(1, page);
            ctx.baseUrl = src.bookSourceUrl == null ? "" : src.bookSourceUrl;
            String template = resolveKindUrl(ctx.baseUrl, kind.url);
            RequestSpec spec = buildListRequest(ctx, src, template, "", ctx.page);
            Http.Response resp = doRequest(spec);
            if (looksLikeLoginBlock(resp, spec.url)
                    || (resp.code == 403 && LoginUrlResolver.hasLogin(src))) {
                throw new LoginRequiredException(src, "发现页", resp.code);
            }
            if (resp.code >= 400) {
                throw new IOException("书源[" + srcName(src) + "]发现页请求失败：HTTP "
                        + resp.code);
            }
            String body = resp.body == null ? "" : resp.body;
            String baseUrl = resp.finalUrl != null && !resp.finalUrl.isEmpty()
                    ? resp.finalUrl : spec.url;
            ctx.baseUrl = baseUrl;
            Object root = prepareRoot(body, baseUrl, bookListRule);
            if (root == null) {
                // v2.3.15（A1）：同 search，JSON 规则解析不出根节点判
                // 数据异常抛出，不无声返回空（分类真没有条目时根节点
                // 仍在、条目为 0，那条路径不受影响）。
                throw invalidData("书源[" + srcName(src) + "]发现数据异常："
                        + "接口返回内容无法按 JSON 解析（可能被拦截或接口已变更）");
            }
            int rawCount = 0;
            int droppedCount = 0;
            for (Object item : AnalyzeRule.getElements(ctx, root, bookListRule)) {
                rawCount++;
                Map<String, Object> varsBefore = new LinkedHashMap<>(ctx.vars);
                SearchBook book = new SearchBook();
                book.name = AnalyzeRule.getString(ctx, item, rule.get("name"));
                book.author = AnalyzeRule.getString(ctx, item, rule.get("author"));
                book.intro = AnalyzeRule.getString(ctx, item, rule.get("intro"));
                book.coverUrl = resolve(baseUrl, AnalyzeRule.getString(ctx, item, rule.get("coverUrl")));
                book.bookUrl = resolve(baseUrl, AnalyzeRule.getString(ctx, item, rule.get("bookUrl")));
                book.lastChapter = AnalyzeRule.getString(ctx, item, rule.get("lastChapter"));
                book.kind = AnalyzeRule.getString(ctx, item, rule.get("kind"));
                book.sourceUrl = src.bookSourceUrl;
                book.sourceName = src.bookSourceName;
                book.sourceType = src.bookSourceType;
                cleanDisplayFields(book);
                if (book.name.isEmpty() || book.bookUrl.isEmpty()) {
                    droppedCount++;
                    continue;
                }
                captureItemVars(src, book, varsBefore, ctx);
                out.add(book);
                if (out.size() >= MAX_EXPLORE_RESULTS_PER_SOURCE) break;
            }
            if (rawCount > 0 && out.isEmpty()) {
                throw invalidData("书源[" + srcName(src) + "]发现数据异常："
                        + "共解析到 " + rawCount + " 条结果，但全部缺少书名或链接"
                        + "（规则可能已过时）");
            }
            if (droppedCount > 0) {
                log("explore 丢弃缺书名/链接条目 " + droppedCount + "/" + rawCount
                        + ": " + srcName(src));
            }
            return out;
        } catch (SourceDataException e) {
            throw e;
        } catch (Exception e) {
            e.printStackTrace();
            throw new Exception("书源[" + srcName(src) + "]发现加载失败: " + FriendlyError.of(e), e);
        }
    }

    // ------------------------------------------------------------------
    // 详情
    // ------------------------------------------------------------------

    /** 抓取详情页，ruleBookInfo 为空时用搜索结果字段兜底。 */
    public static BookDetail fetchDetail(BookSource src, SearchBook book) throws Exception {
        try {
            BookDetail r = fetchDetailInternal(src, book);
            notifyFetch(src, SourceStats.Ring.DETAIL, true, null);
            return r;
        } catch (Exception e) {
            notifyFetch(src, SourceStats.Ring.DETAIL, false, e);
            throw e;
        }
    }

    private static BookDetail fetchDetailInternal(BookSource src, SearchBook book)
            throws Exception {
        if (book == null) {
            throw new Exception("书籍为空，无法抓取详情");
        }
        BookDetail detail = new BookDetail();
        detail.name = safe(book.name);
        detail.author = safe(book.author);
        detail.intro = safe(book.intro);
        detail.coverUrl = safe(book.coverUrl);
        detail.bookUrl = safe(book.bookUrl);
        detail.lastChapter = safe(book.lastChapter);
        detail.kind = safe(book.kind);
        detail.sourceUrl = src != null ? src.bookSourceUrl : safe(book.sourceUrl);
        detail.sourceName = src != null ? src.bookSourceName : safe(book.sourceName);
        detail.tocUrl = !safe(book.tocUrl).isEmpty() ? book.tocUrl : detail.bookUrl;

        if (src == null || src.ruleBookInfo == null || src.ruleBookInfo.isEmpty()) {
            // 无详情规则时用搜索结果字段兜底，简介仍过一遍书源净化
            if (src != null && src.ruleContent != null && !detail.intro.isEmpty()) {
                String rr = src.ruleContent.get("replaceRegex");
                if (rr != null && !rr.isEmpty()) {
                    detail.intro = applySourceReplace(detail.intro, rr);
                }
            }
            cleanDisplayFields(detail);
            return detail;
        }
        try {
            RuleContext ctx = bookContext(src, detail.name, detail.author, detail.bookUrl,
                    detail.tocUrl, detail.kind, detail.intro, detail.coverUrl,
                    detail.lastChapter);
            // v2.3.11：详情阶段先载入跨阶段状态（搜索阶段写入的优先
            // 用书条目自带的 ruleVars，更新鲜），字段规则里的
            // java.get/@get 才有值可读
            String detailStateKey = SourceRuleState.key(src, detail.bookUrl);
            SourceRuleState.loadInto(detailStateKey, ctx);
            if (book.ruleVars != null) {
                ctx.vars.putAll(book.ruleVars);
            }
            Http.Response resp = fetchPage(src, detail.bookUrl, "详情页");
            String body = resp.body == null ? "" : resp.body;
            String baseUrl = resp.finalUrl != null && !resp.finalUrl.isEmpty()
                    ? resp.finalUrl : detail.bookUrl;
            ctx.baseUrl = baseUrl;
            Map<String, String> rule = src.ruleBookInfo;
            // 以任一主要字段规则判断 JSON / HTML 路径
            String probe = firstNonEmpty(rule.get("name"), rule.get("tocUrl"), rule.get("intro"));
            Object root = prepareRoot(body, baseUrl, probe);
            if (root == null) {
                // 详情页解析不出根节点（被拦截/页面结构变化）：返回搜索字段兜底，
                // 但留一条日志便于排查，不再无声假成功
                log("fetchDetail 解析失败（返回搜索字段兜底）: " + srcName(src)
                        + " url=" + detail.bookUrl);
                return detail;
            }
            String v;
            String initRule = rule.get("init");
            v = AnalyzeRule.getString(ctx, root, initRule);
            // init 通常只做 java.put；返回值本身不参与详情展示。
            SourceRuleState.saveFrom(SourceRuleState.key(src, detail.bookUrl), ctx.vars);
            // v2.3.11：Legado 语义——init 返回非空字符串时，它就是
            // 后续字段规则的新根（全免漫画 init 做 AES 解密、返回明文
            // JSON，name/cover/@put 全在新根里；旧根只有密文，字段
            // 恒空、cid 也 put 不出来）。init 只 put 不返回的源返回
            // 空串，根不变。
            if (!v.isEmpty()) {
                Object initRoot = prepareRoot(v, baseUrl, probe);
                if (initRoot != null) {
                    root = initRoot;
                }
            } else if (initRule != null && !initRule.trim().isEmpty()) {
                // v2.3.11（MangaDex 收尾）：init 也可能直接给出对象节点
                // （MangaDex init=$.data，指向 manga 对象本身）——这类
                // 结果经 getString 取字符串恒为空（对象不转字符串），
                // 上面的字符串换根永远触发不了，{$.id} 等字段便在旧根
                // 上求值为空（tocUrl 拼出 manga//feed 双斜杠）。按
                // Legado 的 getElement 口径补一刀：字符串为空时取元素，
                // 恰为单个 Map/List 节点则以它为新根。
                List<Object> initEls = AnalyzeRule.getElements(ctx, root, initRule);
                if (initEls.size() == 1
                        && (initEls.get(0) instanceof Map || initEls.get(0) instanceof List)) {
                    root = initEls.get(0);
                }
            }
            v = AnalyzeRule.getString(ctx, root, rule.get("name"));
            if (!v.isEmpty()) detail.name = v;
            v = AnalyzeRule.getString(ctx, root, rule.get("author"));
            if (!v.isEmpty()) detail.author = v;
            v = AnalyzeRule.getString(ctx, root, rule.get("intro"));
            if (!v.isEmpty()) detail.intro = v;
            v = AnalyzeRule.getString(ctx, root, rule.get("coverUrl"));
            if (!v.isEmpty()) detail.coverUrl = resolve(baseUrl, v);
            v = AnalyzeRule.getString(ctx, root, rule.get("lastChapter"));
            if (!v.isEmpty()) detail.lastChapter = v;
            v = AnalyzeRule.getString(ctx, root, rule.get("kind"));
            if (!v.isEmpty()) detail.kind = v;
            v = AnalyzeRule.getString(ctx, root, rule.get("tocUrl"));
            detail.tocUrl = v.isEmpty() ? detail.bookUrl : resolve(baseUrl, v);
            // v2.3.11：全部字段求值完再保存一次跨阶段状态——init 之后
            // 的保存（上方）只覆盖 init 的 put；漫客栈 sign/uid 是在
            // tocUrl 的 @js 里 put 的、武芊 comic_id 是 name 的 @put，
            // 都发生在这之后，此前恒存不下来，目录阶段读回为空。
            SourceRuleState.saveFrom(detailStateKey, ctx.vars);
            // 书源净化同样作用于简介（ruleContent.replaceRegex）
            String replaceRegex = src.ruleContent == null
                    ? null : src.ruleContent.get("replaceRegex");
            if (replaceRegex != null && !replaceRegex.isEmpty() && !detail.intro.isEmpty()) {
                detail.intro = applySourceReplace(detail.intro, replaceRegex);
            }
            // 展示字段统一去 HTML（intro 规则常用 @html，会带标签原文）
            cleanDisplayFields(detail);
            // v2.3.15（A1）：详情环的底线校验——规则求值与搜索兜底
            // 两路都给不出书名时，这本书在后续环节根本无法成立，
            // 判数据异常而不是把空壳详情当成功返回。注意根节点解析
            // 失败时的「搜索字段兜底」保留（见上方 root==null 分支）：
            // 那是 Legado 源常见的无详情规则形态，兜底字段本身就是
            // 真实数据，不属于假成功；只有兜底也空才在这里拦下。
            if (detail.name.isEmpty()) {
                throw invalidData("书源[" + srcName(src) + "]详情数据异常："
                        + "详情页与搜索结果都未能给出书名（规则可能已过时）");
            }
            return detail;
        } catch (SourceDataException e) {
            throw e;
        } catch (Exception e) {
            e.printStackTrace();
            throw new Exception("书源[" + srcName(src) + "]详情抓取失败: " + FriendlyError.of(e), e);
        }
    }

    // ------------------------------------------------------------------
    // 目录
    // ------------------------------------------------------------------

    /**
     * 给阅读器/下载用的 tocUrl 复核：存量 tocUrl 为空、或与 bookUrl 相同
     * （即书架里存的其实是详情页地址），且书源在 ruleBookInfo 里声明了
     * tocUrl 规则时，重新抓详情推导真实 tocUrl。吉站漫画这类「tocUrl 藏在
     * 详情页 JS 里」的源，一旦入架时推导没跑成（旧版本引擎 bug 等），
     * 存量值永远等于详情页地址，阅读器拿详情页当目录页解析必然为空，
     * 且不会自愈——详情页本身（BookDetailActivity）每次都会重新推导，
     * 阅读器/下载此前却直用存量值。推导失败回退原值，不让复核成为新故障点。
     */
    public static String resolveTocUrl(BookSource src, SearchBook book, String storedTocUrl) {
        if (!needsTocDerive(src, book == null ? null : book.bookUrl, storedTocUrl)) {
            return storedTocUrl;
        }
        try {
            BookDetail d = fetchDetail(src, book);
            if (d != null && d.tocUrl != null && !d.tocUrl.trim().isEmpty()) {
                return d.tocUrl;
            }
        } catch (Exception ignored) {
            // 推导失败回退存量值
        }
        return storedTocUrl;
    }

    /** 纯判定：当前存量 tocUrl 是否需要重新推导（见 {@link #resolveTocUrl}）。 */
    static boolean needsTocDerive(BookSource src, String bookUrl, String storedTocUrl) {
        if (src == null || src.ruleBookInfo == null) {
            return false;
        }
        String rule = src.ruleBookInfo.get("tocUrl");
        if (rule == null || rule.trim().isEmpty()) {
            return false;
        }
        String toc = storedTocUrl == null ? "" : storedTocUrl.trim();
        if (toc.isEmpty()) {
            return true;
        }
        String bu = bookUrl == null ? "" : bookUrl.trim();
        return !bu.isEmpty() && toc.equals(bu);
    }

    /**
     * 抓取目录。chapterList 以 '-' 开头表示倒序（最后整体 reverse），
     * '+' 开头去掉即可。nextTocUrl 非空时循环抓取合并，最多 20 页。
     */
    public static List<TocItem> fetchToc(BookSource src, String tocUrl) throws Exception {
        return fetchToc(src, "", tocUrl);
    }

    /**
     * 带书籍身份的目录抓取：加载详情阶段 init 写入的跨阶段变量。
     */
    public static List<TocItem> fetchToc(BookSource src, String bookUrl, String tocUrl)
            throws Exception {
        try {
            List<TocItem> r = fetchTocInternal(src, bookUrl, tocUrl);
            notifyFetch(src, SourceStats.Ring.TOC, true, null);
            return r;
        } catch (Exception e) {
            notifyFetch(src, SourceStats.Ring.TOC, false, e);
            throw e;
        }
    }

    private static List<TocItem> fetchTocInternal(BookSource src, String bookUrl,
                                                  String tocUrl) throws Exception {
        if (src == null) {
            throw new Exception("书源为空，无法抓取目录");
        }
        Map<String, String> rule = src.ruleToc;
        String listRule = rule == null ? null : rule.get("chapterList");
        if (listRule == null || listRule.trim().isEmpty()) {
            throw new Exception("书源[" + srcName(src) + "]缺少目录列表规则 chapterList");
        }
        boolean reversed = false;
        String trimmed = listRule.trim();
        if (trimmed.startsWith("-")) {
            reversed = true;
            listRule = trimmed.substring(1).trim();
        } else if (trimmed.startsWith("+")) {
            listRule = trimmed.substring(1).trim();
        }
        String nameRule = rule.get("chapterName");
        String urlRule = rule.get("chapterUrl");
        String nextRule = rule.get("nextTocUrl");

        List<TocItem> out = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        String current = tocUrl;
        int pages = 0;
        // v2.2.5 取证：记住最后一次目录页响应，目录为空时把响应摘要拼进
        // 异常信息——真机截图即可看出手机实际收到的是空壳页/拦截页/正常页
        //（酸奶漫画类「目录为空」在云端复现不了，只能靠现场证据定性）。
        Http.Response lastResp = null;
        // v2.2.9 取证补盲：WebView 直抓/兜底的结局摘要（成功时含最终
        // 地址/渲染字节数/章节标记/开头；失败时是失败类别短码）。目录
        // 最终为空时拼到异常尾部——v2.2.8 兜底失败抛原异常，真机截图
        // 分不清「没触发/超时/拿到空页」，本版起一图定性。
        String wvNote = null;
        RuleContext ctx = new RuleContext(src);
        String stateKey = SourceRuleState.key(src, bookUrl);
        if (!bookUrl.isEmpty() && !SourceRuleState.has(stateKey)
                && src.ruleBookInfo != null
                && !safe(src.ruleBookInfo.get("init")).isEmpty()) {
            SearchBook seed = new SearchBook();
            seed.bookUrl = bookUrl;
            seed.sourceUrl = src.bookSourceUrl;
            try {
                fetchDetail(src, seed);
            } catch (Exception ignored) {
                // 重建失败不阻断目录；随后仍按无跨阶段变量继续。
            }
        }
        SourceRuleState.loadInto(stateKey, ctx);
        // v2.0.1：与 search/explore 同口径设 JS 累计预算——目录上下文跨
        // 最多 20 页分页复用、每章字段又各带单次 10 秒预算，原先不设总预算
        // 时恶意/慢源能把一条目录链拖到分钟级
        ctx.jsBudgetEndMs = System.currentTimeMillis() + LIST_JS_BUDGET_MS;
        ctx.bookUrl = tocUrl == null ? "" : tocUrl;
        ctx.tocUrl = ctx.bookUrl;
        try {
            while (current != null && !current.isEmpty() && pages < MAX_TOC_PAGES) {
                if (!visited.add(current)) {
                    break; // 已访问过，防死循环
                }
                pages++;
                boolean firstPage = pages == 1;
                // v2.2.8：第一页的 URL 选项决定是否走 WebView（见下）
                CharsetDecider.UrlOptions pageOpt = firstPage
                        ? CharsetDecider.parseUrlOptions(current) : null;
                String body;
                String baseUrl;
                boolean viaWebView = false;
                if (firstPage && pageOpt.webView) {
                    // 选项声明 {"webView":true}：第一页直接用 WebView 抓取；
                    // WebView 失败则回落普通抓取，不让兜底通道成为新的故障点
                    WebViewFetcher.Outcome wvo = tryWebViewFetch(src, pageOpt);
                    wvNote = summarizeWebViewOutcome(wvo, WV_HEAD_CHARS);
                    WebViewFetcher.Result wv = wvo == null ? null : wvo.result;
                    if (wv != null) {
                        viaWebView = true;
                        body = wv.html;
                        baseUrl = wv.finalUrl != null && !wv.finalUrl.isEmpty()
                                ? wv.finalUrl : pageOpt.url;
                        // WebView 抓取耗时可能吃掉大半 JS 预算，重解析前续满
                        ctx.jsBudgetEndMs = System.currentTimeMillis() + LIST_JS_BUDGET_MS;
                    } else {
                        Http.Response resp = fetchPage(src, current, "目录页");
                        lastResp = resp;
                        body = resp.body == null ? "" : resp.body;
                        baseUrl = resp.finalUrl != null && !resp.finalUrl.isEmpty()
                                ? resp.finalUrl : current;
                    }
                } else {
                    Http.Response resp = fetchPage(src, current, "目录页");
                    lastResp = resp;
                    body = resp.body == null ? "" : resp.body;
                    baseUrl = resp.finalUrl != null && !resp.finalUrl.isEmpty()
                            ? resp.finalUrl : current;
                }
                ctx.baseUrl = baseUrl;
                Object root = prepareRoot(body, baseUrl, listRule);
                if (root == null) {
                    // v2.0.1：留痕——原先无声 break，分页中途解析失败时
                    // 半截目录会被当成完整目录返回，缺章无从排查
                    log("fetchToc 分页解析失败（已取 " + out.size() + " 章）: "
                            + srcName(src) + " url=" + current);
                    break;
                }
                int sizeBefore = out.size();
                TocStats pageStats = new TocStats();
                String next = parseTocPage(ctx, root, baseUrl, listRule,
                        nameRule, urlRule, nextRule, out, pageStats);
                if (shouldTryWebViewFallback(firstPage, viaWebView, sizeBefore, out.size())) {
                    // v2.2.8 WebView 兜底：第一页普通抓取解析出 0 章（dm5 系
                    // 真机只回约 30KB 变体空壳页、桌面 UA 亦无效）时，用设备
                    // 真 Chromium 内核重抓同一 URL 再跑原解析。成功则以其
                    // 结果（及分页游标）为准；失败/超时/仍为空则什么都不改：
                    // 继续原分页流程，最终仍为空时抛的还是原「目录为空」
                    // 异常（含 lastResp 的 v2.2.5 取证摘要，不被兜底改写）。
                    WebViewFetcher.Outcome wvo = tryWebViewFetch(src, pageOpt);
                    wvNote = summarizeWebViewOutcome(wvo, WV_HEAD_CHARS);
                    WebViewFetcher.Result wv = wvo == null ? null : wvo.result;
                    if (wv != null) {
                        String wvBase = wv.finalUrl != null && !wv.finalUrl.isEmpty()
                                ? wv.finalUrl : pageOpt.url;
                        ctx.jsBudgetEndMs = System.currentTimeMillis() + LIST_JS_BUDGET_MS;
                        Object wvRoot = prepareRoot(wv.html, wvBase, listRule);
                        if (wvRoot != null) {
                            List<TocItem> wvItems = new ArrayList<>();
                            String wvNext = parseTocPage(ctx, wvRoot, wvBase, listRule,
                                    nameRule, urlRule, nextRule, wvItems, new TocStats());
                            if (!wvItems.isEmpty()) {
                                log("fetchToc WebView 兜底成功（" + wvItems.size()
                                        + " 章）: " + srcName(src) + " url=" + current);
                                out.addAll(wvItems);
                                ctx.baseUrl = wvBase;
                                next = wvNext;
                            }
                        }
                    }
                }
                // v2.3.15（A1）：整页条目全无效判失败——漫客栈 sign 链
                // 断裂时旧行为产出 28 条空名、参数全空的章节还报成功，
                // 坏数据一路入库到真机点开才爆。第一页全无效（含
                // WebView 兜底后仍全无效）直接判数据异常；后续分页
                // 整页无效只留痕继续（已取到的真实章节不陪葬）。
                if (pageStats.raw > 0 && out.size() == sizeBefore) {
                    if (firstPage) {
                        throw invalidData("书源[" + srcName(src) + "]目录数据异常："
                                + "共解析到 " + pageStats.raw + " 条章节，但全部缺少"
                                + "章节名或有效链接（缺名 " + pageStats.droppedNoTitle
                                + " 条、缺链接 " + pageStats.droppedBadUrl
                                + " 条；sign 等参数获取失败或规则已过时）");
                    }
                    log("fetchToc 分页整页条目无效（raw=" + pageStats.raw
                            + "，已取 " + out.size() + " 章，继续翻页）: "
                            + srcName(src) + " url=" + current);
                } else if (pageStats.droppedNoTitle + pageStats.droppedBadUrl > 0) {
                    log("fetchToc 丢弃无效章节 " + (pageStats.droppedNoTitle
                            + pageStats.droppedBadUrl) + "/" + pageStats.raw
                            + "（缺名 " + pageStats.droppedNoTitle + "、缺链接 "
                            + pageStats.droppedBadUrl + "）: " + srcName(src));
                }
                if (out.size() >= MAX_TOC_ITEMS) {
                    log("fetchToc 章节数达上限截断: " + srcName(src));
                    break;
                }
                current = next;
            }
        } catch (SourceDataException e) {
            throw e;
        } catch (IOException e) {
            e.printStackTrace();
            throw new Exception("书源[" + srcName(src) + "]目录抓取失败: " + FriendlyError.of(e), e);
        } catch (Exception e) {
            // 解析期的 RuntimeException 也统一包装成带书源名的失败，避免裸异常穿透调用方
            e.printStackTrace();
            throw new Exception("书源[" + srcName(src) + "]目录解析失败: " + FriendlyError.of(e), e);
        } finally {
            SourceRuleState.saveFrom(stateKey, ctx.vars);
        }
        if (reversed) {
            List<TocItem> rev = new ArrayList<>(out.size());
            for (int i = out.size() - 1; i >= 0; i--) {
                rev.add(out.get(i));
            }
            out = rev;
        }
        if (out.isEmpty()) {
            // v2.3.15（A3）：目录为空归 EMPTY 型（源站没数据），取证
            // 全文不变，与「请求没通」的网络口径明确分开。
            throw emptyData(buildEmptyTocMessage(
                    srcName(src), tocUrl, lastResp, wvNote));
        }
        return out;
    }

    /** WebView 取证段里渲染 HTML 的开头摘录长度（字）。 */
    private static final int WV_HEAD_CHARS = 80;
    /** 「目录为空」异常总长上限：须小于 FriendlyError 的 400 字透传上限。 */
    static final int EMPTY_TOC_MSG_MAX = 390;

    /**
     * WebView 结局取证段（v2.2.9，纯函数 JVM 可测）：outcome 为 null
     * （兜底根本没跑）记「未触发」；失败记类别短码；成功记最终地址、
     * 渲染字节数、是否含章节容器标记与开头摘录。
     */
    static String summarizeWebViewOutcome(WebViewFetcher.Outcome outcome, int headChars) {
        if (outcome == null) {
            return "｜WV:未触发";
        }
        if (outcome.result == null) {
            return "｜WV:" + (outcome.failure == null ? "null" : outcome.failure);
        }
        String html = outcome.result.html == null ? "" : outcome.result.html;
        int bytes = html.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        String head = html.length() > headChars ? html.substring(0, headChars) : html;
        head = head.replace('\r', ' ').replace('\n', ' ');
        String finalUrl = outcome.result.finalUrl == null ? "" : outcome.result.finalUrl;
        return "｜WV:最终地址 " + finalUrl + "，渲染 " + bytes + " 字节，含章节标记 "
                + (WebViewFetcher.containsTocMarker(html) ? "是" : "否")
                + "，开头: " + head;
    }

    /**
     * 「目录为空」异常全文拼装（v2.2.9，纯函数 JVM 可测）：书源名 +
     * tocUrl + 普通抓取响应摘要 + WebView 取证段，总长压到
     * {@link #EMPTY_TOC_MSG_MAX} 以内——超过 FriendlyError 的 400 字
     * 透传上限整句会被吞成「操作失败」；压缩顺序是先缩普通摘要的
     * 开头摘录、再缩 WV 段摘录，最后才硬截断。
     */
    static String buildEmptyTocMessage(String srcName, String tocUrl,
                                       Http.Response resp, String wvNote) {
        String prefix = "书源[" + srcName + "]目录为空: " + tocUrl;
        String wv = wvNote == null ? "｜WV:未触发" : wvNote;
        String msg = prefix + summarizeTocResponse(resp) + wv;
        if (msg.length() <= EMPTY_TOC_MSG_MAX) {
            return msg;
        }
        msg = prefix + summarizeTocResponse(resp, 60) + wv;
        if (msg.length() <= EMPTY_TOC_MSG_MAX) {
            return msg;
        }
        // 再压：tocUrl 的 Legado 选项 JSON 是全文最长块（dm5 桌面 UA
        // 选项头 alone 约 160 字），截成「地址,{…}」保地址本体可辨认
        if (tocUrl != null) {
            int optIdx = tocUrl.indexOf(",{");
            if (optIdx > 0) {
                prefix = "书源[" + srcName + "]目录为空: "
                        + tocUrl.substring(0, optIdx + 2) + "…}";
                msg = prefix + summarizeTocResponse(resp, 60) + wv;
                if (msg.length() <= EMPTY_TOC_MSG_MAX) {
                    return msg;
                }
            }
        }
        // WV 段的开头摘录再缩：按「，开头: 」切开只保留前 30 字
        int headIdx = wv.lastIndexOf("开头: ");
        if (headIdx >= 0 && wv.length() > headIdx + 34) {
            wv = wv.substring(0, headIdx + 34) + "…";
            msg = prefix + summarizeTocResponse(resp, 60) + wv;
        }
        if (msg.length() <= EMPTY_TOC_MSG_MAX) {
            return msg;
        }
        return msg.substring(0, EMPTY_TOC_MSG_MAX - 1) + "…";
    }

    /**
     * 目录单页解析统计（v2.3.15，A1）：区分「本页根本没条目」（源站
     * 没数据）与「有条目但全部无效」（数据异常）。stats 由调用方传入
     * 累计，parseTocPage 只记账不判罚，判罚口径在 fetchToc。
     */
    static final class TocStats {
        int raw;
        int droppedBadUrl;
        int droppedNoTitle;
    }

    /**
     * 解析一页目录（v2.2.8 从 fetchToc 循环体抽出，普通抓取与 WebView
     * 兜底共用同一解析逻辑）：按 listRule 取条目、拼章节名/址追加到 out，
     * 返回按 nextTocUrl 规则解出的下一页地址（无规则/无结果时返回 ""）。
     *
     * <p>v2.3.15（A1）：条目除链接可导航外，chapterName 规则非空时
     * 章节名为空也判无效丢弃——空名章节在 UI 里是点不开的空白行，
     * 漫客栈 sign 失败时 28 条全空名正是这样混进目录的。nameRule
     * 本身为空（源未声明章节名规则）时不查名，避免误伤。</p>
     */
    private static String parseTocPage(RuleContext ctx, Object root, String baseUrl,
                                       String listRule, String nameRule, String urlRule,
                                       String nextRule, List<TocItem> out, TocStats stats) {
        boolean checkTitle = nameRule != null && !nameRule.trim().isEmpty();
        for (Object item : AnalyzeRule.getElements(ctx, root, listRule)) {
            if (stats != null) {
                stats.raw++;
            }
            String title = AnalyzeRule.getString(ctx, item, nameRule);
            String url = resolve(baseUrl, AnalyzeRule.getString(ctx, item, urlRule));
            if (url.isEmpty() || !isNavigableChapterUrl(url)) {
                if (stats != null) {
                    stats.droppedBadUrl++;
                }
                continue;
            }
            if (checkTitle && title.trim().isEmpty()) {
                if (stats != null) {
                    stats.droppedNoTitle++;
                }
                continue;
            }
            out.add(new TocItem(title, url));
        }
        String next = "";
        if (nextRule != null && !nextRule.trim().isEmpty()) {
            next = resolve(baseUrl, AnalyzeRule.getString(ctx, root, nextRule));
        }
        return next;
    }

    /** 旧签名兼容（不带统计）：仅供既有反射调用方，行为与带统计版一致。 */
    private static String parseTocPage(RuleContext ctx, Object root, String baseUrl,
                                       String listRule, String nameRule, String urlRule,
                                       String nextRule, List<TocItem> out) {
        return parseTocPage(ctx, root, baseUrl, listRule, nameRule, urlRule,
                nextRule, out, new TocStats());
    }

    /**
     * WebView 兜底触发判定（v2.2.8，纯函数 JVM 可测）：只兜底第一页、
     * 只兜底「普通抓取解析出 0 章」这一种情况；已由 WebView 直抓的页
     * （webView 选项）不再重复兜底。分页/非空/其余链路零触发。
     */
    static boolean shouldTryWebViewFallback(boolean firstPage, boolean viaWebView,
                                            int sizeBefore, int sizeAfter) {
        return firstPage && !viaWebView && sizeBefore == sizeAfter;
    }

    /** 漫画正文页是否应走 WebView 渲染：章节 URL 选项声明 webView 时为真（v2.3.11）。 */
    static boolean shouldFetchComicViaWebView(CharsetDecider.UrlOptions opt) {
        return opt != null && opt.webView;
    }

    /** WebView 抓取用的请求头：源 header 与 URL 选项 header 合并（与 fetchPage 同口径）。 */
    static Map<String, String> tocWebViewHeaders(BookSource src,
                                                 CharsetDecider.UrlOptions opt) {
        Map<String, String> headers = parseHeader(src == null ? null : src.header);
        if (opt != null) {
            headers.putAll(opt.headers);
        }
        return headers;
    }

    /**
     * 尝试 WebView 兜底抓取（v2.2.8；v2.2.9 改带回 Outcome）：任何
     * 失败（含 JVM/桩环境下的 Android 运行时缺失）都收敛为带失败
     * 类别的 Outcome，绝不让兜底通道的异常改写调用方原有的结果与
     * 异常路径；opt 无效时返回 null（由取证拼装记为「未触发」）。
     */
    private static WebViewFetcher.Outcome tryWebViewFetch(
            BookSource src, CharsetDecider.UrlOptions opt) {
        if (opt == null || opt.url == null || opt.url.isEmpty()) {
            return null;
        }
        try {
            // v2.3.15（A5）：带上书源键，WebView 通道与主通道共享
            // SourceCookies（加载前种入、成功后收回）
            return WebViewFetcher.fetchOutcome(opt.url, tocWebViewHeaders(src, opt),
                    WebViewFetcher.DEFAULT_TIMEOUT_MS,
                    src == null ? null : src.bookSourceUrl);
        } catch (Throwable t) {
            log("fetchToc WebView 兜底异常（已回退原流程）: " + t);
            return new WebViewFetcher.Outcome(null,
                    "error:" + t.getClass().getSimpleName());
        }
    }

    /**
     * 目录为空时的响应取证摘要（v2.2.5）：状态码、重定向后的最终地址、
     * 响应体字节数（UTF-8 计）与开头 200 字（换行折为空格）。resp 为 null
     * （一次请求都没发出去）时返回固定占位文案，不抛异常。
     */
    static String summarizeTocResponse(Http.Response resp) {
        return summarizeTocResponse(resp, 200);
    }

    /** 同上，开头摘录长度可调（v2.2.9：拼 WV 取证段时压缩总长用）。 */
    static String summarizeTocResponse(Http.Response resp, int headChars) {
        if (resp == null) {
            return "（无响应记录）";
        }
        String body = resp.body == null ? "" : resp.body;
        int bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        String head = body.length() > headChars ? body.substring(0, headChars) : body;
        head = head.replace('\r', ' ').replace('\n', ' ');
        String finalUrl = resp.finalUrl == null ? "" : resp.finalUrl;
        return "（HTTP " + resp.code + "，最终地址: " + finalUrl
                + "，响应 " + bytes + " 字节，开头: " + head + "）";
    }

    /**
     * 章节链接是否可导航：少数站点（如速读谷）对个别章节用
     * {@code href="javascript:void(0);"} + data-enc 做 JS 保护，这类伪链接
     * 没有配套 JS 规则时根本解不出真实地址，收进目录只会让用户点开必失败，
     * 故在目录层跳过。http/https 及相对路径解析后的链接均可导航。
     */
    static boolean isNavigableChapterUrl(String url) {
        if (url == null) {
            return false;
        }
        String u = url.trim().toLowerCase(java.util.Locale.ROOT);
        return !u.startsWith("javascript:") && !u.startsWith("data:")
                && !u.equals("#") && !u.isEmpty();
    }

    // ------------------------------------------------------------------
    // 正文
    // ------------------------------------------------------------------

    /**
     * 抓取章节正文并转纯文本。nextContentUrl 非空时循环拼接，最多 10 页，
     * 分页之间以换行连接。正文为空抛异常。
     */
    public static String fetchContent(BookSource src, String chapterUrl) throws Exception {
        return fetchContent(src, "", chapterUrl);
    }

    public static String fetchContent(BookSource src, String bookUrl, String chapterUrl)
            throws Exception {
        try {
            String r = fetchContentInternal(src, bookUrl, chapterUrl);
            notifyFetch(src, SourceStats.Ring.CONTENT, true, null);
            return r;
        } catch (Exception e) {
            notifyFetch(src, SourceStats.Ring.CONTENT, false, e);
            throw e;
        }
    }

    private static String fetchContentInternal(BookSource src, String bookUrl,
                                               String chapterUrl) throws Exception {
        if (src == null) {
            throw new Exception("书源为空，无法抓取正文");
        }
        Map<String, String> rule = src.ruleContent;
        String contentRule = rule == null ? null : rule.get("content");
        if (contentRule == null || contentRule.trim().isEmpty()) {
            throw new Exception("书源[" + srcName(src) + "]缺少正文规则 content");
        }
        String nextRule = rule.get("nextContentUrl");
        StringBuilder all = new StringBuilder();
        Set<String> visited = new HashSet<>();
        String current = chapterUrl;
        int pages = 0;
        RuleContext ctx = new RuleContext(src);
        String stateKey = SourceRuleState.key(src, bookUrl);
        SourceRuleState.loadInto(stateKey, ctx);
        // v2.0.1：同 fetchToc，正文链也设 JS 累计预算（分页拼接多页复用）
        ctx.jsBudgetEndMs = System.currentTimeMillis() + LIST_JS_BUDGET_MS;
        ctx.chapterUrl = chapterUrl == null ? "" : chapterUrl;
        ctx.bookUrl = bookUrl == null ? "" : bookUrl;
        try {
            while (current != null && !current.isEmpty() && pages < MAX_CONTENT_PAGES) {
                if (!visited.add(current)) {
                    break;
                }
                pages++;
                Http.Response resp = fetchPage(src, current, "正文页");
                String body = resp.body == null ? "" : resp.body;
                String baseUrl = resp.finalUrl != null && !resp.finalUrl.isEmpty()
                        ? resp.finalUrl : current;
                ctx.baseUrl = baseUrl;
                ctx.chapterUrl = current;
                String pageText = extractContent(ctx, body, baseUrl, contentRule);
                // 注：extractContent 的 JSON 规则求值失败会以
                // SourceDataException(INVALID) 穿过本循环，由下方
                // catch 原样上抛，不被包装成普通解析失败。
                if (!pageText.isEmpty()) {
                    if (all.length() > 0) {
                        all.append('\n');
                    }
                    all.append(pageText);
                    if (all.length() > MAX_CONTENT_CHARS) {
                        all.setLength(MAX_CONTENT_CHARS);
                        log("fetchContent 正文达上限截断: " + srcName(src));
                        break;
                    }
                }
                String next = "";
                if (nextRule != null && !nextRule.trim().isEmpty()) {
                    Object root = prepareRoot(body, baseUrl, nextRule);
                    if (root != null) {
                        next = resolve(baseUrl, AnalyzeRule.getString(ctx, root, nextRule));
                    }
                }
                current = next;
            }
        } catch (SourceDataException e) {
            throw e;
        } catch (IOException e) {
            e.printStackTrace();
            throw new Exception("书源[" + srcName(src) + "]正文抓取失败: " + FriendlyError.of(e), e);
        } catch (Exception e) {
            e.printStackTrace();
            throw new Exception("书源[" + srcName(src) + "]正文解析失败: " + FriendlyError.of(e), e);
        } finally {
            SourceRuleState.saveFrom(stateKey, ctx.vars);
        }
        String text = all.toString().trim();
        // 书源净化：ruleContent.replaceRegex（pattern##replacement 或纯正则删除）
        String replaceRegex = rule == null ? null : rule.get("replaceRegex");
        if (replaceRegex != null && !replaceRegex.isEmpty()) {
            text = applySourceReplace(text, replaceRegex);
        }
        if (text.isEmpty()) {
            // v2.3.15（A3）：正文为空归 EMPTY 型（源站没数据）
            throw emptyData("书源[" + srcName(src) + "]正文为空（源站没数据："
                    + "请求已通，但没有取到正文内容）: " + chapterUrl);
        }
        return text;
    }

    /**
     * 抓取漫画章节的图片 URL 列表（v2.1.0，bookSourceType=2 专用）。
     * 与 {@link #fetchContent} 同构：同一 content 规则、同一 nextContentUrl
     * 分页拼接，只是产物从纯文本换成图片清单——HTML 路径收元素内全部
     * {@code <img>}（懒加载属性优先），字符串产物（JSON 接口/JS 拼串）
     * 走 {@link ComicPages#extractUrlsFromText} 统一提取。清单为空抛异常。
     * 返回的每项是已解析的绝对地址，可带 Legado {@code ,{选项JSON}} 后缀
     * （图片加载器请求时解析其中的 headers）。
     */
    public static List<String> fetchComicImages(BookSource src, String chapterUrl)
            throws Exception {
        return fetchComicImages(src, "", chapterUrl);
    }

    public static List<String> fetchComicImages(BookSource src, String bookUrl, String chapterUrl)
            throws Exception {
        try {
            List<String> r = fetchComicImagesInternal(src, bookUrl, chapterUrl);
            notifyFetch(src, SourceStats.Ring.CONTENT, true, null);
            return r;
        } catch (Exception e) {
            notifyFetch(src, SourceStats.Ring.CONTENT, false, e);
            throw e;
        }
    }

    private static List<String> fetchComicImagesInternal(BookSource src, String bookUrl,
                                                         String chapterUrl) throws Exception {
        if (src == null) {
            throw new Exception("书源为空，无法抓取漫画");
        }
        Map<String, String> rule = src.ruleContent;
        String contentRule = rule == null ? null : rule.get("content");
        if (contentRule == null || contentRule.trim().isEmpty()) {
            throw new Exception("书源[" + srcName(src) + "]缺少正文规则 content");
        }
        String nextRule = rule.get("nextContentUrl");
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Set<String> visited = new HashSet<>();
        String current = chapterUrl;
        int pages = 0;
        // 图片 CDN 多数校验 Referer/UA：提取出的裸图片 URL 统一补上书源
        // header 与本页（章节页）Referer 选项，否则图片加载器裸请求被 403
        Map<String, String> srcHeaders = parseHeader(src.header);
        RuleContext ctx = new RuleContext(src);
        String stateKey = SourceRuleState.key(src, bookUrl);
        SourceRuleState.loadInto(stateKey, ctx);
        ctx.jsBudgetEndMs = System.currentTimeMillis() + LIST_JS_BUDGET_MS;
        ctx.chapterUrl = chapterUrl == null ? "" : chapterUrl;
        ctx.bookUrl = bookUrl == null ? "" : bookUrl;
        int lastHttpCode = 0;
        try {
            while (current != null && !current.isEmpty() && pages < MAX_CONTENT_PAGES) {
                if (!visited.add(current)) {
                    break;
                }
                pages++;
                // v2.3.11：章节 URL 带 {"webView":true} 选项时走 WebView
                // 渲染取页（开心漫画：章节页是 SPA，直拉只能拿到空壳，
                // 目录 639 章已通、正文恒空）。复用目录链的
                // tryWebViewFetch 通道；WebView 不可用/失败时回落普通
                // 抓取，不让新通道成为新的故障点。
                CharsetDecider.UrlOptions pageOpt = CharsetDecider.parseUrlOptions(current);
                String body;
                String baseUrl;
                WebViewFetcher.Result wv = null;
                if (shouldFetchComicViaWebView(pageOpt)) {
                    WebViewFetcher.Outcome wvo = tryWebViewFetch(src, pageOpt);
                    wv = wvo == null ? null : wvo.result;
                }
                if (wv != null) {
                    body = wv.html;
                    baseUrl = wv.finalUrl != null && !wv.finalUrl.isEmpty()
                            ? wv.finalUrl : pageOpt.url;
                    // WebView 渲染耗时可能吃掉大半 JS 预算，重解析前续满
                    ctx.jsBudgetEndMs = System.currentTimeMillis() + LIST_JS_BUDGET_MS;
                } else {
                    Http.Response resp = fetchPage(src, current, "漫画页");
                    lastHttpCode = resp.code;
                    body = resp.body == null ? "" : resp.body;
                    baseUrl = resp.finalUrl != null && !resp.finalUrl.isEmpty()
                            ? resp.finalUrl : current;
                }
                ctx.baseUrl = baseUrl;
                ctx.chapterUrl = current;
                for (String u : extractComicImages(ctx, body, baseUrl, contentRule)) {
                    if (out.size() >= MAX_COMIC_IMAGES) break;
                    String withOpt = ComicPages.withRequestHeaders(u, baseUrl, srcHeaders);
                    if (seen.add(withOpt)) {
                        out.add(withOpt);
                    }
                }
                if (out.size() >= MAX_COMIC_IMAGES) break;
                String next = "";
                if (nextRule != null && !nextRule.trim().isEmpty()) {
                    Object root = prepareRoot(body, baseUrl, nextRule);
                    if (root != null) {
                        next = resolve(baseUrl, AnalyzeRule.getString(ctx, root, nextRule));
                    }
                }
                current = next;
            }
        } catch (SourceDataException e) {
            throw e;
        } catch (IOException e) {
            e.printStackTrace();
            throw new Exception("书源[" + srcName(src) + "]漫画抓取失败: " + FriendlyError.of(e), e);
        } catch (Exception e) {
            e.printStackTrace();
            throw new Exception("书源[" + srcName(src) + "]漫画解析失败: " + FriendlyError.of(e), e);
        } finally {
            SourceRuleState.saveFrom(stateKey, ctx.vars);
        }
        // v2.3.15（A2）：正文结果校验——占位图与 .htm/.html 分页页
        // 不是漫画图片：大魔兔正文全是 .htm 分页页、永远漫画只有
        // 一张 load.gif 占位图，旧行为都当成功返回，真机点开才发现
        // 读不了。全部被过滤掉 = 整章判数据异常；部分过滤只剔除
        // 坏项、真实图片照常返回。
        ComicPages.Validation v = ComicPages.validateImageUrls(out);
        if (v.droppedPlaceholder + v.droppedPageUrl > 0) {
            log("fetchComicImages 正文校验剔除 " + (v.droppedPlaceholder + v.droppedPageUrl)
                    + "/" + out.size() + "（占位图 " + v.droppedPlaceholder
                    + "、分页页 " + v.droppedPageUrl + "）: " + srcName(src));
        }
        if (!out.isEmpty() && v.kept.isEmpty()) {
            throw invalidData("书源[" + srcName(src) + "]漫画正文数据异常："
                    + "共取到 " + out.size() + " 条结果，但全部是占位图或分页页"
                    + "（占位图 " + v.droppedPlaceholder + " 条、分页页 "
                    + v.droppedPageUrl + " 条），没有真实图片（规则可能已过时）");
        }
        out = v.kept;
        if (out.isEmpty()) {
            // v2.3.15（A3）：图片为空归 EMPTY 型（源站没数据）——
            // MangaDex 该条目在源站无托管图片时走这里，不再被
            // 上层误读成网络异常。
            throw emptyData("书源[" + srcName(src) + "]漫画图片为空（源站没数据："
                    + "请求已通，但该章节没有图片数据"
                    + (lastHttpCode > 0 ? "，HTTP " + lastHttpCode : "") + "）: " + chapterUrl);
        }
        return out;
    }

    /** 规则是否含 JS 段（@js: 或 <js>…</js>）。 */
    private static boolean ruleHasJs(String rule) {
        return rule != null && (rule.contains("@js:") || rule.contains("<js>"));
    }

    /** 单页漫画图片提取：JSON 路径取字符串再统一提取；HTML 路径收元素内 img。 */
    private static List<String> extractComicImages(RuleContext ctx, String body,
                                                   String baseUrl, String contentRule)
            throws SourceDataException {
        boolean jsonRule = AnalyzeRule.isJsonRule(contentRule.trim());
        if (jsonRule || looksLikeJson(body)) {
            try {
                Object data = Json.parse(body);
                String s = AnalyzeRule.getString(ctx, data, contentRule);
                if (s.isEmpty() && ruleHasJs(contentRule)) {
                    // v2.3.11：同 extractContent——裸 @js 规则以原始
                    // 响应文本作 result 重试（漫客栈正文
                    // JSON.parse(result).data.page 即此形态）
                    s = AnalyzeRule.getString(ctx, body, contentRule);
                }
                if (!s.isEmpty()) {
                    return ComicPages.extractUrlsFromText(s, baseUrl);
                }
                if (jsonRule) {
                    return new ArrayList<>();
                }
            } catch (RuntimeException e) {
                // v2.3.15（A1）：JSON 规则的解析/求值失败不再吞成空
                // 列表冒充「这章没图」——判数据异常（MangaDex 空
                // data 走求值成功返回空、不经这里，归 EMPTY 分型）。
                if (jsonRule) {
                    throw invalidData("书源[" + srcName(ctx.source) + "]漫画正文数据异常："
                            + "JSON 正文解析或规则求值失败（接口可能已变更或被拦截）: "
                            + FriendlyError.of(e));
                }
            }
        }
        Document doc = Jsoup.parse(body, baseUrl);
        List<Object> elements = AnalyzeRule.getElements(ctx, doc, contentRule);
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        boolean anyElement = false;
        for (Object o : elements) {
            if (!(o instanceof Element)) {
                continue;
            }
            anyElement = true;
            Element el = (Element) o;
            List<Element> imgs = new ArrayList<>();
            if ("img".equalsIgnoreCase(el.tagName())) {
                imgs.add(el);
            }
            imgs.addAll(el.getElementsByTag("img"));
            for (Element img : imgs) {
                String u = firstNonEmpty(img.absUrl("data-src"), img.absUrl("data-original"),
                        img.absUrl("src"));
                // v2.3.1：firstNonEmpty 全空时返回 null（其契约），原先直接
                // isEmpty() 在 amp-img 内嵌无 src 的 noscript img 上必 NPE，
                // 整章图片提取被 catch 吞成空列表
                if (u == null || u.isEmpty()) {
                    u = ComicPages.resolveUrl(baseUrl, firstNonEmpty(
                            img.attr("data-src"), img.attr("data-original"), img.attr("src")));
                }
                if (!u.isEmpty() && seen.add(u)) {
                    out.add(u);
                }
            }
            if (imgs.isEmpty()) {
                // 元素里没有 img：可能规则直接把 URL 放在元素文本/HTML 里
                for (String u : ComicPages.extractUrlsFromText(el.html(), baseUrl)) {
                    if (seen.add(u)) {
                        out.add(u);
                    }
                }
            }
        }
        if (anyElement && !out.isEmpty()) {
            return out;
        }
        // 兜底：规则直接给出字符串（JS/正则/文本提取）
        return ComicPages.extractUrlsFromText(
                AnalyzeRule.getString(ctx, doc, contentRule), baseUrl);
    }

    /**
     * 应用书源的 replaceRegex 净化：{@code pattern##replacement} 按首个 "##" 切分，
     * 无 "##" 时为纯删除。核心逻辑在 ReplaceRules.applySourceStyle（非法正则自动跳过）。
     */
    public static String applySourceReplace(String text, String replaceRegex) {
        return ReplaceRules.applySourceStyle(text, replaceRegex);
    }

    /**
     * 单页正文提取：JSON 模式取字符串并还原字面 \n；HTML 模式取元素后转带换行纯文本。
     *
     * <p>v2.3.15（A1）：JSON 规则路径的解析/求值异常不再吞成空串——
     * 规则声明是 JSON、响应却解不出（拦截页/接口变更）或规则 JS
     * 求值抛错时，以 INVALID 分型抛出；响应本身像 JSON 但规则不是
     * JSON 规则的，仍按旧口径落 HTML 路径（那是探测性尝试，不是故障）。</p>
     */
    private static String extractContent(RuleContext ctx, String body, String baseUrl,
                                         String contentRule) throws SourceDataException {
        boolean jsonRule = AnalyzeRule.isJsonRule(contentRule.trim());
        if (jsonRule || looksLikeJson(body)) {
            try {
                Object data = Json.parse(body);
                String s = AnalyzeRule.getString(ctx, data, contentRule);
                if (s.isEmpty() && ruleHasJs(contentRule)) {
                    // v2.3.11：裸 @js 规则在 Legado 里 result 是原始
                    // 响应文本（脚本自己 JSON.parse(result)）——以解析
                    // 后的 Map 作 base 时 result 变成对象、JSON.parse
                    // 必失败。解析形态求值为空时以原文重试。
                    s = AnalyzeRule.getString(ctx, body, contentRule);
                }
                if (!s.isEmpty()) {
                    // JSON 正文里的字面转义换行还原为真实换行
                    return s.replace("\\r\\n", "\n").replace("\\n", "\n")
                            .replace("\\r", "\n").trim();
                }
                if (jsonRule) {
                    return "";
                }
            } catch (RuntimeException e) {
                // 不是 JSON 则落到 HTML 路径
                if (jsonRule) {
                    throw invalidData("书源[" + srcName(ctx.source) + "]正文数据异常："
                            + "JSON 正文解析或规则求值失败（接口可能已变更或被拦截）: "
                            + FriendlyError.of(e));
                }
            }
        }
        Document doc = Jsoup.parse(body, baseUrl);
        List<Object> elements = AnalyzeRule.getElements(ctx, doc, contentRule);
        StringBuilder sb = new StringBuilder();
        boolean anyElement = false;
        for (Object o : elements) {
            if (o instanceof Element) {
                anyElement = true;
                String t = htmlToText((Element) o);
                if (!t.isEmpty()) {
                    if (sb.length() > 0) {
                        sb.append('\n');
                    }
                    sb.append(t);
                }
            }
        }
        if (anyElement) {
            return sb.toString();
        }
        // 兜底：规则直接给出字符串（如以 text 提取、JS 或正则）
        return AnalyzeRule.getString(ctx, doc, contentRule);
    }

    /** 组装带书籍字段绑定的上下文（详情等场景的 JS book 绑定来源）。 */
    private static RuleContext bookContext(BookSource src, String name, String author,
                                           String bookUrl, String tocUrl, String kind,
                                           String intro, String cover, String lastChapter) {
        RuleContext ctx = new RuleContext(src);
        // v2.0.1：详情链上下文同样设 JS 累计预算（fetchDetail 经此构造）
        ctx.jsBudgetEndMs = System.currentTimeMillis() + LIST_JS_BUDGET_MS;
        ctx.bookName = safe(name);
        ctx.bookAuthor = safe(author);
        ctx.bookUrl = safe(bookUrl);
        ctx.tocUrl = safe(tocUrl);
        ctx.bookKind = safe(kind);
        ctx.bookIntro = safe(intro);
        ctx.bookCover = safe(cover);
        ctx.lastChapter = safe(lastChapter);
        return ctx;
    }

    /**
     * 元素转纯文本：递归遍历子 Node，块级标签与 br 产生换行，文本节点原样追加；
     * 最后逐行 trim、压缩 3+ 连续空行为至多 1 个空行、段首不加缩进（阅读器负责排版）。
     */
    static String htmlToText(Element el) {
        if (el == null) {
            return "";
        }
        StringBuilder raw = new StringBuilder();
        walkNode(el, raw);
        String[] lines = raw.toString().split("\n", -1);
        StringBuilder out = new StringBuilder();
        boolean prevEmpty = true; // 跳过开头空行
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty()) {
                if (!prevEmpty) {
                    out.append('\n');
                    prevEmpty = true;
                }
            } else {
                if (out.length() > 0 && !prevEmpty) {
                    out.append('\n');
                } else if (out.length() > 0 && prevEmpty && out.charAt(out.length() - 1) != '\n') {
                    out.append('\n');
                }
                out.append(t);
                prevEmpty = false;
            }
        }
        return out.toString().trim();
    }

    private static void walkNode(Node node, StringBuilder sb) {
        if (node instanceof TextNode) {
            sb.append(((TextNode) node).getWholeText());
            return;
        }
        if (node instanceof Element) {
            Element el = (Element) node;
            String tag = el.tagName().toLowerCase(Locale.ROOT);
            if (tag.equals("script") || tag.equals("style")) {
                return;
            }
            if (tag.equals("br")) {
                sb.append('\n');
                return;
            }
            boolean block = BLOCK_TAGS.contains(tag);
            if (block) {
                sb.append('\n');
            }
            for (Node child : el.childNodes()) {
                walkNode(child, sb);
            }
            if (block) {
                sb.append('\n');
            }
        }
    }

    // ------------------------------------------------------------------
    // URL 与请求构建
    // ------------------------------------------------------------------

    /** 相对地址转绝对地址（处理 //、/、相对路径）。 */
    public static String resolve(String base, String rel) {
        if (rel == null) {
            return "";
        }
        String r = rel.trim();
        if (r.isEmpty()) {
            return "";
        }
        if (r.regionMatches(true, 0, "http://", 0, 7)
                || r.regionMatches(true, 0, "https://", 0, 8)) {
            return r;
        }
        // v2.0.1：带非 http(s) scheme 的伪 URL（javascript: / data: 等）判空——
        // 原先 new URL 解析失败后落到下方手写兜底，会被拼成
        // 「http://host/dir/javascript:void(0);」这类假地址，且部分调用路径
        // （JSON 目录）在 resolve 之后不再过 isNavigableChapterUrl 拦截不住
        if (hasNonHttpScheme(r)) {
            return "";
        }
        if (base == null || base.isEmpty()) {
            return r;
        }
        try {
            return new URL(new URL(base), r).toString();
        } catch (Exception ignored) {
            // 手写兜底
        }
        try {
            URL b = new URL(base);
            String authority = b.getProtocol() + "://" + b.getHost()
                    + (b.getPort() > 0 ? ":" + b.getPort() : "");
            if (r.startsWith("//")) {
                return b.getProtocol() + ":" + r;
            }
            if (r.startsWith("/")) {
                return authority + r;
            }
            String path = b.getPath() == null ? "" : b.getPath();
            int slash = path.lastIndexOf('/');
            String dir = slash >= 0 ? path.substring(0, slash + 1) : "/";
            return authority + dir + r;
        } catch (Exception e) {
            return r;
        }
    }

    /** rel 是否带 scheme 前缀且不是 http(s)：scheme 须出现在首个 / ? # 之前。 */
    private static boolean hasNonHttpScheme(String r) {
        int colon = r.indexOf(':');
        if (colon <= 0) {
            return false;
        }
        for (int i = 0; i < colon; i++) {
            char c = r.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (i > 0 && ((c >= '0' && c <= '9') || c == '+' || c == '-' || c == '.'));
            if (!ok) {
                return false; // 冒号前含 / ? # 或非法字符：不是 scheme，按相对路径处理
            }
        }
        return true;
    }

    static class RequestSpec {
        String url;
        String method = "GET";
        String body;
        /** null = 源未在 URL 选项里声明 charset，解码走响应头/meta/嗅探判定；
         *  旧默认 "utf-8" 会被 Http 当强制 charset，盖掉 GBK 站的真实编码。 */
        String charset;
        String cookieKey;
        /** 本次请求超时（毫秒）；默认全局 15 秒，搜索路径收紧为 8 秒。 */
        int timeoutMs = TIMEOUT_MS;
        Map<String, String> headers = new LinkedHashMap<>();
    }

    /**
     * 构建搜索请求：searchUrl 可带 {@code ,{选项JSON}} 后缀
     * （method / body / charset / headers），header 字段先合并、选项覆盖；
     * searchUrl 本身可为 JS（{@code @js:} / {@code <js>...</js>}，求值结果作 URL）；
     * 替换 {{key}}（按 charset 编码）与 {{page}}→1 后，其余 {@code {{...}}}
     * 按 JS 表达式求值（绑定 key 为原始关键词、page、java 工具等）。
     */
    static RequestSpec buildSearchRequest(RuleContext ctx, BookSource src, String keyword) {
        String raw = src.searchUrl == null ? "" : src.searchUrl.trim();
        if (raw.isEmpty()) {
            throw new IllegalArgumentException("书源缺少 searchUrl");
        }
        // 1.0.5 修复：相对 searchUrl 先按 bookSourceUrl 解析为绝对地址，与发现页
        // resolveKindUrl 同口径（JS 形态原样、,{...} 选项后缀只解析 URL 部分）。
        // 此前搜索路径漏了这一步，相对地址（如 /search.php?q={{key}}）原样成为
        // 请求 URL，Http 层报「不支持的 URL 协议」整源搜不到（候选池 807/1525、
        // curated 67/137 个源的 searchUrl 为相对形态）。
        String base = src.bookSourceUrl == null ? "" : src.bookSourceUrl;
        return buildListRequest(ctx, src, resolveKindUrl(base, stripLeadingTemplate(ctx, raw)),
                keyword, 1);
    }

    /**
     * 剥掉 searchUrl 开头的副作用型模板段（v2.3.11）：永远/开心漫画的
     * searchUrl 以 {@code {{cookie.removeCookie(source.getKey())}}} 开头，
     * Legado 语义是先求值（清 Cookie）再把剩余文本当 URL 模板。此前整段
     * 先被 resolveKindUrl 按相对地址拼接（模板被拼到域名后、URL 出现
     * 换行/双斜杠），最终请求恒失败。只处理「以 {{ 开头且首个 }} 之后
     * 还有正文」的形态，求值结果丢弃。
     */
    static String stripLeadingTemplate(RuleContext ctx, String raw) {
        if (raw == null) {
            return "";
        }
        String t = raw.trim();
        if (!t.startsWith("{{")) {
            return raw;
        }
        int end = t.indexOf("}}");
        if (end < 0 || end + 2 >= t.length()) {
            return raw;
        }
        String expr = t.substring(2, end);
        try {
            ctx.js().evalExpr(expr, null);
        } catch (Throwable ignored) {
            // 副作用求值失败不阻断搜索（与 substituteTemplates 吞错口径一致）
        }
        return t.substring(end + 2).trim();
    }

    /**
     * 构建列表类请求（搜索 / 发现共用）：模板可带 {@code ,{选项JSON}} 后缀
     * （method / body / charset / headers），header 字段先合并、选项覆盖；
     * 模板本身可为 JS（求值结果作 URL）；替换 {{key}}（按 charset 编码）与
     * {{page}} 后，其余 {@code {{...}}} 按 JS 表达式求值。
     */
    static RequestSpec buildListRequest(RuleContext ctx, BookSource src,
                                        String rawTemplate, String keyword, int page) {
        ctx.page = Math.max(1, page);
        RequestSpec spec = new RequestSpec();
        spec.cookieKey = src == null ? null : src.bookSourceUrl;
        spec.headers.putAll(parseHeader(src.header));
        String raw = rawTemplate == null ? "" : rawTemplate.trim();
        String urlPart = raw;
        int optIdx = raw.indexOf(",{");
        if (optIdx > 0 && raw.endsWith("}")) {
            urlPart = raw.substring(0, optIdx);
            String optJson = raw.substring(optIdx + 1);
            try {
                Map<String, Object> opt = Json.asObject(Json.parse(optJson));
                String method = Json.getString(opt, "method", "");
                if (!method.isEmpty()) {
                    spec.method = method.toUpperCase(Locale.ROOT);
                }
                String body = Json.getString(opt, "body", "");
                if (!body.isEmpty()) {
                    spec.body = body;
                }
                String charset = Json.getString(opt, "charset", "");
                if (!charset.isEmpty()) {
                    spec.charset = charset;
                }
                Object headers = opt.get("headers");
                if (headers instanceof Map) {
                    spec.headers.putAll(flattenStringMap(Json.asObject(headers)));
                } else if (headers instanceof String && !((String) headers).trim().isEmpty()) {
                    try {
                        spec.headers.putAll(flattenStringMap(
                                Json.asObject(Json.parse((String) headers))));
                    } catch (RuntimeException ignored) {
                        // headers 字符串非法则忽略
                    }
                }
            } catch (RuntimeException ignored) {
                // 选项 JSON 非法时按默认 GET 处理
            }
        }
        urlPart = evalUrlJs(ctx, urlPart);
        // 关键词按源声明的 charset 编码提交（gbk 源必须 gbk 编码，Legado 语义）
        String encodedKey = CharsetDecider.encodeFormValue(keyword, spec.charset);
        spec.url = AnalyzeRule.substituteTemplates(ctx, null,
                replacePlaceholders(urlPart, encodedKey, page)).text;
        if (spec.body != null) {
            spec.body = AnalyzeRule.substituteTemplates(ctx, null,
                    replacePlaceholders(spec.body, encodedKey, page)).text;
        }
        return spec;
    }

    /** searchUrl 整体为 JS 时先求值（{@code @js:...} / {@code <js>...</js>}），结果作为 URL 模板继续处理。 */
    private static String evalUrlJs(RuleContext ctx, String urlPart) {
        if (urlPart == null) {
            return "";
        }
        String t = urlPart.trim();
        String lower = t.toLowerCase(Locale.ROOT);
        try {
            if (lower.startsWith("@js:")) {
                return JsEngine.stringify(ctx.js().eval(t.substring(4), null));
            }
            if (lower.startsWith("<js>") && lower.endsWith("</js>")) {
                return JsEngine.stringify(
                        ctx.js().eval(t.substring(4, t.length() - 5), null));
            }
        } catch (Throwable ignored) {
            // JS 求值失败时保留原文，后续流程按普通 URL 处理
        }
        return urlPart;
    }

    private static String replacePlaceholders(String text, String encodedKey, int page) {
        return text.replace("{{key}}", encodedKey)
                .replace("{{keyword}}", encodedKey)
                .replace("{{page}}", String.valueOf(Math.max(1, page)));
    }

    private static Http.Response doRequest(RequestSpec spec) throws IOException {
        if ("POST".equalsIgnoreCase(spec.method)) {
            return Http.request(spec.url, "POST", spec.headers, spec.body,
                    spec.charset, spec.timeoutMs, spec.cookieKey);
        }
        // v1.1.2：GET 同样传 charset 与 Cookie——旧实现 GET 直接丢弃
        // spec.charset，是带 charset 选项的 GBK 源搜索/发现乱码的主因。
        return Http.get(spec.url, spec.headers, spec.timeoutMs, spec.charset, spec.cookieKey);
    }

    /**
     * 解析书源 header 为请求头 map。先按严格 JSON 解析；失败时回退到宽松
     * 解析（单引号 JS 对象字面量）——吉站漫画等源的 header 写的是
     * {@code {'User-Agent':'...', ...}}，严格 JSON 直接抛错会把整组请求头
     * 静默丢光，API 随即回 Cloudflare 挑战页。两路都失败才返回已解析部分。
     */
    static Map<String, String> parseHeader(String headerJson) {
        Map<String, String> out = new LinkedHashMap<>();
        if (headerJson == null || headerJson.trim().isEmpty()) {
            return out;
        }
        try {
            out.putAll(flattenStringMap(Json.asObject(Json.parse(headerJson))));
            return out;
        } catch (RuntimeException ignored) {
            // 不是严格 JSON：走宽松回退
        }
        parseHeaderLenient(headerJson, out);
        return out;
    }

    /**
     * 宽松解析扁平对象字面量：键/值可单引号或双引号，值也可是不带引号的
     * 标量；支持反斜杠转义。只取能成对读出的条目，读坏一处不拖累其余。
     */
    private static void parseHeaderLenient(String text, Map<String, String> out) {
        int i = 0;
        int n = text.length();
        while (i < n) {
            // 找下一个引号（键的起点）
            while (i < n && text.charAt(i) != '\'' && text.charAt(i) != '"') {
                i++;
            }
            if (i >= n) {
                return;
            }
            StringBuilder key = new StringBuilder();
            i = readQuoted(text, i, key);
            if (i < 0) {
                return;
            }
            // 跳过空白与冒号
            while (i < n && (Character.isWhitespace(text.charAt(i)) || text.charAt(i) == ':')) {
                i++;
            }
            if (i >= n) {
                return;
            }
            String value;
            char c = text.charAt(i);
            if (c == '\'' || c == '"') {
                StringBuilder val = new StringBuilder();
                i = readQuoted(text, i, val);
                if (i < 0) {
                    return;
                }
                value = val.toString();
            } else {
                int j = i;
                while (j < n && text.charAt(j) != ',' && text.charAt(j) != '}') {
                    j++;
                }
                value = text.substring(i, j).trim();
                i = j;
            }
            if (key.length() > 0) {
                out.put(key.toString(), value);
            }
        }
    }

    /** 从引号处开始读一个带引号的字符串（处理 \' \" \\ \n \t 转义），返回闭引号后的下标，失败返回 -1。 */
    private static int readQuoted(String text, int start, StringBuilder out) {
        char quote = text.charAt(start);
        int i = start + 1;
        int n = text.length();
        while (i < n) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < n) {
                char e = text.charAt(i + 1);
                if (e == 'n') {
                    out.append('\n');
                } else if (e == 't') {
                    out.append('\t');
                } else if (e == 'r') {
                    out.append('\r');
                } else {
                    out.append(e);
                }
                i += 2;
            } else if (c == quote) {
                return i + 1;
            } else {
                out.append(c);
                i++;
            }
        }
        return -1;
    }

    private static Map<String, String> flattenStringMap(Map<String, Object> map) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (e.getKey() != null) {
                out.put(e.getKey(), Json.asString(e.getValue(), ""));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 响应根节点准备（JSON / HTML 分发）
    // ------------------------------------------------------------------

    /**
     * 按规则与内容判断响应类型：规则是 JSON 规则或正文看起来像 JSON 时
     * 解析为 Map/List，否则 Jsoup.parse 为 Document。
     */
    private static Object prepareRoot(String body, String baseUrl, String probeRule) {
        boolean jsonRule = probeRule != null && AnalyzeRule.isJsonRule(probeRule.trim());
        if (jsonRule || looksLikeJson(body)) {
            try {
                return Json.parse(body);
            } catch (RuntimeException e) {
                if (jsonRule) {
                    return null;
                }
                // 正文像 JSON 但解析失败，落到 HTML 路径
            }
        }
        return Jsoup.parse(body, baseUrl);
    }

    private static boolean looksLikeJson(String body) {
        if (body == null) {
            return false;
        }
        String t = body.trim();
        return t.startsWith("{") || t.startsWith("[");
    }

    private static String srcName(BookSource src) {
        if (src == null) {
            return "?";
        }
        return src.bookSourceName == null || src.bookSourceName.isEmpty()
                ? src.bookSourceUrl : src.bookSourceName;
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) {
                return v;
            }
        }
        return null;
    }
}
