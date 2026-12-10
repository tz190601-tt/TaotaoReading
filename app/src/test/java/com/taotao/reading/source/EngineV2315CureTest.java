package com.taotao.reading.source;

import com.taotao.reading.util.FriendlyError;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * v2.3.15 漫画根治 A 包第 1/2/3 件回归：
 *
 * <p>A1 失败不静默——目录解析统计（漫客栈形态：条目全空名必须被
 * 记账为无效而非混进目录）、JSON 正文规则求值失败分型抛出；
 * A2 正文结果校验——占位图/.htm 分页页过滤的纯函数口径；
 * A3 报错分型——EMPTY（源站没数据）/ INVALID（数据异常）两型与
 * FriendlyError 的网络口径互不串味。</p>
 *
 * <p>四环端到端（search/fetchToc/fetchComicImages 对真实站点）由
 * 离线 harness 复跑覆盖，本类只守 JVM 可判定的部分。</p>
 */
public final class EngineV2315CureTest {

    private static int failures = 0;

    private EngineV2315CureTest() {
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
        BookSource src = BookSource.parse(
                "{\"bookSourceUrl\":\"https://example.com\",\"bookSourceName\":\"测试源\"}");

        // ---------- A3：分型与文案口径 ----------
        SourceEngine.SourceDataException empty = SourceEngine.emptyData(
                "书源[测试源]漫画图片为空（源站没数据：请求已通，但该章节没有图片数据）");
        check("EMPTY 型标记", empty.kind == SourceEngine.SourceDataException.Kind.EMPTY);
        SourceEngine.SourceDataException invalid = SourceEngine.invalidData(
                "书源[测试源]目录数据异常：全部缺少章节名");
        check("INVALID 型标记", invalid.kind == SourceEngine.SourceDataException.Kind.INVALID);
        // 分型异常不挂 IOException cause，FriendlyError 不得改写成网络口径
        String friendly = FriendlyError.of(empty);
        check("EMPTY 文案经 FriendlyError 保留「源站没数据」", friendly.contains("源站没数据"));
        check("EMPTY 文案不串网络口径", !friendly.contains("网络请求失败")
                && !friendly.contains("网络连接异常") && !friendly.contains("连接超时"));
        check("分型异常无 cause 链", empty.getCause() == null && invalid.getCause() == null);

        // ---------- A1：目录解析统计（漫客栈形态） ----------
        Method parseToc = SourceEngine.class.getDeclaredMethod("parseTocPage",
                RuleContext.class, Object.class, String.class, String.class,
                String.class, String.class, String.class, List.class,
                SourceEngine.TocStats.class);
        parseToc.setAccessible(true);

        // 全部空名（sign 失败时参数拼不出、名也取不到的形态）
        String allBlank = "<html><body>"
                + "<div class=\"ch\"><a href=\"/c/1\"><span></span></a></div>"
                + "<div class=\"ch\"><a href=\"/c/2\"><span> </span></a></div>"
                + "<div class=\"ch\"><a href=\"/c/3\"><span></span></a></div>"
                + "</body></html>";
        RuleContext ctx = new RuleContext(src);
        ctx.baseUrl = "https://example.com/book/1";
        Document doc = Jsoup.parse(allBlank, ctx.baseUrl);
        List<TocItem> out = new ArrayList<>();
        SourceEngine.TocStats stats = new SourceEngine.TocStats();
        parseToc.invoke(null, ctx, doc, ctx.baseUrl, "class.ch", "tag.span@text",
                "tag.a@href", "", out, stats);
        check("全空名目录解析出 0 章", out.isEmpty());
        check("全空名记账 raw=3/缺名=3", stats.raw == 3 && stats.droppedNoTitle == 3
                && stats.droppedBadUrl == 0);

        // 混合：1 条正常 + 1 条空名 + 1 条伪协议链接
        String mixed = "<html><body>"
                + "<div class=\"ch\"><a href=\"/c/1\"><span>第1话</span></a></div>"
                + "<div class=\"ch\"><a href=\"/c/2\"><span></span></a></div>"
                + "<div class=\"ch\"><a href=\"javascript:void(0)\"><span>第3话</span></a></div>"
                + "</body></html>";
        Document doc2 = Jsoup.parse(mixed, ctx.baseUrl);
        List<TocItem> out2 = new ArrayList<>();
        SourceEngine.TocStats stats2 = new SourceEngine.TocStats();
        parseToc.invoke(null, ctx, doc2, ctx.baseUrl, "class.ch", "tag.span@text",
                "tag.a@href", "", out2, stats2);
        check("混合目录只保留正常章", out2.size() == 1
                && "第1话".equals(out2.get(0).title));
        check("混合记账 缺名=1/缺链接=1", stats2.droppedNoTitle == 1
                && stats2.droppedBadUrl == 1 && stats2.raw == 3);

        // nameRule 为空（源未声明章节名规则）：不查名，空名条目保留（不误伤）
        List<TocItem> out3 = new ArrayList<>();
        SourceEngine.TocStats stats3 = new SourceEngine.TocStats();
        parseToc.invoke(null, ctx, doc, ctx.baseUrl, "class.ch", "",
                "tag.a@href", "", out3, stats3);
        check("无章节名规则时不丢条目", out3.size() == 3 && stats3.droppedNoTitle == 0);

        // ---------- A1：JSON 正文规则求值失败分型抛出 ----------
        Method extract = SourceEngine.class.getDeclaredMethod("extractComicImages",
                RuleContext.class, String.class, String.class, String.class);
        extract.setAccessible(true);
        RuleContext ctxJ = new RuleContext(src);
        ctxJ.baseUrl = "https://example.com/ch/1";
        boolean invalidThrown = false;
        try {
            extract.invoke(null, ctxJ, "<html>拦截页</html>", ctxJ.baseUrl, "$.data.images");
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            invalidThrown = cause instanceof SourceEngine.SourceDataException
                    && ((SourceEngine.SourceDataException) cause).kind
                    == SourceEngine.SourceDataException.Kind.INVALID
                    && cause.getMessage() != null && cause.getMessage().contains("数据异常");
        }
        check("JSON 规则遇非 JSON 响应抛 INVALID", invalidThrown);

        // JSON 正常但数据为空（MangaDex 无托管形态）：提取层返回空、不抛——
        // EMPTY 判罚在 fetchComicImages 环级（此处只守不误判 INVALID）
        @SuppressWarnings("unchecked")
        List<String> none = (List<String>) extract.invoke(null, ctxJ,
                "{\"data\":{\"images\":[]}}", ctxJ.baseUrl, "$.data.images");
        check("JSON 空数据提取返回空集不抛", none.isEmpty());

        // ---------- A2：正文结果校验纯函数 ----------
        ComicPages.Validation v1 = ComicPages.validateImageUrls(Arrays.asList(
                "https://img.example.com/1.jpg",
                "https://img.example.com/load.gif"));
        check("占位图被剔除、真实图保留", v1.kept.size() == 1
                && v1.droppedPlaceholder == 1 && v1.droppedPageUrl == 0
                && v1.kept.get(0).endsWith("1.jpg"));

        ComicPages.Validation v2 = ComicPages.validateImageUrls(Arrays.asList(
                "https://s.example.com/ch/1.htm",
                "https://s.example.com/ch/2.html",
                "https://s.example.com/ch/3.HTM"));
        check(".htm/.html 分页页全剔除（大魔兔形态）", v2.kept.isEmpty()
                && v2.droppedPageUrl == 3);

        ComicPages.Validation v3 = ComicPages.validateImageUrls(Arrays.asList(
                "https://img.example.com/load.gif,{\"headers\":{\"Referer\":\"https://s.example.com/\"}}",
                "https://img.example.com/9.webp,{\"headers\":{}}"));
        check("带选项后缀的占位图同样剔除、真实图保留", v3.kept.size() == 1
                && v3.droppedPlaceholder == 1);

        ComicPages.Validation v4 = ComicPages.validateImageUrls(Arrays.asList(
                "https://img.example.com/pic.jpg?from=load.gif",
                "data:image/png;base64,iVBORw0KGgo=",
                "https://img.example.com/loading.png"));
        check("查询串里的 load.gif 不误杀、data 图保留、loading.png 剔除",
                v4.kept.size() == 2 && v4.droppedPlaceholder == 1);

        ComicPages.Validation v5 = ComicPages.validateImageUrls(new ArrayList<>());
        check("空列表校验安全", v5.kept.isEmpty() && v5.droppedPlaceholder == 0
                && v5.droppedPageUrl == 0);

        if (failures > 0) {
            throw new AssertionError(failures + " 项失败");
        }
        System.out.println("EngineV2315CureTest 全部通过");
    }
}
