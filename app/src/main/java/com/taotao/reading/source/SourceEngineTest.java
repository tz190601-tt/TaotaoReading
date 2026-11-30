package com.taotao.reading.source;

import com.taotao.reading.util.Json;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.util.List;
import java.util.Map;

/**
 * 规则层 JVM 自测（无网络）：内嵌样例 HTML + 样例 Legado 规则，
 * 覆盖 AnalyzeRule 的默认简写、@css:、## 替换、&&、||、%%、JSONPath、JS 跳过等。
 *
 * <p>运行：javac -cp jsoup.jar 编译 source 包与 util 后，java 运行本类 main。</p>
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

        // --- JS 跳过 ---
        checkEq("@js: 段返回空", "", AnalyzeRule.getString(doc, "@js:java.hex"));
        checkEq("{{}} 段跳过后回退", "斗破苍穹",
                AnalyzeRule.getString(doc, "{{title}}||class.name@text"));
        check("<js> 段 getElements 为空",
                AnalyzeRule.getElements(doc, "<js>var a=1;</js>").isEmpty());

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

        System.out.println("==================================");
        System.out.println("PASS: " + passed + "  FAIL: " + failed);
        if (failed > 0) {
            System.exit(1);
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
