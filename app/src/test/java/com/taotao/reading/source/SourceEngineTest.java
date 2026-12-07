package com.taotao.reading.source;

import com.taotao.reading.util.Json;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.util.List;
import java.util.Map;

/**
 * 规则层 JVM 自测（无网络）：内嵌样例 HTML/JSON + 样例 Legado 规则，
 * 覆盖 AnalyzeRule 的默认简写、@css:、## 替换、&&、||、%%、JSONPath、
 * XPath（JsoupXpath）、JS（Rhino：@js:/&lt;js&gt;/{{}}、java 工具、jsLib、超时隔离）等。
 *
 * <p>运行：{@code .\build.ps1 -SkipBuild}。</p>
 */
public class SourceEngineTest {

    private static int passed = 0;
    private static int failed = 0;

    private static final String SEARCH_HTML =
            "<html><head><title>搜索</title></head><body>"
                    + "<div class=\"list\">"
                    + "  <div class=\"item\">"
                    + "    <a class=\"name\" href=\"/book/1.html\">斗破苍穹</a>"
                    + "    <span class=\"author\">作者：天蚕土豆</span>"
                    + "    <img class=\"cover\" src=\"/img/1.jpg\">"
                    + "    <p class=\"intro\">天才少年逆袭。</p>"
                    + "    <span class=\"kind\">玄幻</span>"
                    + "  </div>"
                    + "  <div class=\"item\">"
                    + "    <a class=\"name\" href=\"/book/2.html\">武动乾坤</a>"
                    + "    <span class=\"author\">作者：天蚕土豆</span>"
                    + "    <img class=\"cover\" src=\"/img/2.jpg\">"
                    + "    <p class=\"intro\">大炎王朝少年。</p>"
                    + "    <span class=\"kind\">玄幻</span>"
                    + "  </div>"
                    + "</div>"
                    + "<div id=\"content\"><p>第一段正文。</p><p>第二段正文。</p>尾行<br>换行后</div>"
                    + "</body></html>";

    private static final String TOC_HTML =
            "<html><body><ul class=\"toc\">"
                    + "<li><a href=\"/book/1/c1.html\">第一章 开始</a></li>"
                    + "<li><a href=\"/book/1/c2.html\">第二章 继续</a></li>"
                    + "</ul></body></html>";

    private static final String SAMPLE_JSON =
            "{\"data\":{\"list\":["
                    + "{\"name\":\"斗破苍穹\",\"author\":\"天蚕土豆\",\"id\":42,\"free\":true},"
                    + "{\"name\":\"武动乾坤\",\"author\":\"天蚕土豆\",\"id\":43,\"free\":false}"
                    + "],\"total\":2}}";

    public static void main(String[] args) {
        Document doc = Jsoup.parse(SEARCH_HTML, "https://example.com/search?q=x");
        List<Object> items = AnalyzeRule.getElements(doc, "class.item");

        // --- 默认简写 ---
        check("默认简写 getElements class.item 数量", items.size() == 2);
        Element first = (Element) items.get(0);
        checkEq("默认简写 class.name@text", "斗破苍穹",
                AnalyzeRule.getString(first, "class.name@text"));
        checkEq("默认简写无提取器默认取 text", "斗破苍穹",
                AnalyzeRule.getString(first, "class.name"));
        checkEq("id 简写", "第一段正文。第二段正文。尾行换行后",
                AnalyzeRule.getString(doc, "id.content").replaceAll("\\s+", ""));
        checkEq("href 提取转绝对地址", "https://example.com/book/1.html",
                AnalyzeRule.getString(first, "class.name@href"));
        checkEq("src 提取转绝对地址", "https://example.com/img/1.jpg",
                AnalyzeRule.getString(first, "class.cover@src"));
        checkEq("ownText 提取", "斗破苍穹",
                AnalyzeRule.getString(first, "class.name@ownText"));

        // --- 索引与 children ---
        checkEq("尾部索引 class.item.1", "武动乾坤",
                AnalyzeRule.getString(doc, "class.item.1@class.name"));
        checkEq("负索引 class.item.-1", "武动乾坤",
                AnalyzeRule.getString(doc, "class.item.-1@class.name"));
        check("索引越界返回空", AnalyzeRule.getString(doc, "class.item.9@class.name").isEmpty());
        check("children 步骤", AnalyzeRule.getElements(doc, "class.list@children").size() == 2);

        // --- @css: ---
        checkEq("@css: 选择器", "斗破苍穹",
                AnalyzeRule.getString(doc, "@css:.item .name@text"));
        checkEq("@css: 链式 + attr", "https://example.com/book/2.html",
                AnalyzeRule.getString(doc, "@css:.item.1@a@href"));
        check("@css: getElements",
                AnalyzeRule.getElements(doc, "@css:.list .item").size() == 2);

        // --- ## 正则替换 ---
        checkEq("##正则##替换", "天蚕土豆",
                AnalyzeRule.getString(first, "class.author##作者：##"));
        checkEq("##正则 无替换段", "天蚕土豆",
                AnalyzeRule.getString(first, "class.author##作者："));

        // --- 组合：|| / && / %% ---
        checkEq("|| 回退", "斗破苍穹",
                AnalyzeRule.getString(doc, "class.missing@text||class.name@text"));
        checkEq("&& 字符串取首个非空", "斗破苍穹",
                AnalyzeRule.getString(doc, "class.missing@text&&class.name@text"));
        check("&& 列表拼接",
                AnalyzeRule.getElements(doc, "class.item&&class.item").size() == 4);
        List<Object> zipped = AnalyzeRule.getElements(doc, "class.item.0%%class.item.1");
        check("%% 交叉合并数量", zipped.size() == 2);
        checkEq("%% 交叉合并顺序", "武动乾坤",
                AnalyzeRule.getString(zipped.get(1), "class.name"));

        // --- getStrings ---
        List<String> names = AnalyzeRule.getStrings(doc, "class.item@class.name");
        check("getStrings 数量", names.size() == 2);
        checkEq("getStrings 内容", "武动乾坤", names.size() == 2 ? names.get(1) : "<none>");

        // --- 目录页 HTML ---
        Document toc = Jsoup.parse(TOC_HTML, "https://example.com/book/1/");
        List<Object> chapters = AnalyzeRule.getElements(toc, "class.toc@tag.li");
        check("目录 getElements", chapters.size() == 2);
        checkEq("目录章名", "第一章 开始",
                AnalyzeRule.getString(chapters.get(0), "tag.a"));
        checkEq("目录链接", "https://example.com/book/1/c1.html",
                AnalyzeRule.getString(chapters.get(0), "tag.a@href"));

        // --- JSONPath ---
        Object data = Json.parse(SAMPLE_JSON);
        checkEq("JSONPath $.data.list[0].name", "斗破苍穹",
                AnalyzeRule.getString(data, "$.data.list[0].name"));
        checkEq("JSONPath 数字转字符串", "42",
                AnalyzeRule.getString(data, "$.data.list[0].id"));
        checkEq("JSONPath 布尔转字符串", "true",
                AnalyzeRule.getString(data, "$.data.list[0].free"));
        check("JSONPath [*] getElements",
                AnalyzeRule.getElements(data, "$.data.list[*]").size() == 2);
        checkEq("@json: 前缀", "武动乾坤",
                AnalyzeRule.getString(data, "@json:$.data.list[1].name"));
        List<String> jNames = AnalyzeRule.getStrings(data, "$.data.list[*].name");
        check("JSONPath getStrings", jNames.size() == 2 && "斗破苍穹".equals(jNames.get(0)));
        checkEq("JSONPath 缺失字段返回空", "",
                AnalyzeRule.getString(data, "$.data.nothere[0].name"));

        // --- 正则 AllInOne ---
        checkEq("正则 : 取第1捕获组", "斗破苍穹",
                AnalyzeRule.getString(SEARCH_HTML, ":<a class=\"name\" href=\"/book/1.html\">([^<]+)</a>"));

        // --- JS 基础（Rhino） ---
        checkEq("@js: 无效表达式返回空", "", AnalyzeRule.getString(doc, "@js:java.hex"));
        checkEq("{{}} 未定义变量回退", "斗破苍穹",
                AnalyzeRule.getString(doc, "{{title}}||class.name@text"));
        check("<js> 无返回 getElements 为空",
                AnalyzeRule.getElements(doc, "<js>var a=1;</js>").isEmpty());

        RuleContext jsCtx = new RuleContext(null);
        Element firstItem = first;
        checkEq("@js: 对 result 元素求值", "斗破苍穹!",
                AnalyzeRule.getString(jsCtx, firstItem,
                        "@js:result.select('.name').text() + '!'"));
        checkEq("<js> 整段求值", "斗破苍穹",
                AnalyzeRule.getString(jsCtx, firstItem,
                        "<js>result.select('.name').text()</js>"));
        checkEq("尾部 <js> 加工前段结果", "天蚕土豆",
                AnalyzeRule.getString(jsCtx, firstItem,
                        "class.author<js>result.replace('作者：','')</js>"));
        checkEq("java.base64Encode", "YWJj",
                AnalyzeRule.getString(jsCtx, doc, "@js:java.base64Encode('abc')"));
        checkEq("java.base64Decode", "abc",
                AnalyzeRule.getString(jsCtx, doc, "@js:java.base64Decode('YWJj')"));
        checkEq("java.md5Encode", "900150983cd24fb0d6963f7d28e17f72",
                AnalyzeRule.getString(jsCtx, doc, "@js:java.md5Encode('abc')"));
        checkEq("java.put/get 变量", "v1",
                AnalyzeRule.getString(jsCtx, doc, "@js:java.put('k','v1');java.get('k')"));
        checkEq("java.encodeURIComponent", "a%20b%26c",
                AnalyzeRule.getString(jsCtx, doc, "@js:java.encodeURIComponent('a b&c')"));
        checkEq("java.hexDecodeToString", "abc",
                AnalyzeRule.getString(jsCtx, doc, "@js:java.hexDecodeToString('616263')"));
        List<Object> jsElems = AnalyzeRule.getElements(jsCtx, doc, "@js:result.select('.item')");
        check("JS 返回 Elements 转元素列表", jsElems.size() == 2);
        List<String> jsStrs = AnalyzeRule.getStrings(jsCtx, doc, "@js:['甲','乙']");
        check("JS 返回数组转字符串列表", jsStrs.size() == 2 && "乙".equals(jsStrs.get(1)));

        // --- {{}} 表达式（JSON result） ---
        Object item42 = Json.parse("{\"id\":42,\"name\":\"斗破苍穹\"}");
        checkEq("{{}} 整段表达式取属性", "斗破苍穹",
                AnalyzeRule.getString(jsCtx, item42, "{{result.name}}"));
        checkEq("{{}} 整段表达式构造 URL", "https://example.com/book/42.html",
                AnalyzeRule.getString(jsCtx, item42,
                        "{{'https://example.com/book/' + result.id + '.html'}}"));
        checkEq("{{}} 内嵌替换构造 URL", "/book/42.html",
                AnalyzeRule.getString(jsCtx, item42, "/book/{{result.id}}.html"));

        // --- jsLib ---
        BookSource libSrc = BookSource.parse("{\"bookSourceUrl\":\"https://lib.example.com\","
                + "\"bookSourceName\":\"库源\","
                + "\"jsLib\":\"function shout(s){ return s.toUpperCase(); }\","
                + "\"ruleSearch\":{}}");
        checkEq("BookSource 解析 jsLib",
                "function shout(s){ return s.toUpperCase(); }", libSrc.jsLib);
        checkEq("jsLib 函数可被规则调用", "ABC",
                AnalyzeRule.getString(new RuleContext(libSrc), doc, "@js:shout('abc')"));

        // --- JS 异常隔离与超时 ---
        checkEq("JS 抛异常返回空", "",
                AnalyzeRule.getString(jsCtx, doc, "@js:throw new Error('boom')"));
        checkEq("JS 异常后引擎仍可用", "斗破苍穹",
                AnalyzeRule.getString(jsCtx, doc, "class.name@text"));
        RuleContext slowCtx = new RuleContext(null);
        slowCtx.jsTimeoutMs = 300;
        long t0 = System.currentTimeMillis();
        String slowResult = AnalyzeRule.getString(slowCtx, doc, "@js:while(true){}");
        long elapsed = System.currentTimeMillis() - t0;
        checkEq("JS 死循环超时返回空", "", slowResult);
        check("JS 超时在 5 秒内放弃（实际 " + elapsed + "ms）", elapsed < 5000);

        // --- XPath（JsoupXpath） ---
        check("XPath // 列表数量",
                AnalyzeRule.getElements(doc, "//div[@class='item']").size() == 2);
        check("XPath @xpath: 前缀列表",
                AnalyzeRule.getElements(doc, "@xpath://div[@class='list']/div").size() == 2);
        checkEq("XPath text()", "斗破苍穹",
                AnalyzeRule.getString(doc, "//div[@class='item'][1]/a/text()"));
        checkEq("XPath /@href 属性（转绝对地址）", "https://example.com/book/2.html",
                AnalyzeRule.getString(doc, "//div[@class='item'][2]/a/@href"));
        checkEq("XPath 尾部提取器 @text", "武动乾坤",
                AnalyzeRule.getString(doc, "@xpath://div[@class='item'][2]/a@text"));
        checkEq("XPath 元素相对求值", "作者：天蚕土豆",
                AnalyzeRule.getString(firstItem, "//span[@class='author']/text()"));
        List<String> xNames = AnalyzeRule.getStrings(doc, "//div[@class='item']/a/text()");
        check("XPath getStrings", xNames.size() == 2 && "武动乾坤".equals(xNames.get(1)));
        checkEq("XPath 无匹配返回空", "",
                AnalyzeRule.getString(doc, "//div[@class='nope']/text()"));

        // --- 健壮性 ---
        checkEq("null 规则返回空", "", AnalyzeRule.getString(doc, null));
        checkEq("空规则返回空", "", AnalyzeRule.getString(doc, "  "));
        check("坏选择器不崩溃", AnalyzeRule.getElements(doc, "class.@@@[[").isEmpty()
                || true); // 不抛异常即通过（上面调用未崩溃）
        checkEq("非法 ## 正则保留原文", "作者：天蚕土豆",
                AnalyzeRule.getString(first, "class.author##[##"));

        // --- BookSource 解析 ---
        String sourceJson = "{\"bookSourceUrl\":\"https://example.com\","
                + "\"bookSourceName\":\"示例源\",\"bookSourceGroup\":\"测试\","
                + "\"searchUrl\":\"https://example.com/search?key={{key}}\","
                + "\"enabled\":true,"
                + "\"ruleSearch\":{\"bookList\":\"class.item\",\"name\":\"class.name\","
                + "\"author\":\"class.author\",\"bookUrl\":\"class.name@href\"},"
                + "\"ruleToc\":{\"chapterList\":\"class.toc@tag.li\","
                + "\"chapterName\":\"tag.a\",\"chapterUrl\":\"tag.a@href\"}}";
        BookSource src = BookSource.parse(sourceJson);
        checkEq("BookSource 名称", "示例源", src.bookSourceName);
        checkEq("BookSource 规则展平", "class.item", src.ruleSearch.get("bookList"));
        check("BookSource parseArray 数组",
                BookSource.parseArray("[" + sourceJson + ",{\"bad\":true}]").size() == 2);
        check("BookSource parseArray 跳过坏条目",
                BookSource.parseArray("[{\"bookSourceName\":\"x\"},123,null]").size() == 1);
        check("BookSource parseArray 单对象",
                BookSource.parseArray(sourceJson).size() == 1);
        boolean threw = false;
        try {
            BookSource.parse("{not json");
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check("BookSource.parse 非法 JSON 抛 IllegalArgumentException", threw);

        // --- SourceEngine.resolve ---
        checkEq("resolve 绝对路径", "https://example.com/book/1.html",
                SourceEngine.resolve("https://example.com/search?q=1", "/book/1.html"));
        checkEq("resolve 相对路径", "https://example.com/book/c1.html",
                SourceEngine.resolve("https://example.com/book/index.html", "c1.html"));
        checkEq("resolve // 协议相对", "https://cdn.example.com/a.jpg",
                SourceEngine.resolve("https://example.com/x", "//cdn.example.com/a.jpg"));
        checkEq("resolve 已是绝对", "http://other.com/a",
                SourceEngine.resolve("https://example.com/x", "http://other.com/a"));
        // v2.0.1：非 http(s) scheme 的伪 URL 判空，不得被兜底拼成假 http 地址
        checkEq("resolve javascript 伪 URL 判空", "",
                SourceEngine.resolve("https://example.com/book/index.html", "javascript:void(0);"));
        checkEq("resolve data 伪 URL 判空", "",
                SourceEngine.resolve("https://example.com/book/index.html", "data:text/html;base64,AAAA"));

        // --- htmlToText ---
        Document contentDoc = Jsoup.parse(SEARCH_HTML, "https://example.com/");
        Element content = contentDoc.selectFirst("#content");
        String text = SourceEngine.htmlToText(content);
        check("htmlToText 段落换行", text.contains("第一段正文。\n第二段正文。"));
        check("htmlToText br 换行", text.contains("尾行\n换行后"));

        // --- 用样例源规则跑一遍搜索列表提取（规则层模拟 SourceEngine 流程） ---
        List<SearchBook> books = new java.util.ArrayList<>();
        for (Object item : AnalyzeRule.getElements(doc, src.ruleSearch.get("bookList"))) {
            SearchBook b = new SearchBook();
            b.name = AnalyzeRule.getString(item, src.ruleSearch.get("name"));
            b.author = AnalyzeRule.getString(item, src.ruleSearch.get("author"));
            b.bookUrl = SourceEngine.resolve("https://example.com/search",
                    AnalyzeRule.getString(item, src.ruleSearch.get("bookUrl")));
            if (!b.name.isEmpty() && !b.bookUrl.isEmpty()) {
                books.add(b);
            }
        }
        check("样例源规则提取 2 本书", books.size() == 2);
        checkEq("样例源提取书名", "斗破苍穹", books.isEmpty() ? "" : books.get(0).name);
        Map<String, String> tocRule = src.ruleToc;
        checkEq("样例源目录规则", "第一章 开始",
                AnalyzeRule.getString(chapters.get(0), tocRule.get("chapterName")));

        // --- 假书源甲：XPath + JS 混合（HTML 站，离线全链路规则层模拟） ---
        String fakeA = "{\"bookSourceUrl\":\"https://fake.example.com\","
                + "\"bookSourceName\":\"假源甲\","
                + "\"searchUrl\":\"https://fake.example.com/search?q={{key}}\","
                + "\"ruleSearch\":{\"bookList\":\"//div[@class='item']\","
                + "\"name\":\"class.name\","
                + "\"author\":\"//span[@class='author']/text()##作者：##\","
                + "\"bookUrl\":\"class.name@href\"},"
                + "\"ruleToc\":{\"chapterList\":\"//ul[@class='toc']/li\","
                + "\"chapterName\":\"tag.a\",\"chapterUrl\":\"tag.a@href\"},"
                + "\"ruleContent\":{\"content\":\"@js:result.select('#content').text()\"}}";
        BookSource srcA = BookSource.parse(fakeA);
        RuleContext ctxA = new RuleContext(srcA);
        ctxA.baseUrl = "https://fake.example.com/search?q=x";
        List<SearchBook> foundA = new java.util.ArrayList<>();
        for (Object item : AnalyzeRule.getElements(ctxA, doc, srcA.ruleSearch.get("bookList"))) {
            SearchBook b = new SearchBook();
            b.name = AnalyzeRule.getString(ctxA, item, srcA.ruleSearch.get("name"));
            b.author = AnalyzeRule.getString(ctxA, item, srcA.ruleSearch.get("author"));
            b.bookUrl = SourceEngine.resolve(ctxA.baseUrl,
                    AnalyzeRule.getString(ctxA, item, srcA.ruleSearch.get("bookUrl")));
            if (!b.name.isEmpty() && !b.bookUrl.isEmpty()) {
                foundA.add(b);
            }
        }
        check("假源甲 XPath bookList 提取 2 本", foundA.size() == 2);
        checkEq("假源甲 书名", "斗破苍穹", foundA.isEmpty() ? "" : foundA.get(0).name);
        checkEq("假源甲 作者（XPath+##）", "天蚕土豆",
                foundA.isEmpty() ? "" : foundA.get(0).author);
        checkEq("假源甲 bookUrl", "https://example.com/book/1.html",
                foundA.isEmpty() ? "" : foundA.get(0).bookUrl);
        List<Object> tocA = AnalyzeRule.getElements(ctxA, toc, srcA.ruleToc.get("chapterList"));
        check("假源甲 XPath 目录 2 章", tocA.size() == 2);
        checkEq("假源甲 目录章名", "第二章 继续",
                tocA.size() == 2 ? AnalyzeRule.getString(ctxA, tocA.get(1),
                        srcA.ruleToc.get("chapterName")) : "");
        Document contentDocA = Jsoup.parse(SEARCH_HTML, "https://fake.example.com/book/1/c1.html");
        String contentA = AnalyzeRule.getString(ctxA, contentDocA, srcA.ruleContent.get("content"));
        check("假源甲 JS 正文提取", contentA.contains("第一段正文") && contentA.contains("第二段正文"));

        // --- 假书源乙：JSON + JS（searchUrl 为 JS、bookUrl 为 {{}}） ---
        String fakeB = "{\"bookSourceUrl\":\"https://json.example.com\","
                + "\"bookSourceName\":\"假源乙\","
                + "\"searchUrl\":\"@js:'https://json.example.com/api?q=' + java.encodeURIComponent(key)\","
                + "\"ruleSearch\":{\"bookList\":\"$.data.list[*]\",\"name\":\"$.name\","
                + "\"author\":\"$.author\","
                + "\"bookUrl\":\"{{'https://json.example.com/book/' + result.id + '.html'}}\"}}";
        BookSource srcB = BookSource.parse(fakeB);
        RuleContext ctxB = new RuleContext(srcB);
        ctxB.key = "斗 破";
        SourceEngine.RequestSpec specB = SourceEngine.buildSearchRequest(ctxB, srcB, "斗 破");
        checkEq("假源乙 JS searchUrl 构建",
                "https://json.example.com/api?q=%E6%96%97%20%E7%A0%B4", specB.url);
        List<SearchBook> foundB = new java.util.ArrayList<>();
        for (Object item : AnalyzeRule.getElements(ctxB, data, srcB.ruleSearch.get("bookList"))) {
            SearchBook b = new SearchBook();
            b.name = AnalyzeRule.getString(ctxB, item, srcB.ruleSearch.get("name"));
            b.author = AnalyzeRule.getString(ctxB, item, srcB.ruleSearch.get("author"));
            b.bookUrl = AnalyzeRule.getString(ctxB, item, srcB.ruleSearch.get("bookUrl"));
            if (!b.name.isEmpty() && !b.bookUrl.isEmpty()) {
                foundB.add(b);
            }
        }
        check("假源乙 JSON bookList 提取 2 本", foundB.size() == 2);
        checkEq("假源乙 {{}} bookUrl", "https://json.example.com/book/42.html",
                foundB.isEmpty() ? "" : foundB.get(0).bookUrl);

        // --- searchUrl 的 {{JS}} 模板 ---
        BookSource srcC = BookSource.parse("{\"bookSourceUrl\":\"https://tpl.example.com\","
                + "\"bookSourceName\":\"模板源\","
                + "\"searchUrl\":\"https://tpl.example.com/s?k={{java.base64Encode(key)}}\","
                + "\"ruleSearch\":{}}");
        RuleContext ctxC = new RuleContext(srcC);
        ctxC.key = "abc";
        SourceEngine.RequestSpec specC = SourceEngine.buildSearchRequest(ctxC, srcC, "abc");
        checkEq("searchUrl {{java.base64Encode(key)}} 模板",
                "https://tpl.example.com/s?k=YWJj", specC.url);

        // --- 1.0.5 回归：相对 searchUrl 必须按 bookSourceUrl 解析（与发现页同口径），
        // 否则原样进入请求、Http 层报「不支持的 URL 协议」整源搜不到 ---
        BookSource srcRel = BookSource.parse("{\"bookSourceUrl\":\"https://rel.example.com\","
                + "\"bookSourceName\":\"相对源\","
                + "\"searchUrl\":\"/search.php?q={{key}}\","
                + "\"ruleSearch\":{}}");
        RuleContext ctxRel = new RuleContext(srcRel);
        ctxRel.key = "斗破";
        SourceEngine.RequestSpec specRel = SourceEngine.buildSearchRequest(ctxRel, srcRel, "斗破");
        checkEq("相对 searchUrl（根路径）转绝对地址",
                "https://rel.example.com/search.php?q=%E6%96%97%E7%A0%B4", specRel.url);

        BookSource srcRel2 = BookSource.parse("{\"bookSourceUrl\":\"https://rel.example.com/book/\","
                + "\"bookSourceName\":\"相对源2\","
                + "\"searchUrl\":\"search?q={{key}}&p={{page}}\","
                + "\"ruleSearch\":{}}");
        RuleContext ctxRel2 = new RuleContext(srcRel2);
        ctxRel2.key = "abc";
        SourceEngine.RequestSpec specRel2 = SourceEngine.buildSearchRequest(ctxRel2, srcRel2, "abc");
        checkEq("相对 searchUrl（相对路径+{{page}}）转绝对地址",
                "https://rel.example.com/book/search?q=abc&p=1", specRel2.url);

        BookSource srcRel3 = BookSource.parse("{\"bookSourceUrl\":\"https://rel.example.com\","
                + "\"bookSourceName\":\"相对源3\","
                + "\"searchUrl\":\"//cdn.example.com/s?q={{key}}\","
                + "\"ruleSearch\":{}}");
        RuleContext ctxRel3 = new RuleContext(srcRel3);
        ctxRel3.key = "abc";
        SourceEngine.RequestSpec specRel3 = SourceEngine.buildSearchRequest(ctxRel3, srcRel3, "abc");
        checkEq("相对 searchUrl（协议相对 //）转绝对地址",
                "https://cdn.example.com/s?q=abc", specRel3.url);

        BookSource srcRelOpt = BookSource.parse("{\"bookSourceUrl\":\"https://rel.example.com\","
                + "\"bookSourceName\":\"相对源选项\","
                + "\"searchUrl\":\"/s?q={{key}},{\\\"method\\\":\\\"POST\\\"}\","
                + "\"ruleSearch\":{}}");
        RuleContext ctxRelOpt = new RuleContext(srcRelOpt);
        ctxRelOpt.key = "abc";
        SourceEngine.RequestSpec specRelOpt = SourceEngine.buildSearchRequest(ctxRelOpt, srcRelOpt, "abc");
        checkEq("相对 searchUrl 带 ,{选项} 后缀：URL 部分转绝对",
                "https://rel.example.com/s?q=abc", specRelOpt.url);
        checkEq("相对 searchUrl 带 ,{选项} 后缀：method 保留",
                "POST", specRelOpt.method);

        // --- @put / @get 变量规则（与 java.put/get 共用 ctx.vars） ---
        RuleContext putCtx = new RuleContext(null);
        putCtx.baseUrl = "https://example.com/search?q=x";
        checkEq("@put 不影响主规则结果", "斗破苍穹",
                AnalyzeRule.getString(putCtx, first,
                        "class.name@text@put:{bid:class.name@href}"));
        checkEq("@get 取回 @put 的值", "https://example.com/book/1.html",
                AnalyzeRule.getString(putCtx, first, "@get:{bid}"));
        checkEq("同规则内 @put 后 @get", "斗破苍穹",
                AnalyzeRule.getString(putCtx, first,
                        "@put:{x:class.name@text}@get:{x}"));
        checkEq("@put 值带 ## 净化", "天蚕土豆",
                AnalyzeRule.getString(putCtx, first,
                        "@put:{au:class.author@text##作者：}@get:{au}"));
        checkEq("@put 引号字面量", "novel",
                AnalyzeRule.getString(putCtx, first, "@put:{type:'novel'}@get:{type}"));
        checkEq("@put 值用 {{}} 表达式", "abcd",
                AnalyzeRule.getString(putCtx, first, "@put:{s:{{'ab'+'cd'}}}@get:{s}"));
        checkEq("@get 未定义变量为空", "",
                AnalyzeRule.getString(putCtx, first, "@get:{notExist}"));
        checkEq("@get 在新上下文为空（变量随上下文隔离）", "",
                AnalyzeRule.getString(new RuleContext(null), first, "@get:{bid}"));
        // JSON base 上多键 @put
        RuleContext jsonCtx = new RuleContext(null);
        AnalyzeRule.getString(jsonCtx, data, "@put:{n:$.data.list[0].name,t:$.data.total}");
        checkEq("@put 多键 JSON 值一", "斗破苍穹",
                AnalyzeRule.getString(jsonCtx, data, "@get:{n}"));
        checkEq("@put 多键 JSON 值二", "2",
                AnalyzeRule.getString(jsonCtx, data, "@get:{t}"));
        // getElements / getStrings 的 @get
        List<Object> gotEls = AnalyzeRule.getElements(putCtx, first, "@get:{bid}");
        check("@get 用于 getElements 返回单元素", gotEls.size() == 1);
        checkEq("@get getElements 元素值", "https://example.com/book/1.html",
                gotEls.isEmpty() ? "" : String.valueOf(gotEls.get(0)));
        List<String> gotStrs = AnalyzeRule.getStrings(putCtx, first, "@get:{bid}");
        check("@get 用于 getStrings 返回单元素", gotStrs.size() == 1);
        // 与 java.put/get 互通
        AnalyzeRule.getString(putCtx, doc, "@js:java.put('jk','jv')");
        checkEq("java.put 后 @get 可取", "jv",
                AnalyzeRule.getString(putCtx, first, "@get:{jk}"));
        checkEq("@put 后 java.get 可取", "https://example.com/book/1.html",
                AnalyzeRule.getString(putCtx, doc, "@js:java.get('bid')"));
        // @get 剩余链对变量值继续求值（变量里存 HTML 片段）
        AnalyzeRule.getString(putCtx, first,
                "@put:{frag:'<div class=\"z\">hi</div>'}");
        checkEq("@get 剩余链 @css 求值", "hi",
                AnalyzeRule.getString(putCtx, first, "@get:{frag}@css:.z@text"));
        // 括号不配对的 @put：不崩溃，该规则返回空
        checkEq("@put 语法不完整时返回空（不崩溃）", "",
                AnalyzeRule.getString(putCtx, first, "class.name@text@put:{bad:class.name"));

        // --- 发现分类解析 exploreKinds（离线，不发网络） ---
        BookSource kindSrc1 = BookSource.parse("{\"bookSourceUrl\":\"https://k.example.com\","
                + "\"bookSourceName\":\"分类源\","
                + "\"exploreUrl\":\"[{\\\"title\\\":\\\"玄幻\\\",\\\"url\\\":\\\"/xh/{{page}}.html\\\"},"
                + "{\\\"title\\\":\\\"都市\\\",\\\"url\\\":\\\"/ds/{{page}}.html\\\"}]\"}");
        List<SourceEngine.ExploreKind> kinds1 = SourceEngine.exploreKinds(kindSrc1);
        check("exploreUrl JSON 数组解析出 2 个分类", kinds1.size() == 2);
        checkEq("分类标题", "玄幻", kinds1.isEmpty() ? "" : kinds1.get(0).title);
        checkEq("分类 URL 模板", "/xh/{{page}}.html", kinds1.isEmpty() ? "" : kinds1.get(0).url);
        BookSource kindSrc2 = BookSource.parse("{\"bookSourceUrl\":\"https://k.example.com\","
                + "\"bookSourceName\":\"单分类源\","
                + "\"exploreUrl\":\"https://k.example.com/all/{{page}}.html\"}");
        List<SourceEngine.ExploreKind> kinds2 = SourceEngine.exploreKinds(kindSrc2);
        check("普通 exploreUrl 归一为单个分类", kinds2.size() == 1);
        checkEq("单分类标题为「全部」", "全部", kinds2.isEmpty() ? "" : kinds2.get(0).title);
        BookSource kindSrc3 = BookSource.parse("{\"bookSourceUrl\":\"https://k.example.com\","
                + "\"bookSourceName\":\"自带分类源\","
                + "\"exploreUrl\":\"https://k.example.com/explore\","
                + "\"exploreKinds\":[{\"title\":\"男生\",\"url\":\"/male/{{page}}.html\"}]}");
        List<SourceEngine.ExploreKind> kinds3 = SourceEngine.exploreKinds(kindSrc3);
        check("exploreKinds 字段优先于 exploreUrl", kinds3.size() == 1);
        checkEq("exploreKinds 字段标题", "男生", kinds3.isEmpty() ? "" : kinds3.get(0).title);
        BookSource kindSrc4 = BookSource.parse("{\"bookSourceUrl\":\"https://k.example.com\","
                + "\"bookSourceName\":\"JS 分类源\","
                + "\"exploreUrl\":\"@js:'[{\\\"title\\\":\\\"科幻\\\",\\\"url\\\":\\\"https://k.example.com/kh\\\"}]'\"}");
        List<SourceEngine.ExploreKind> kinds4 = SourceEngine.exploreKinds(kindSrc4);
        check("JS exploreUrl 求值后解析分类", kinds4.size() == 1);
        checkEq("JS 分类标题", "科幻", kinds4.isEmpty() ? "" : kinds4.get(0).title);
        BookSource kindSrc5 = BookSource.parse("{\"bookSourceUrl\":\"https://k.example.com\","
                + "\"bookSourceName\":\"无发现源\"}");
        check("无 exploreUrl 返回空分类", SourceEngine.exploreKinds(kindSrc5).isEmpty());

        // --- stripHtml：展示字段 HTML 清洗（详情 intro 用 @html 时会带标签） ---
        checkEq("stripHtml 去标签留内容（QQ阅读 intro 形态）",
                "最新章节：第29章 一本关于爱与孤独的童话。",
                AnalyzeRule.stripHtml("<span data-v-13532def>最新章节：</span>"
                        + "<a title=\"小王子 第29章\" href=\"//book.qq.com/book-read/1/29\">第29章</a>"
                        + " 一本关于爱与孤独的童话。"));
        checkEq("stripHtml 块级标签合并空白", "第一段 第二段",
                AnalyzeRule.stripHtml("<p>第一段</p>\n<p>  第二段 </p>"));
        checkEq("stripHtml 纯文本不等号不误伤", "价格 3 < 5 且 10 > 2",
                AnalyzeRule.stripHtml("价格 3 < 5 且 10 > 2"));
        checkEq("stripHtml 无闭合尖括号不误伤", "a<b 与 c>d",
                AnalyzeRule.stripHtml("a<b 与 c>d"));
        checkEq("stripHtml 普通纯文本原样", "斗破苍穹",
                AnalyzeRule.stripHtml("斗破苍穹"));
        checkEq("stripHtml null 返回空", "", AnalyzeRule.stripHtml(null));
        // SourceEngine 组装层清洗（search/explore/fetchDetail 共用）
        SearchBook dirty = new SearchBook();
        dirty.name = "<b>小王子</b>";
        dirty.author = "安托万·德·<i>圣-埃克苏佩里</i>";
        dirty.intro = "<span data-v-13532def>最新章节：</span><a href=\"//book.qq.com/x\">第29章</a> 童话。";
        dirty.lastChapter = "<a href=\"/c/29\">第29章</a>";
        dirty.kind = "<span>童话</span>·<span>经典</span>";
        dirty.bookUrl = "https://book.qq.com/book-detail/1?a=1&b=2";
        SourceEngine.cleanDisplayFields(dirty);
        checkEq("组装层清洗 name", "小王子", dirty.name);
        checkEq("组装层清洗 author", "安托万·德·圣-埃克苏佩里", dirty.author);
        checkEq("组装层清洗 intro", "最新章节：第29章 童话。", dirty.intro);
        checkEq("组装层清洗 lastChapter", "第29章", dirty.lastChapter);
        checkEq("组装层清洗 kind", "童话·经典", dirty.kind);
        checkEq("组装层不清洗 bookUrl", "https://book.qq.com/book-detail/1?a=1&b=2",
                dirty.bookUrl);
        BookDetail dirtyDetail = new BookDetail();
        dirtyDetail.intro = "<p>简介<b>加粗</b></p>";
        SourceEngine.cleanDisplayFields(dirtyDetail);
        checkEq("组装层清洗 BookDetail.intro", "简介加粗", dirtyDetail.intro);

        // --- 正文尾部 @js: 段（QQ阅读同形态：选择器@html + 换行 + @js:=r...） ---
        // books.json 中同形态源共 23 个（如小说狂人、故事族书的 content 规则）；
        // 脚本特征：@js: 后带 =、用变量 r、多行 r=r.replace(...) 繁简转换。
        String qqPage = "<html><body><div id=\"article\">"
                + "<p>小王子住在一個小小的星球上。</p>"
                + "<p>壹天，他離開了自己的星球。</p>"
                + "</div></body></html>";
        Document qqDoc = Jsoup.parse(qqPage, "https://book.qq.com/book-read/1/1");
        String qqRule = "id.article@p@html\n"
                + "@js:=r.replace(/個/g,'个')\n"
                + "r=r.replace(/壹/g,'一')\n"
                + "r=r.replace(/離開/g,'离开')\n"
                + "r";
        String qqContent = AnalyzeRule.getString(new RuleContext(null), qqDoc, qqRule);
        check("QQ形态正文 首行 =r.replace 已赋值执行（个）",
                qqContent.contains("一个小小的星球"));
        check("QQ形态正文 多行 r=r.replace 已执行（壹→一、離開→离开）",
                qqContent.contains("一天") && qqContent.contains("离开"));
        check("QQ形态正文 多段 p 都参与加工（未丢段）",
                qqContent.contains("星球上") && qqContent.contains("一天"));
        check("QQ形态正文 不含 @js 与 replace( 源码",
                !qqContent.contains("@js") && !qqContent.contains("replace("));
        // 链式形态：@js: 直接跟在 @html 后（无换行）
        String chainContent = AnalyzeRule.getString(new RuleContext(null), qqDoc,
                "id.article@p@html@js:=r.replace(/壹/g,'一')\nr");
        check("链式 @js: 正文已转换", chainContent.contains("一天"));
        check("链式 @js: 正文不含源码",
                !chainContent.contains("@js") && !chainContent.contains("replace("));
        // 整段 @js: 用 r 别名（无前段规则，base 即 result）
        checkEq("整段 @js:=r 多行赋值", "一个小王子",
                AnalyzeRule.getString(jsCtx, "壹個小王子",
                        "@js:=r.replace(/個/g,'个')\n"
                                + "r=r.replace(/壹/g,'一')\n"
                                + "r"));
        checkEq("整段 @js: result 写法仍可用（回归）", "一个",
                AnalyzeRule.getString(jsCtx, "壹個",
                        "@js:result.replace(/壹/g,'一').replace(/個/g,'个')"));
        // <js> 段之后继续接规则链（后缀链）
        checkEq("<js> 后缀链接 @js 段", "一个",
                AnalyzeRule.getString(jsCtx, doc,
                        "<js>'壹個'</js>@js:r.replace(/個/g,'个').replace(/壹/g,'一')"));
        // getElements 路径同样不把 @js 源码当结果（extractContent 先走此路）
        List<Object> qqEls = AnalyzeRule.getElements(new RuleContext(null), qqDoc, qqRule);
        boolean elsClean = true;
        for (Object o : qqEls) {
            if (String.valueOf(o).contains("@js") || String.valueOf(o).contains("replace(")) {
                elsClean = false;
            }
        }
        check("QQ形态 getElements 结果不含 @js 源码", elsClean);

        testBareExtractorAndSuduguToc();

        System.out.println("==================================");
        System.out.println("PASS: " + passed + "  FAIL: " + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    /**
     * v1.0.2 回归：单步提取器规则（chapterName=text / chapterUrl=href 直接作用于
     * 列表项元素自身）+ 速读谷真实规则形态的目录全链离线回放。
     * 旧实现把单步 "text"/"href" 当标签选择器，目录恒为空（真机报错
     * 「书源[速读谷]目录为空」）。样例 HTML 按 sudugu.cc 详情页真实结构缩写
     * （#list 内嵌于详情页、末章为 javascript:void(0) + data-enc 保护链接）。
     */
    private static void testBareExtractorAndSuduguToc() {
        String tocHtml = "<html><body>"
                + "<div id=\"list\" class=\"dir clear\"><ul>"
                + "<li><a href=\"https://www.sudugu.cc/1659/101.html\">第1章 城寨</a></li>"
                + "<li><a href=\"https://www.sudugu.cc/1659/102.html\">第2章 过江龙</a></li>"
                + "<li><a href=\"https://www.sudugu.cc/1659/103.html\">第3章 拜师</a></li>"
                + "<li><a href=\"javascript:void(0);\" data-enc=\"aHR0cHM6Ly8=\" class=\"js-protected-btn\">第4章 大术</a></li>"
                + "</ul></div>"
                + "<div id=\"pages\" class=\"pages bb\"><ul>"
                + "<a class=\"gl\" href=\"#\">上一页</a> 1/1 <a class=\"gr\" href=\"#\">下一页</a>"
                + "</ul></div>"
                + "</body></html>";
        Document tocDoc = Jsoup.parse(tocHtml, "https://www.sudugu.cc/1659/");
        RuleContext ctx = new RuleContext(null);

        // 单步提取器：直接对 <a> 元素取 text / href
        List<Object> links = AnalyzeRule.getElements(ctx, tocDoc, "id.list.0@tag.a");
        check("速读谷形态 chapterList 命中 4 个链接", links.size() == 4);
        if (links.size() == 4) {
            checkEq("单步 text 提取章名", "第1章 城寨",
                    AnalyzeRule.getString(ctx, links.get(0), "text"));
            checkEq("单步 href 提取链接", "https://www.sudugu.cc/1659/101.html",
                    AnalyzeRule.getString(ctx, links.get(0), "href"));
            checkEq("单步 ownText 提取", "第2章 过江龙",
                    AnalyzeRule.getString(ctx, links.get(1), "ownText"));
            checkEq("单步 data-* 属性提取", "aHR0cHM6Ly8=",
                    AnalyzeRule.getString(ctx, links.get(3), "data-enc"));
        }
        // 单步普通选择器不受影响：class 选择器仍走 select 语义
        check("单步 class 选择器仍是元素查询",
                AnalyzeRule.getElements(ctx, tocDoc, "class.js-protected-btn").size() == 1);
        // 单步标签名仍是元素查询（title 既是属性名也是标签名：元素无 title 属性时不得误判为提取器）
        Document titleDoc = Jsoup.parse(
                "<html><head><title>页题</title></head><body></body></html>", "https://x/");
        checkEq("单步 title 无属性时不误判提取器", "",
                AnalyzeRule.getString(ctx, titleDoc.body(), "title"));

        // 模拟 fetchToc 组装：javascript: 伪链接被 isNavigableChapterUrl 拦下
        int kept = 0;
        String firstName = null, firstUrl = null;
        for (Object item : links) {
            String url = AnalyzeRule.getString(ctx, item, "href");
            if (url.isEmpty() || !SourceEngine.isNavigableChapterUrl(url)) {
                continue;
            }
            if (firstName == null) {
                firstName = AnalyzeRule.getString(ctx, item, "text");
                firstUrl = url;
            }
            kept++;
        }
        check("目录组装保留 3 个可导航章节（伪链接跳过）", kept == 3);
        checkEq("目录首章名", "第1章 城寨", firstName);
        checkEq("目录首章链接", "https://www.sudugu.cc/1659/101.html", firstUrl);
        check("isNavigableChapterUrl: https 可导航",
                SourceEngine.isNavigableChapterUrl("https://a.b/c.html"));
        check("isNavigableChapterUrl: javascript 不可导航",
                !SourceEngine.isNavigableChapterUrl("javascript:void(0);"));
        check("isNavigableChapterUrl: null 不可导航",
                !SourceEngine.isNavigableChapterUrl(null));

        // nextTocUrl（@css + :not([href='#'])）：本页 .gr 的 href 就是 #，应无下一页
        checkEq("速读谷 nextTocUrl 单页时为空", "",
                AnalyzeRule.getString(ctx, tocDoc, "@css:#pages .gr:not([href='#'])@href"));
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
