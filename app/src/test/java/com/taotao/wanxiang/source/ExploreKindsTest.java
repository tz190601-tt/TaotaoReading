package com.taotao.wanxiang.source;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

public class ExploreKindsTest {

    private static int passed = 0;
    private static int failed = 0;

    private static final String BQG19_EXPLORE_URL =
            "@js:s=[];t=[-1,1,.476,.298,.215,.165,.131];"
                    + "push=(t,u,x,y)=>s.push({title:t,url:u,style:{layout_flexBasisPercent:x,layout_flexGrow:1}});"
                    + "[\"玄幻\",\"修真\",\"都市\",\"穿越\",\"网游\",\"科幻\",\"其他\"]"
                    + ".map((s,i)=>push(s,`/xclass/${i+1}/{{page}}.html`,t[4]));"
                    + "push(\"全本\",\"/quanben.html\",t[4]);JSON.stringify(s);";

    private static final String BAYI5_EXPLORE_URL =
            "@js:s=[];t=[-1,1,.4,.25,.2,.15,.12,.1,.08,.07];"
                    + "push=(t,u,x,y)=>s.push({title:t,url:u,style:{layout_flexBasisPercent:x,layout_flexGrow:1}});"
                    + "u=\"/yd/xclass/{{page}}/\";"
                    + "push(\"分类\",null,t[1]);push(\"全部\",u,t[4]);"
                    + "a=[\"玄幻\",\"修真\",\"都市\",\"穿越\",\"网游\",\"科幻\",\"其他\"];"
                    + "a.map((s,i)=>push(s,`/${i+1}`+u,t[4]));"
                    + "push(\"完本\",null,t[1]);push(\"全部\",\"/quanben\"+u,t[4]);"
                    + "a.map((s,i)=>push(s,`/${i+1}/quanben`+u,t[4]));JSON.stringify(s);";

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
        testExploreSamples();

        System.out.println("==================================");
        System.out.println("PASS: " + passed + "  FAIL: " + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void testRealJsSamples() {
        BookSource bqg = BookSource.parse("{\"bookSourceUrl\":\"http://m.xinbqg.info/\","
                + "\"bookSourceName\":\"笔趣阁19\",\"exploreUrl\":"
                + com.taotao.wanxiang.util.Json.stringify(BQG19_EXPLORE_URL) + "}");
        List<SourceEngine.ExploreKind> kinds = SourceEngine.exploreKinds(bqg);
        check("笔趣阁19 JS exploreUrl 解析出 8 个分类", kinds.size() == 8);
        checkEq("笔趣阁19 首分类标题", "玄幻", kinds.isEmpty() ? "" : kinds.get(0).title);
        checkEq("笔趣阁19 首分类 URL（模板字符串拼接）", "/xclass/1/{{page}}.html",
                kinds.isEmpty() ? "" : kinds.get(0).url);
        checkEq("笔趣阁19 末分类", "全本", kinds.isEmpty() ? "" : kinds.get(kinds.size() - 1).title);

        BookSource bayi = BookSource.parse("{\"bookSourceUrl\":\"https://m.bayiwxw.com\","
                + "\"bookSourceName\":\"八一中文5\",\"exploreUrl\":"
                + com.taotao.wanxiang.util.Json.stringify(BAYI5_EXPLORE_URL) + "}");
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

        BookSource single = BookSource.parse("{\"bookSourceUrl\":\"https://one.example.com\","
                + "\"bookSourceName\":\"JS单URL源\","
                + "\"exploreUrl\":\"@js:'https://one.example.com/list/{{page}}.html'\"}");
        List<SourceEngine.ExploreKind> kinds = SourceEngine.exploreKinds(single);
        check("JS 返回单个 URL → 1 个分类", kinds.size() == 1);
        checkEq("JS 单 URL 分类地址", "https://one.example.com/list/{{page}}.html",
                kinds.isEmpty() ? "" : kinds.get(0).url);
    }

    private static void testTextForms() {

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

        List<SourceEngine.ExploreKind> k2 = SourceEngine.parseKindsText(
                "日本::http://www.guoman8.cc/list/area-jp-p-{{page}}"
                        + "&&港台::http://www.guoman8.cc/list/area-tw-p-{{page}}"
                        + "&&欧美::http://www.guoman8.cc/list/area-us-p-{{page}}");
        check("&& 形态解析出 3 个分类", k2.size() == 3);
        checkEq("&& 形态第二分类标题", "港台", k2.size() < 2 ? "" : k2.get(1).title);

        List<SourceEngine.ExploreKind> k3 = SourceEngine.parseKindsText(
                "玄幻::https://www.biquge7.top/xh?page={{page}}&&\n"
                        + "修真::https://www.biquge7.top/xz?page={{page}}&&\n"
                        + "都市::https://www.biquge7.top/ds?page={{page}}&&\n");
        check("&&+换行混排解析出 3 个分类", k3.size() == 3);
        checkEq("&&+换行混排末分类标题", "都市", k3.size() < 3 ? "" : k3.get(2).title);

        List<SourceEngine.ExploreKind> k4 = SourceEngine.parseKindsText(
                "http://a.example.com/1\nhttp://a.example.com/2");
        check("纯 url 行解析出 2 个分类", k4.size() == 2);
        checkEq("纯 url 行标题缺省「全部」", "全部", k4.isEmpty() ? "" : k4.get(0).title);

        List<SourceEngine.ExploreKind> k5 = SourceEngine.parseKindsText(
                "http://a.example.com/list?x=1&&y=2");
        check("无 :: 时 URL 内 && 不误拆", k5.size() == 1);
        checkEq("无 :: 时 URL 完整保留", "http://a.example.com/list?x=1&&y=2",
                k5.isEmpty() ? "" : k5.get(0).url);

        List<SourceEngine.ExploreKind> k6 = SourceEngine.parseKindsText(
                "现代都市::" + MOTIE_KIND_URL);
        check("带后缀文本行解析出 1 个分类", k6.size() == 1);
        checkEq("带后缀 kind url 完整保留", MOTIE_KIND_URL, k6.isEmpty() ? "" : k6.get(0).url);
    }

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

        RuleContext ctx2 = new RuleContext(motie);
        ctx2.baseUrl = "http://api.motie.com";
        String template = SourceEngine.resolveKindUrl(ctx2.baseUrl,
                "/store?page={{page}},{\"method\":\"GET\"}");
        SourceEngine.RequestSpec spec2 = SourceEngine.buildListRequest(
                ctx2, motie, template, "", 3);
        checkEq("相对+后缀全链路 URL", "http://api.motie.com/store?page=3", spec2.url);
        checkEq("相对+后缀全链路方法", "GET", spec2.method);
    }

    private static void testExploreSamples() throws Exception {
        Path dir = Paths.get(System.getProperty("testdata.dir", "../testdata"));
        Path booksPath = dir.resolve("books.json");
        boolean original = Files.isRegularFile(booksPath);
        if (!original) {
            System.out.println("[OFFLINE] books.json 缺失，使用四种发现规则和两种列表结构");
            dir = dir.resolve("reader");
            booksPath = dir.resolve("explore.json");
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

                jsNetworkSkipped++;
                continue;
            }
            List<SourceEngine.ExploreKind> kinds = SourceEngine.exploreKinds(s);
            if (!kinds.isEmpty()) {
                withKinds++;
                totalKinds += kinds.size();
            }
        }
        System.out.println("---- exploreKinds " + booksPath.getFileName() + " ----");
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
        if (original) {
            check("全量统计：解析出分类的源数 > 800", withKinds > 800);
        } else {
            check("四种发现入口各一个", formJson == 1 && formJs == 1 && formText == 1 && formPlain == 1);
            check("离线分类全部命中", withKinds == 4 && totalKinds == 6 && jsNetworkSkipped == 0);
            check("两种缺失规则均回退到搜索列表", noExploreRule == 2 && fallbackHasList == 2);
        }

        fixtureCheck(all, dir, "store-ul", "explore_shuqi.html", true, original);
        fixtureCheck(all, dir, "book-large", "explore_qq.html", !original, original);
    }

    private static void fixtureCheck(List<BookSource> all, Path dir, String bookListMark,
                                       String fileName, boolean checkName, boolean original) throws Exception {
        Path htmlPath = dir.resolve(fileName);
        if (original && !Files.exists(htmlPath)) {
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
            if (!original) {
                checkEq(fileName + " 首条书名", "雨后", name);
                check(fileName + " 排除列表外的链接", items.size() == 5);
            }
        }
    }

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
