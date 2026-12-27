package com.taotao.wanxiang.source;

import com.taotao.wanxiang.data.Book;
import com.taotao.wanxiang.util.Http;
import com.taotao.wanxiang.util.Json;
import com.taotao.wanxiang.util.RegexGuard;
import com.taotao.wanxiang.util.SourceCookies;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class AuditV2320EngineTest {

    private static int failures = 0;

    private AuditV2320EngineTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    public static void main(String[] args) throws Exception {

        check("SSL 主机名同域相关放行",
                Http.hostnameRelated("www.example.com",
                        Arrays.asList("example.com")));
        check("SSL 主机名通配放行",
                Http.hostnameRelated("a.example.com",
                        Arrays.asList("*.example.com")));
        check("SSL 无关域名证书拒绝",
                !Http.hostnameRelated("www.example.com",
                        Arrays.asList("other.net", "*.evil.com")));
        boolean strictRejected = false;
        try {
            Http.requestStrict("http://127.0.0.1:9/", "GET", null, null, null, 1000);
        } catch (Exception e) {
            strictRejected = String.valueOf(e.getMessage()).contains("https");
        }
        check("严格通道拒绝明文 http", strictRejected);

        RuleContext ctx = new RuleContext(null);
        Object rep = ctx.js().eval("'x'.repeat(20000000)", null);
        check("JS repeat 巨串被封顶", rep == null);
        Object repOk = ctx.js().eval("'ab'.repeat(3)", null);
        check("JS repeat 正常不受影响", "ababab".equals(repOk));
        Object pad = ctx.js().eval("'x'.padStart(20000000)", null);
        check("JS padStart 巨串被封顶", pad == null);
        Object parse = ctx.js().eval(
                "Packages.org.jsoup.Jsoup.parse('<p>hi</p>').select('p').text()", null);
        check("JS Jsoup.parse 本地解析可用", "hi".equals(parse));
        Object conn = ctx.js().eval(
                "Packages.org.jsoup.Jsoup.connect('http://127.0.0.1:9/').get()", null);
        check("JS jsoup connect 网络入口被封", conn == null);

        RuleContext ctx2 = new RuleContext(null);
        ctx2.bridgeNetworkCalls = JsEngine.MAX_BRIDGE_NETWORK_CALLS;
        Object ajax = ctx2.js().eval("java.ajax('http://127.0.0.1:9/')", null);
        check("桥网络调用超限拒绝", "".equals(ajax));
        check("桥错误分型保留 call-limit", "call-limit".equals(ctx2.lastBridgeError));
        Object lastErr = ctx2.js().eval("java.lastError()", null);
        check("脚本可查 java.lastError", "call-limit".equals(lastErr));

        SourceCookies.resetForTest();
        String src = "https://www.example.com";
        SourceCookies.absorbSetCookies(src,
                Collections.singletonList("a=1; Domain=other.net; Path=/"),
                "https://www.example.com/login");
        check("跨域 Domain 种 Cookie 被拒",
                !SourceCookies.headerFor(src).contains("a=1"));
        SourceCookies.absorbSetCookies(src,
                Collections.singletonList("b=2; Domain=example.com; Path=/; Secure"),
                "https://www.example.com/login");
        check("Secure Cookie 不发明文",
                !SourceCookies.headerFor(src, "http://www.example.com/x").contains("b=2"));
        check("Domain Cookie 发匹配子域",
                SourceCookies.headerFor(src, "https://api.example.com/x").contains("b=2"));
        check("Domain Cookie 不发无关域",
                !SourceCookies.headerFor(src, "https://other.net/x").contains("b=2"));
        SourceCookies.absorbSetCookies(src,
                Collections.singletonList("c=3; Expires=Wed, 01 Jan 2020 00:00:00 GMT"),
                "https://www.example.com/");
        check("已过期 Expires 不吸收", !SourceCookies.headerFor(src).contains("c=3"));
        for (int i = 0; i < 100; i++) {
            SourceCookies.absorbSetCookies(src,
                    Collections.singletonList("k" + i + "=v" + i), null);
        }
        String header = SourceCookies.headerFor(src);
        check("每源 Cookie 条数封顶", header.split(";").length <= 64);
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 5000; i++) big.append('x');
        SourceCookies.absorbSetCookies(src,
                Collections.singletonList("big=" + big), null);
        check("超长 Cookie 值被拒", !SourceCookies.headerFor(src).contains("big="));

        SourceCookies.resetForTest();
        SourceCookies.deserialize("src1\tname1\tval1\n");
        check("旧格式 Cookie 兼容读取",
                SourceCookies.headerFor("src1").contains("name1=val1"));

        check("HTTP 错误页判型", "http:403".equals(WebViewFetcher.httpFailureCode(403)));
        check("HTTP 正常不判型", WebViewFetcher.httpFailureCode(200) == null);
        check("证书错误阻止主页面返回错误页", WebViewFetcher.pageCertificateFailed(
                "https://example.org/", null, "https://example.org"));
        check("重定向到证书异常站点时停止", WebViewFetcher.pageCertificateFailed(
                "https://reader.example.org/ch1", "https://reader.example.org/ch1", "https://example.org"));
        check("其他域名的资源被取消时仍保留正常主页面", !WebViewFetcher.pageCertificateFailed(
                "https://images.example.org/a", "https://example.org", "https://example.org"));
        check("捕获正则灾难回溯被预算截断",
                !WebViewFetcher.captureMatches(
                        WebViewFetcher.compileCapture("(a+)+$"),
                        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa!"));
        check("捕获正则正常命中",
                WebViewFetcher.captureMatches(
                        WebViewFetcher.compileCapture("chapter/\\d+"),
                        "https://x.example/chapter/12"));
        check("超长捕获正则拒绝编译",
                WebViewFetcher.compileCapture(big.toString() + big.toString()) == null);
        java.nio.file.Path web = java.nio.file.Paths.get(
                "app/src/main/java/com/taotao/wanxiang/source/WebViewFetcher.java");
        if (!Files.exists(web)) web = web.subpath(1, web.getNameCount());
        String webSource = new String(Files.readAllBytes(web), java.nio.charset.StandardCharsets.UTF_8);
        check("WebView 证书错误统一取消", !webSource.contains("handler.proceed()")
                && webSource.split("handler\\.cancel\\(\\)", -1).length >= 4);
        check("Cookie 清理核对最终状态", webSource.contains("!cm.hasCookies()")
                && webSource.contains("cleared.await(3, TimeUnit.SECONDS) && ok.get()"));

        check("超长正则拒绝编译",
                RegexGuard.compileBounded(big.toString() + big.toString(), 0) == null);
        boolean expiredThrown = false;
        try {
            RegexGuard.replaceAllUntil(
                    java.util.regex.Pattern.compile("a"), "aaa", "b",
                    System.nanoTime() - 1000);
        } catch (RegexGuard.RegexTimeoutException e) {
            expiredThrown = true;
        }
        check("共享截止已过立即超时", expiredThrown);
        RuleContext rctx = new RuleContext(null);
        long d1 = rctx.regexDeadlineNanos();
        check("正则操作级截止每次刷新", rctx.regexDeadlineNanos() >= d1 && d1 > 0);

        RuleContext jctx = new RuleContext(null);
        jctx.vars.put("cid", "a'; evil();//");
        Map<String, Object> base = new HashMap<>();
        base.put("tok", "x\"; evil();//");
        String out1 = AnalyzeRule.getString(jctx, base,
                "@js:result = 'cid=@get:{cid}'");
        check("@get 值含引号不跳出字符串", "cid=a'; evil();//".equals(out1));
        String out2 = AnalyzeRule.getString(jctx, base,
                "@js:result = \"tok={{$.tok}}\"");
        check("模板值含引号不跳出字符串", "tok=x\"; evil();//".equals(out2));

        RuleContext bctx = new RuleContext(null);
        bctx.jsBudgetEndMs = 100000L;
        bctx.extendJsBudgetBy(5000L);
        check("JS 预算按抓取耗时顺延", bctx.jsBudgetEndMs == 105000L);

        BookSource msrc = new BookSource();
        msrc.bookSourceUrl = "https://x.example";
        RuleContext mctx = new RuleContext(msrc);
        SourceEngine.RequestSpec spec = SourceEngine.buildListRequest(mctx, msrc,
                "https://x.example/api,{\"method\":\"PUT\",\"body\":\"a=1\"}", "", 1);
        check("PUT 方法保留", "PUT".equals(spec.method) && "a=1".equals(spec.body));
        SourceEngine.RequestSpec spec2 = SourceEngine.buildListRequest(mctx, msrc,
                "https://x.example/api,{\"body\":\"a=1\"}", "", 1);
        check("有 body 未声明方法按 POST", "POST".equals(spec2.method));

        Book book = new Book();
        book.id = 7;
        book.name = "活着";
        book.sourceUrl = "https://old.example";
        Book copy = SourceSwitchHelper.copyOf(book);
        copy.sourceUrl = "https://new.example";
        check("落库副本改动不影响原 Book",
                "https://old.example".equals(book.sourceUrl));
        SourceSwitchHelper.copyInto(copy, book);
        check("落库成功后回写原 Book",
                "https://new.example".equals(book.sourceUrl) && book.id == 7);

        Map<String, Object> vars = new HashMap<>();
        List<Object> huge = new ArrayList<>();
        for (int i = 0; i < 5000; i++) huge.add("v" + i);
        vars.put("list", huge);
        vars.put("big", big.toString());
        Map<String, Object> copied = SourceRuleState.deepCopyMap(vars);
        check("深拷贝总元素封顶",
                ((List<?>) copied.get("list")).size() <= SourceRuleState.MAX_TOTAL_ELEMENTS);
        check("深拷贝单串封顶",
                ((String) copied.get("big")).length() <= SourceRuleState.MAX_STRING_CHARS);
        huge.add("mutated");
        check("深拷贝不共享引用",
                !((List<?>) copied.get("list")).contains("mutated"));

        Object parsed = Json.parse("{\"id\":1234567890123456789,\"n\":3,\"f\":1.5}");
        Map<String, Object> obj = Json.asObject(parsed);
        check("大整数 ID 精确往返",
                "1234567890123456789".equals(Json.asString(obj.get("id"), "")));
        check("大整数序列化精确",
                Json.stringify(parsed).contains("1234567890123456789"));
        Object beyond = Json.parse("123456789012345678901234567890");
        check("超 long 整数精确",
                "123456789012345678901234567890".equals(Json.asString(beyond, "")));
        check("小整数仍为整数输出", "3".equals(Json.asString(obj.get("n"), "")));

        check("cacheFile 判网络",
                ExploreCategories.jsMayUseNetwork("@js:java.cacheFile('https://x')"));
        check("方括号访问判网络",
                ExploreCategories.jsMayUseNetwork("@js:java['ajax']('https://x')"));
        check("带空格调用判网络",
                ExploreCategories.jsMayUseNetwork("@js:java . ajax ('https://x')"));
        check("字符串字面量不误报",
                !ExploreCategories.jsMayUseNetwork("@js:result='java.ajax(x)'"));
        check("单参 java.get 读变量不判网络",
                !ExploreCategories.jsMayUseNetwork("@js:var v=java.get('k');"));
        BookSource libSrc = new BookSource();
        libSrc.bookSourceUrl = "https://x.example";
        libSrc.exploreUrl = "@js:result=loadKinds()";
        libSrc.jsLib = "function loadKinds(){ return java.ajax('https://x'); }";
        check("jsLib 网络函数纳入判定",
                ExploreCategories.kindsJsMayUseNetwork(libSrc));

        BookSource login = new BookSource();
        login.bookSourceUrl = "https://x.example";
        login.loginUrl = "https://x.example/login?redirect=function";
        check("URL 含 function 不误判 JS 登录",
                LoginUrlResolver.resolve(login).kind == LoginUrlResolver.Kind.WEBVIEW);
        login.loginUrl = "null";
        check("占位 loginUrl 不算声明登录", !LoginUrlResolver.hasLogin(login));
        login.loginUrl = "login.html";
        login.loginUi = "[{\"name\":\"账号\"}]";
        check("相对路径登录页可打开",
                LoginUrlResolver.resolve(login).kind == LoginUrlResolver.Kind.WEBVIEW);
        login.loginUrl = "function login(){ source.login(); }";
        check("真 JS 登录仍判不支持",
                LoginUrlResolver.resolve(login).kind
                        == LoginUrlResolver.Kind.UNSUPPORTED);

        check("占位 data-src 不遮真实 src",
                "https://x.example/real.jpg".equals(ComicPages.imgUrlFromTag(
                        "<img data-src=\"/loading.gif\" src=\"https://x.example/real.jpg\">")));
        check("无引号属性识别",
                "/a/b.jpg".equals(ComicPages.imgUrlFromTag("<img src=/a/b.jpg>")));
        check("srcset 首项识别",
                "https://x.example/a.jpg".equals(ComicPages.imgUrlFromTag(
                        "<img srcset=\"https://x.example/a.jpg 1x, https://x.example/b.jpg 2x\">")));
        check("属性值含 > 不截断标签",
                ComicPages.imgTags("<img alt=\"a>b\" src=\"/x.jpg\"><img src=\"/y.jpg\">")
                        .size() == 2);
        check("data-src 不被 src 误匹配",
                "https://x.example/d.jpg".equals(ComicPages.imgUrlFromTag(
                        "<img data-src=\"https://x.example/d.jpg\">")));

        File dir = Files.createTempDirectory("cachequota").toFile();
        try {
            for (int i = 0; i < 3; i++) {
                File f = new File(dir, "f" + i + ".cache");
                Files.write(f.toPath(), new byte[1024]);

                f.setLastModified(1000L + i);
            }
            check("配额内不淘汰",
                    JsEngine.JavaBridge.enforceCacheQuota(dir, 1024)
                            && dir.listFiles().length == 3);
            check("超单文件配额拒绝",
                    !JsEngine.JavaBridge.enforceCacheQuota(
                            dir, JsEngine.JavaBridge.CACHE_DIR_MAX_BYTES + 1));
        } finally {
            File[] fs = dir.listFiles();
            if (fs != null) {
                for (File f : fs) {

                    f.delete();
                }
            }

            dir.delete();
        }

        List<SearchBook> books = new ArrayList<>();
        String[] names = {"得知战神还活着", "活着", "活着", "余华活着"};
        String[] authors = {"甲", "余华", "乙", "余华"};
        for (int i = 0; i < names.length; i++) {
            SearchBook b = new SearchBook();
            b.name = names[i];
            b.author = authors[i];
            b.sourceUrl = "https://s" + i + ".example";
            books.add(b);
        }
        SearchRanker.sortByRelevance(books, "活着");
        check("排序精确档在前", "活着".equals(books.get(0).name)
                && "活着".equals(books.get(1).name));
        check("排序包含档短名在前",
                books.get(2).name.length() <= books.get(3).name.length());
        List<SearchBook> group = new ArrayList<>(books);
        SearchRelevance.sortGroup(group, "活着");
        check("相关性分组排序稳定", "活着".equals(group.get(0).name));

        RuleContext tctx = new RuleContext(null);
        Object root1 = Json.parse("[{\"t\":\"第1章\",\"u\":\"/c/1\"},{\"t\":\"第2章\",\"u\":\"/c/2\"}]");
        Object root2 = Json.parse("[{\"t\":\"第2章\",\"u\":\"/c/2\"},{\"t\":\"第3章\",\"u\":\"/c/3\"}]");
        List<TocItem> toc = new ArrayList<>();
        DetailToc.parseTocPage(tctx, root1, "https://x.example/", "$[*]",
                "$.t", "$.u", null, toc, new SourceEngine.TocStats());
        DetailToc.parseTocPage(tctx, root2, "https://x.example/", "$[*]",
                "$.t", "$.u", null, toc, new SourceEngine.TocStats());
        check("目录跨页重复章节去重", toc.size() == 3);

        if (failures > 0) {
            throw new AssertionError(failures + " checks failed");
        }
        System.out.println("ALL OK");
    }
}
