package com.taotao.reading.source;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

/**
 * 发现（explore）专项 JVM 自测（离线部分断言、真实数据统计只打印）：
 * 覆盖 JS 型 exploreUrl 的真实样本求值、source.key 绑定、JS 失败不造假分类、
 * 文本形态（行 / &&）分类、JSON 数组含 null url、ruleExplore 回退 ruleSearch、
 * kind.url 的 ,{...} 后缀与相对地址处理，以及真实夹具 HTML 的规则解析。
 *
 * <p>真实数据目录：系统属性 {@code testdata.dir}，默认 {@code ../testdata}
 * （即仓库同级的 testdata/，含 books.json 与 explore_*.html）；文件不存在时
 * 打印 SKIP 且不计失败。</p>
 *
 * <p>运行：javac -cp app/libs 全部 jar 编译 source 包纯 JVM 类与 util 的
 * Json/Http/ReplaceRules 后，java 运行本类 main。</p>
 */
public class ExploreKindsTest {

    private static int passed = 0;
    private static int failed = 0;

    /** 真实样本：笔趣阁19 的 exploreUrl 原文（离线可求值，模板字符串拼 /xclass/）。 */
    private static final String BQG19_EXPLORE_URL =
            "@js:s=[];t=[-1,1,.476,.298,.215,.165,.131];"
                    + "push=(t,u,x,y)=>s.push({title:t,url:u,style:{layout_flexBasisPercent:x,layout_flexGrow:1}});"
                    + "[\"玄幻\",\"修真\",\"都市\",\"穿越\",\"网游\",\"科幻\",\"其他\"]"
                    + ".map((s,i)=>push(s,`/xclass/${i+1}/{{page}}.html`,t[4]));"
                    + "push(\"全本\",\"/quanben.html\",t[4]);JSON.stringify(s);";

    /** 真实样本：八一中文5 的 exploreUrl 原文（含 url=null 的分组标题行，应跳过）。 */
    private static final String BAYI5_EXPLORE_URL =
            "@js:s=[];t=[-1,1,.4,.25,.2,.15,.12,.1,.08,.07];"
                    + "push=(t,u,x,y)=>s.push({title:t,url:u,style:{layout_flexBasisPercent:x,layout_flexGrow:1}});"
                    + "u=\"/yd/xclass/{{page}}/\";"
                    + "push(\"分类\",null,t[1]);push(\"全部\",u,t[4]);"
                    + "a=[\"玄幻\",\"修真\",\"都市\",\"穿越\",\"网游\",\"科幻\",\"其他\"];"
                    + "a.map((s,i)=>push(s,`/${i+1}`+u,t[4]));"
                    + "push(\"完本\",null,t[1]);push(\"全部\",\"/quanben\"+u,t[4]);"
                    + "a.map((s,i)=>push(s,`/${i+1}/quanben`+u,t[4]));JSON.stringify(s);";

    /** 真实样本：磨铁中文文本形态分类行里的 kind url（带 ,{...} POST 选项后缀）。 */
    private static final String MOTIE_KIND_URL =
            "http://api.motie.com/freeapp/1/category/detail,"
                    + "{\"method\": \"POST\",\"body\": \"pageNo={{page}}&sortId=101&pageSize=10&finish=0&group=1&\"}";

    public static void main(String[] args) throws Exception {
        testRealJsSamples();
        testSourceKey();
        testJsFailureNoFakeKind();
        testTextForms();
        testJsonNullUrl();
        testRuleFallback();
        testKindUrlHandling();
        testRealData();

        System.out.println("==================================");
        System.out.println("PASS: " + passed + "  FAIL: " + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------
    // 真实 JS 型 exploreUrl 样本（离线求值）
    // ------------------------------------------------------------------

    private static void testRealJsSamples() {
        BookSource bqg = BookSource.parse("{\"bookSourceUrl\":\"http://m.xinbqg.info/\","
                + "\"bookSourceName\":\"笔趣阁19\",\"exploreUrl\":"
                + com.taotao.reading.util.Json.stringify(BQG19_EXPLORE_URL) + "}");
        List<SourceEngine.ExploreKind> kinds = SourceEngine.exploreKinds(bqg);
        check("笔趣阁19 JS exploreUrl 解析出 8 个分类", kinds.size() == 8);
        checkEq("笔趣阁19 首分类标题", "玄幻", kinds.isEmpty() ? "" : kinds.get(0).title);
        checkEq("笔趣阁19 首分类 URL（模板字符串拼接）", "/xclass/1/{{page}}.html",
                kinds.isEmpty() ? "" : kinds.get(0).url);
        checkEq("笔趣阁19 末分类", "全本", kinds.isEmpty() ? "" : kinds.get(kinds.size() - 1).title);

        BookSource bayi = BookSource.parse("{\"bookSourceUrl\":\"https://m.bayiwxw.com\","
                + "\"bookSourceName\":\"八一中文5\",\"exploreUrl\":"
                + com.taotao.reading.util.Json.stringify(BAYI5_EXPLORE_URL) + "}");
        List<SourceEngine.ExploreKind> kinds2 = SourceEngine.exploreKinds(bayi);
        check("八一中文5 JS 解析出 16 个分类（null url 分组行跳过）", kinds2.size() == 16);
        checkEq("八一中文5 首分类标题", "全部", kinds2.isEmpty() ? "" : kinds2.get(0).title);
        checkEq("八一中文5 首分类 URL", "/yd/xclass/{{page}}/",
                kinds2.isEmpty() ? "" : kinds2.get(0).url);
        checkEq("八一中文5 第二分类 URL（前缀拼接）", "/1/yd/xclass/{{page}}/",
                kinds2.size() < 2 ? "" : kinds2.get(1).url);
        boolean anyNullTitle = false;
        for (SourceEngine.ExploreKind k : kinds2) {
            if ("分类".equals(k.title) || "完本".equals(k.title)) {
                anyNullTitle = true;
            }
        }
        check("八一中文5 分组标题行（url=null）未生成分类", !anyNullTitle);
    }

    // ------------------------------------------------------------------
    // source.key 绑定
    // ------------------------------------------------------------------

    private static void testSourceKey() {
        BookSource src = BookSource.parse("{\"bookSourceUrl\":\"https://wap.bequw.com\","
                + "\"bookSourceName\":\"key合成源\","
                + "\"exploreUrl\":\"@js:JSON.stringify([{title:'全部',url:source.key"
                + " + '/xclass/0/{{page}}.html'}])\"}");
        List<SourceEngine.ExploreKind> kinds = SourceEngine.exploreKinds(src);
        check("source.key 合成 JS 解析出 1 个分类", kinds.size() == 1);
        checkEq("source.key == bookSourceUrl 拼出的分类 URL",
                "https://wap.bequw.com/xclass/0/{{page}}.html",
                kinds.isEmpty() ? "" : kinds.get(0).url);
        Document doc = Jsoup.parse("<html><body></body></html>", "https://wap.bequw.com");
        checkEq("@js:source.key 直接求值", "https://wap.bequw.com",
                AnalyzeRule.getString(new RuleContext(src), doc, "@js:source.key"));
    }

    // ------------------------------------------------------------------
    // JS 失败不造假分类
    // ------------------------------------------------------------------

    private static void testJsFailureNoFakeKind() {
        BookSource boom = BookSource.parse("{\"bookSourceUrl\":\"https://bad.example.com\","
                + "\"bookSourceName\":\"抛异常源\","
                + "\"exploreUrl\":\"@js:throw new Error('boom')\"}");
        check("JS 抛异常 → 空分类（不造假）", SourceEngine.exploreKinds(boom).isEmpty());

        BookSource undef = BookSource.parse("{\"bookSourceUrl\":\"https://bad.example.com\","
                + "\"bookSourceName\":\"未定义变量源\","
                + "\"exploreUrl\":\"@js:JSON.stringify(nope.deep)\"}");
        check("JS 引用未定义变量 → 空分类", SourceEngine.exploreKinds(undef).isEmpty());

        BookSource empty = BookSource.parse("{\"bookSourceUrl\":\"https://bad.example.com\","
                + "\"bookSourceName\":\"空结果源\",\"exploreUrl\":\"@js:''\"}");
        check("JS 返回空串 → 空分类", SourceEngine.exploreKinds(empty).isEmpty());

        BookSource jsTag = BookSource.parse("{\"bookSourceUrl\":\"https://bad.example.com\","
                + "\"bookSourceName\":\"js标签失败源\","
                + "\"exploreUrl\":\"<js>throw new Error('x')</js>\"}");
        check("<js> 抛异常 → 空分类", SourceEngine.exploreKinds(jsTag).isEmpty());

        // JS 返回单个普通 URL 字符串：作为一个真实分类保留（不是失败回退原文）
        BookSource single = BookSource.parse("{\"bookSourceUrl\":\"https://one.example.com\","
                + "\"bookSourceName\":\"JS单URL源\","
                + "\"exploreUrl\":\"@js:'https://one.example.com/list/{{page}}.html'\"}");
        List<SourceEngine.ExploreKind> kinds = SourceEngine.exploreKinds(single);
        check("JS 返回单个 URL → 1 个分类", kinds.size() == 1);
        checkEq("JS 单 URL 分类地址", "https://one.example.com/list/{{page}}.html",
                kinds.isEmpty() ? "" : kinds.get(0).url);
    }

    // ------------------------------------------------------------------
    // 文本形态
    // ------------------------------------------------------------------

    private static void testTextForms() {
        // 每行「标题::url」（创世中文 / 黑岩阅读形态）
        BookSource lines = BookSource.parse("{\"bookSourceUrl\":\"http://chuangshi.qq.com\","
                + "\"bookSourceName\":\"文本行源\",\"exploreUrl\":"
                + "\"最近更新::http://chuangshi.qq.com/bk/x/p/{{page}}.html\\n"
                + "玄幻小说::http://chuangshi.qq.com/bk/xh/p/{{page}}.html\\n"
                + "分组标题::\\n"
                + "奇幻小说::http://chuangshi.qq.com/bk/qh/p/{{page}}.html\"}");
        List<SourceEngine.ExploreKind> k1 = SourceEngine.exploreKinds(lines);
        check("文本行形态解析出 3 个分类（空 url 行跳过）", k1.size() == 3);
        checkEq("文本行首分类标题", "最近更新", k1.isEmpty() ? "" : k1.get(0).title);
        checkEq("文本行分类 URL 保留 {{page}}", "http://chuangshi.qq.com/bk/xh/p/{{page}}.html",
                k1.size() < 2 ? "" : k1.get(1).url);

        // && 分隔（创国漫吧形态：单行 && 串联）
        List<SourceEngine.ExploreKind> k2 = SourceEngine.parseKindsText(
                "日本::http://www.guoman8.cc/list/area-jp-p-{{page}}"
                        + "&&港台::http://www.guoman8.cc/list/area-tw-p-{{page}}"
                        + "&&欧美::http://www.guoman8.cc/list/area-us-p-{{page}}");
        check("&& 形态解析出 3 个分类", k2.size() == 3);
        checkEq("&& 形态第二分类标题", "港台", k2.size() < 2 ? "" : k2.get(1).title);

        // && 与换行混排（笔趣阁131 形态：每行以 && 结尾）
        List<SourceEngine.ExploreKind> k3 = SourceEngine.parseKindsText(
                "玄幻::https://www.biquge7.top/xh?page={{page}}&&\n"
                        + "修真::https://www.biquge7.top/xz?page={{page}}&&\n"
                        + "都市::https://www.biquge7.top/ds?page={{page}}&&\n");
        check("&&+换行混排解析出 3 个分类", k3.size() == 3);
        checkEq("&&+换行混排末分类标题", "都市", k3.size() < 3 ? "" : k3.get(2).title);

        // 纯 url 行（无标题）
        List<SourceEngine.ExploreKind> k4 = SourceEngine.parseKindsText(
                "http://a.example.com/1\nhttp://a.example.com/2");
        check("纯 url 行解析出 2 个分类", k4.size() == 2);
        checkEq("纯 url 行标题缺省「全部」", "全部", k4.isEmpty() ? "" : k4.get(0).title);

        // URL 查询串里的 && 不被误拆（无 :: 时只按行拆）
        List<SourceEngine.ExploreKind> k5 = SourceEngine.parseKindsText(
                "http://a.example.com/list?x=1&&y=2");
        check("无 :: 时 URL 内 && 不误拆", k5.size() == 1);
        checkEq("无 :: 时 URL 完整保留", "http://a.example.com/list?x=1&&y=2",
                k5.isEmpty() ? "" : k5.get(0).url);

        // 文本行里的 kind url 带 ,{...} 后缀：后缀原样保留（含 body 里的 :: 不误切）
        List<SourceEngine.ExploreKind> k6 = SourceEngine.parseKindsText(
                "现代都市::" + MOTIE_KIND_URL);
        check("带后缀文本行解析出 1 个分类", k6.size() == 1);
        checkEq("带后缀 kind url 完整保留", MOTIE_KIND_URL, k6.isEmpty() ? "" : k6.get(0).url);
    }

    // ------------------------------------------------------------------
    // JSON 数组含 null / 空 url
    // ------------------------------------------------------------------

    private static void testJsonNullUrl() {
        BookSource src = BookSource.parse("{\"bookSourceUrl\":\"https://n.example.com\","
                + "\"bookSourceName\":\"null源\",\"exploreUrl\":"
                + "\"[{\\\"title\\\":\\\"分组\\\",\\\"url\\\":null},"
                + "{\\\"title\\\":\\\"玄幻\\\",\\\"url\\\":\\\"/xh/{{page}}\\\"},"
                + "{\\\"title\\\":\\\"空行\\\",\\\"url\\\":\\\"\\\"},"
                + "{\\\"title\\\":\\\"都市\\\",\\\"url\\\":\\\"/ds/{{page}}\\\"}]\"}");
        List<SourceEngine.ExploreKind> kinds = SourceEngine.exploreKinds(src);
        check("JSON 数组 null/空 url 跳过后剩 2 个分类", kinds.size() == 2);
        checkEq("JSON 数组首个有效分类", "玄幻", kinds.isEmpty() ? "" : kinds.get(0).title);
    }

    // ------------------------------------------------------------------
    // ruleExplore 回退 ruleSearch
    // ------------------------------------------------------------------

    private static void testRuleFallback() {
        BookSource noExplore = BookSource.parse("{\"bookSourceUrl\":\"https://f.example.com\","
                + "\"bookSourceName\":\"无发现规则源\","
                + "\"ruleSearch\":{\"bookList\":\"class.item\",\"name\":\"class.name\"}}");
        Map<String, String> eff1 = SourceEngine.effectiveExploreRule(noExplore);
        check("无 ruleExplore → 回退 ruleSearch",
                eff1 != null && "class.item".equals(eff1.get("bookList")));

        BookSource emptyList = BookSource.parse("{\"bookSourceUrl\":\"https://f.example.com\","
                + "\"bookSourceName\":\"空bookList源\","
                + "\"ruleExplore\":{\"name\":\"class.n\"},"
                + "\"ruleSearch\":{\"bookList\":\"class.item\"}}");
        Map<String, String> eff2 = SourceEngine.effectiveExploreRule(emptyList);
        check("ruleExplore.bookList 为空 → 回退 ruleSearch",
                eff2 != null && "class.item".equals(eff2.get("bookList")));

        BookSource hasExplore = BookSource.parse("{\"bookSourceUrl\":\"https://f.example.com\","
                + "\"bookSourceName\":\"有发现规则源\","
                + "\"ruleExplore\":{\"bookList\":\"class.exp\"},"
                + "\"ruleSearch\":{\"bookList\":\"class.item\"}}");
        Map<String, String> eff3 = SourceEngine.effectiveExploreRule(hasExplore);
        check("ruleExplore.bookList 非空 → 用 ruleExplore",
                eff3 != null && "class.exp".equals(eff3.get("bookList")));

        check("effectiveExploreRule(null) 返回 null",
                SourceEngine.effectiveExploreRule(null) == null);
    }

    // ------------------------------------------------------------------
    // kind.url 处理：后缀 / JS 形态 / 相对地址 / buildListRequest
    // ------------------------------------------------------------------

    private static void testKindUrlHandling() {
        checkEq("相对 kind.url 正常 resolve", "https://m.example.com/xh/{{page}}.html",
                SourceEngine.resolveKindUrl("https://m.example.com", "/xh/{{page}}.html"));
        checkEq("带 ,{...} 后缀只 resolve URL 部分",
                "https://m.example.com/store?page={{page}},{\"method\":\"GET\"}",
                SourceEngine.resolveKindUrl("https://m.example.com",
                        "/store?page={{page}},{\"method\":\"GET\"}"));
        checkEq("@js: kind.url 跳过 resolve", "@js:'https://x.example.com/' + page",
                SourceEngine.resolveKindUrl("https://m.example.com",
                        "@js:'https://x.example.com/' + page"));
        checkEq("<js> kind.url 跳过 resolve", "https://x.example.com/<js>page</js>",
                SourceEngine.resolveKindUrl("https://m.example.com",
                        "https://x.example.com/<js>page</js>"));

        // 真实后缀样本（磨铁）：buildListRequest 拆出 POST 与 body 里的 {{page}}
        BookSource motie = BookSource.parse("{\"bookSourceUrl\":\"http://api.motie.com\","
                + "\"bookSourceName\":\"磨铁合成源\",\"ruleSearch\":{}}");
        RuleContext ctx = new RuleContext(motie);
        ctx.baseUrl = "http://api.motie.com";
        SourceEngine.RequestSpec spec = SourceEngine.buildListRequest(
                ctx, motie, MOTIE_KIND_URL, "", 2);
        checkEq("后缀模板请求 URL 干净", "http://api.motie.com/freeapp/1/category/detail",
                spec.url);
        checkEq("后缀模板请求方法 POST", "POST", spec.method);
        checkEq("后缀模板 body 的 {{page}} 已替换",
                "pageNo=2&sortId=101&pageSize=10&finish=0&group=1&", spec.body);

        // 相对地址 + 后缀全链路：resolveKindUrl → buildListRequest
        RuleContext ctx2 = new RuleContext(motie);
        ctx2.baseUrl = "http://api.motie.com";
        String template = SourceEngine.resolveKindUrl(ctx2.baseUrl,
                "/store?page={{page}},{\"method\":\"GET\"}");
        SourceEngine.RequestSpec spec2 = SourceEngine.buildListRequest(
                ctx2, motie, template, "", 3);
        checkEq("相对+后缀全链路 URL", "http://api.motie.com/store?page=3", spec2.url);
        checkEq("相对+后缀全链路方法", "GET", spec2.method);
    }

    // ------------------------------------------------------------------
    // 真实数据：全量统计（只打印）+ 夹具解析（断言）
    // ------------------------------------------------------------------

    private static void testRealData() throws Exception {
        Path dir = Paths.get(System.getProperty("testdata.dir", "../testdata"));
        Path booksPath = dir.resolve("books.json");
        if (!Files.exists(booksPath)) {
            System.out.println("[SKIP] 真实数据不存在: " + booksPath.toAbsolutePath());
            return;
        }
        String json = new String(Files.readAllBytes(booksPath), StandardCharsets.UTF_8);
        List<BookSource> all = BookSource.parseArray(json);

        int withExploreUrl = 0;
        int formJson = 0, formJs = 0, formText = 0, formPlain = 0;
        int jsNetworkSkipped = 0;
        int withKinds = 0, totalKinds = 0;
        int noExploreRule = 0, fallbackHasList = 0;
        for (BookSource s : all) {
            String eu = s.exploreUrl == null ? "" : s.exploreUrl.trim();
            if (eu.isEmpty()) {
                continue;
            }
            withExploreUrl++;
            String lower = eu.toLowerCase();
            boolean isJs = lower.startsWith("@js:") || lower.contains("<js>");
            if (eu.startsWith("[")) {
                formJson++;
            } else if (isJs) {
                formJs++;
            } else if (eu.contains("::")) {
                formText++;
            } else {
                formPlain++;
            }
            String bl = s.ruleExplore == null ? null : s.ruleExplore.get("bookList");
            if (bl == null || bl.trim().isEmpty()) {
                noExploreRule++;
                Map<String, String> eff = SourceEngine.effectiveExploreRule(s);
                if (eff != null && eff.get("bookList") != null
                        && !eff.get("bookList").trim().isEmpty()) {
                    fallbackHasList++;
                }
            }
            if (isJs && (eu.contains("java.ajax") || eu.contains("java.connect")
                    || eu.contains("java.get(") || eu.contains("java.post"))) {
                // 联网型 JS：统计时不求值（会发真实请求、耗时不可控），单独计数
                jsNetworkSkipped++;
                continue;
            }
            List<SourceEngine.ExploreKind> kinds = SourceEngine.exploreKinds(s);
            if (!kinds.isEmpty()) {
                withKinds++;
                totalKinds += kinds.size();
            }
        }
        System.out.println("---- exploreKinds 全量统计（books.json） ----");
        System.out.println("书源总数: " + all.size());
        System.out.println("有 exploreUrl: " + withExploreUrl);
        System.out.println("形态分布: JSON数组=" + formJson + " JS=" + formJs
                + " 文本(::)=" + formText + " 普通URL=" + formPlain);
        System.out.println("JS 联网型（统计跳过求值）: " + jsNetworkSkipped);
        System.out.println("解析出分类的源数（不含 JS 联网型）: " + withKinds
                + "，分类总数: " + totalKinds);
        System.out.println("有 exploreUrl 但 ruleExplore.bookList 缺失: " + noExploreRule
                + "，其中回退 ruleSearch 后有 bookList: " + fallbackHasList);
        System.out.println("------------------------------------------");
        check("全量统计：解析出分类的源数 > 800", withKinds > 800);

        fixtureCheck(all, dir, "store-ul", "explore_shuqi.html", true);
        fixtureCheck(all, dir, "book-large", "explore_qq.html", false);
    }

    /** 用真实源的 ruleExplore 对夹具 HTML 跑 AnalyzeRule.getElements，断言条目数 >= 5。 */
    private static void fixtureCheck(List<BookSource> all, Path dir, String bookListMark,
                                       String fileName, boolean checkName) throws Exception {
        Path htmlPath = dir.resolve(fileName);
        if (!Files.exists(htmlPath)) {
            System.out.println("[SKIP] 夹具不存在: " + htmlPath.toAbsolutePath());
            return;
        }
        BookSource src = null;
        for (BookSource s : all) {
            String bl = s.ruleExplore == null ? null : s.ruleExplore.get("bookList");
            if (bl != null && bl.contains(bookListMark)) {
                src = s;
                break;
            }
        }
        check("夹具源找到（bookList 含 " + bookListMark + "）", src != null);
        if (src == null) {
            return;
        }
        String html = new String(Files.readAllBytes(htmlPath), StandardCharsets.UTF_8);
        RuleContext ctx = new RuleContext(src);
        ctx.baseUrl = src.bookSourceUrl;
        Document doc = Jsoup.parse(html, src.bookSourceUrl);
        Map<String, String> rule = SourceEngine.effectiveExploreRule(src);
        List<Object> items = AnalyzeRule.getElements(ctx, doc, rule.get("bookList"));
        System.out.println("[INFO] " + fileName + "（" + src.bookSourceName + "）解析条目: "
                + items.size());
        check(fileName + " 解析条目 >= 5", items.size() >= 5);
        if (checkName && !items.isEmpty()) {
            String name = AnalyzeRule.getString(ctx, items.get(0), rule.get("name"));
            System.out.println("[INFO] " + fileName + " 首条书名: " + name);
            check(fileName + " 首条书名非空", !name.isEmpty());
        }
    }

    // ------------------------------------------------------------------

    private static void check(String label, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("[PASS] " + label);
        } else {
            failed++;
            System.out.println("[FAIL] " + label);
        }
    }

    private static void checkEq(String label, String expected, String actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (ok) {
            passed++;
            System.out.println("[PASS] " + label);
        } else {
            failed++;
            System.out.println("[FAIL] " + label + " 期望=<" + expected + "> 实际=<" + actual + ">");
        }
    }
}
