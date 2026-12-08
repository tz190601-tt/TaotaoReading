package com.taotao.reading.source;

import com.taotao.reading.util.Json;

import java.util.List;
import java.util.Map;

/**
 * 引擎兼容修复回归（v2.2.6 漫画目录全灭诊断）：
 *
 * <p>1) JSONPath 递归下降 {@code ..}：吉站漫画的目录规则
 * {@code $..chapters[*]}、章节名 {@code $..title}、章节地址里的
 * {@code {{$..id}}} 都依赖它；此前 {@code ..} 被当作单个 {@code .}，
 * 深层字段永远找不到，目录恒为空。
 *
 * <p>2) 书源 header 宽松解析：吉站的 header 是单引号 JS 对象字面量，
 * 严格 JSON 解析失败会把整组请求头静默丢光。
 *
 * <p>3) tocUrl 复核判定 {@code needsTocDerive}：存量 tocUrl 为空或与
 * bookUrl 相同时才重新推导，其余情况不碰网络、原样返回。
 */
public final class EngineCompatFixTest {

    private static int failures = 0;

    private EngineCompatFixTest() {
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
        jsonPathRecursive();
        headerLenient();
        tocDeriveDecision();
        if (failures > 0) {
            System.out.println("EngineCompatFixTest: " + failures + " FAILURES");
            System.exit(1);
        }
        System.out.println("EngineCompatFixTest: ALL OK");
    }

    /** 仿吉站 API 响应的结构：data.chapters[].attributes.title，深层嵌套。 */
    private static void jsonPathRecursive() throws Exception {
        String json = "{\"data\":{\"id\":2304,\"chapters\":["
                + "{\"id\":11,\"attributes\":{\"title\":\"第1话\"}},"
                + "{\"id\":12,\"attributes\":{\"title\":\"第2话\"}}]}}";
        Object root = Json.parse(json);
        BookSource src = new BookSource();
        src.bookSourceUrl = "https://manhuafree.com/";
        RuleContext ctx = new RuleContext(src);

        List<Object> items = AnalyzeRule.getElements(ctx, root,
                "$..chapters[*]@put:{bid:$.data.id}");
        check("$..chapters[*] 命中 2 章", items.size() == 2);
        check("@put bid=2304", "2304".equals(String.valueOf(ctx.vars.get("bid"))));
        if (items.size() == 2) {
            check("$..title 取深层标题",
                    "第1话".equals(AnalyzeRule.getString(ctx, items.get(0), "$..title")));
            String url = AnalyzeRule.getString(ctx, items.get(1),
                    "https://api-get-v2.mgsearcher.com/api/chapter/getinfo"
                            + "?m=@get:{bid}&c={{$..id}}");
            check("chapterUrl 拼装 @get+{{$..id}}",
                    url != null && url.contains("m=2304") && url.contains("c=12"));
        }
        // 普通路径不受影响
        List<Object> plain = AnalyzeRule.getElements(ctx, root, "$.data.chapters[*]");
        check("$.data.chapters[*] 仍命中 2 章", plain.size() == 2);
        // 递归通配不崩
        check("$..* 有结果", !AnalyzeRule.getElements(ctx, root, "$..*").isEmpty());
    }

    private static void headerLenient() {
        String header = "{\n"
                + "  'User-Agent': \"Mozilla/5.0 (Linux; Android 15; V2304A) "
                + "AppleWebKit/537.36 Chrome/126.0.6478.71 Mobile Safari/537.36\",\n"
                + "  'sec-ch-ua-platform': \"\\\"Android\\\"\",\n"
                + "  'origin': \"https://manhuafree.com/\",\n"
                + "  'x-requested-with': \"cn.mujiankeji.mbrowser\",\n"
                + "  'referer': \"https://manhuafree.com/\",\n"
                + "  'accept-language': \"zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7\"\n"
                + "}";
        Map<String, String> map = SourceEngine.parseHeader(header);
        check("单引号 header 解出 6 项", map.size() == 6);
        check("User-Agent 完整", map.get("User-Agent") != null
                && map.get("User-Agent").contains("Chrome/126.0.6478.71"));
        check("转义引号值还原", "\"Android\"".equals(map.get("sec-ch-ua-platform")));
        check("referer 正确", "https://manhuafree.com/".equals(map.get("referer")));

        Map<String, String> strict = SourceEngine.parseHeader(
                "{\"User-Agent\":\"UA-X\",\"Referer\":\"https://a.b/\"}");
        check("严格 JSON 仍走原路", strict.size() == 2
                && "UA-X".equals(strict.get("User-Agent")));
        check("空 header 空 map", SourceEngine.parseHeader(null).isEmpty()
                && SourceEngine.parseHeader("").isEmpty());
        check("垃圾 header 不崩且为空", SourceEngine.parseHeader("not a header").isEmpty());
    }

    private static void tocDeriveDecision() {
        BookSource withRule = new BookSource();
        withRule.ruleBookInfo.put("tocUrl", "<js>baseUrl</js>");
        BookSource noRule = new BookSource();
        check("tocUrl==bookUrl 且有规则 → 推导",
                SourceEngine.needsTocDerive(withRule,
                        "https://manhuafree.com/manga/x", "https://manhuafree.com/manga/x"));
        check("tocUrl 为空且有规则 → 推导",
                SourceEngine.needsTocDerive(withRule, "https://manhuafree.com/manga/x", ""));
        check("tocUrl 与 bookUrl 不同 → 不推导",
                !SourceEngine.needsTocDerive(withRule,
                        "https://manhuafree.com/manga/x", "https://api.example.com/toc"));
        check("无 tocUrl 规则 → 不推导",
                !SourceEngine.needsTocDerive(noRule,
                        "https://manhuafree.com/manga/x", "https://manhuafree.com/manga/x"));
        check("src 为空 → 不推导",
                !SourceEngine.needsTocDerive(null, "https://a/", "https://a/"));
    }
}
