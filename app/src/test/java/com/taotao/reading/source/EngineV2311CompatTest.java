package com.taotao.reading.source;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * v2.3.11 漫画书源兼容：引擎 11 项改动 + MangaDex 收尾 4 项修复的回归用例。
 * 全部离线（本地 JSON/Map 基底），不走网络。
 */
public final class EngineV2311CompatTest {

    private static int failures;

    private static void check(String name, boolean cond) {
        System.out.println((cond ? "ok - " : "FAIL - ") + name);
        if (!cond) failures++;
    }

    private static RuleContext ctx() throws Exception {
        BookSource src = BookSource.parse(
                "{\"bookSourceUrl\":\"https://example.com\",\"bookSourceName\":\"v2311测试源\"}");
        return new RuleContext(src);
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }

    public static void main(String[] args) throws Exception {
        // ---------- ① JSONPath 数组节点逐元素展开 ----------
        {
            RuleContext c = ctx();
            Map<String, Object> item1 = map("title", "A");
            Map<String, Object> item2 = map("title", "B");
            java.util.List<Object> arr = new java.util.ArrayList<>();
            arr.add(item1);
            arr.add(item2);
            Map<String, Object> root = map("data", map("list", arr));
            List<Object> els = AnalyzeRule.getElements(c, root, "$.data.list");
            check("① 数组节点展开为元素", els.size() == 2 && els.get(0) == item1);
            List<Object> titles = AnalyzeRule.getElements(c, root, "$.data.list.title");
            check("① 数组后继续取字段", titles.size() == 2 && "A".equals(titles.get(0)));
        }

        // ---------- ② @js 执行前 {{}} 模板预替换 + @get 内嵌 ----------
        {
            RuleContext c = ctx();
            c.vars.put("tok", "abc123");
            String v = AnalyzeRule.getString(c, map("tok", "abc123"),
                    "@js:result = 'pre-{{result.tok}}'");
            check("② @js 内 {{expr}} 预替换", "pre-abc123".equals(v));
            String j = AnalyzeRule.getString(c, map("tok", "abc123"),
                    "@js:result = 'id={{$.tok}}'");
            check("② @js 内 {{$.path}} 预替换", "id=abc123".equals(j));
            String g = AnalyzeRule.getString(c, map("x", 1), "@js:result = 'u=@get:{tok}'");
            check("② @js 内 @get:{k} 替换", "u=abc123".equals(g));
        }

        // ---------- ④ 单花括号 {$…} 模板 ----------
        {
            RuleContext c = ctx();
            String v = AnalyzeRule.getString(c, map("id", "42"), "book/{$id}/end");
            check("④ {$id} 模板替换", "book/42/end".equals(v));
        }

        // ---------- ⑤ @get 拼纯 URL 短路 ----------
        {
            RuleContext c = ctx();
            c.vars.put("sign", "s3cr3t");
            String v = AnalyzeRule.getString(c, map("x", 1), "@get:{sign}");
            check("⑤ @get:{k} 直取变量", "s3cr3t".equals(v));
        }

        // ---------- ⑥ JsEngine 绑定 src ----------
        {
            RuleContext c = ctx();
            String v = AnalyzeRule.getString(c, map("title", "标题X"), "@js:result = src.title");
            check("⑥ @js 中 src 可用", "标题X".equals(v));
        }

        // ---------- ⑩ init 对象换根的机制：getString 空 → getElements 取单节点 ----------
        {
            RuleContext c = ctx();
            Map<String, Object> inner = map("id", "manga-1", "type", "manga");
            Map<String, Object> root = map("result", "ok", "data", inner);
            String s = AnalyzeRule.getString(c, root, "$.data");
            List<Object> els = AnalyzeRule.getElements(c, root, "$.data");
            check("⑩ init=$.data 字符串为空", s == null || s.isEmpty());
            check("⑩ init=$.data 元素为单 Map 可作新根",
                    els.size() == 1 && els.get(0) == inner);
            String id = AnalyzeRule.getString(c, inner, "$.id");
            check("⑩ 换根后 {$.id} 可取", "manga-1".equals(id));
        }

        // ---------- ⑪ 可选链 ?. 归一化 ----------
        {
            RuleContext c = ctx();
            Map<String, Object> root = map("a", map("b", "深值"));
            String v = AnalyzeRule.getString(c, root, "@js:result = src.a?.b");
            check("⑪ a?.b 命中", "深值".equals(v));
            String miss = AnalyzeRule.getString(c, root, "@js:result = src.zz?.b");
            check("⑪ 缺失链不抛错", miss == null || miss.isEmpty());
        }

        // ---------- 本轮 A：子作用域隔离（顶层 const 不跨 eval 冲突） ----------
        {
            RuleContext c = ctx();
            String script = "@js:const list = [1,2,3]; const lang = 'zh'; result = lang + list.length";
            String v1 = AnalyzeRule.getString(c, map("x", 1), script);
            String v2 = AnalyzeRule.getString(c, map("x", 1), script);
            check("A 同脚本重复 eval 不报 const 重声明", "zh3".equals(v1) && "zh3".equals(v2));
        }

        // ---------- 本轮 B：JSON.parse 容忍已解析对象 ----------
        {
            RuleContext c = ctx();
            Map<String, Object> root = map("data", map("id", "feed-9"));
            String v = AnalyzeRule.getString(c, root, "@js:result = JSON.parse(src).data.id");
            check("B JSON.parse(已解析对象) 原样返回", "feed-9".equals(v));
            String s = AnalyzeRule.getString(c, root, "@js:result = JSON.parse('{\"k\": 7}').k");
            check("B JSON.parse(字符串) 仍走原生", "7".equals(s));
        }

        // ---------- 本轮 C：裸 JSON 键名 ----------
        {
            RuleContext c = ctx();
            Map<String, Object> item = map("title", "第1话", "url", "https://x/1", "volume", "1");
            check("C 裸键 title", "第1话".equals(AnalyzeRule.getString(c, item, "title")));
            check("C 裸键 url", "https://x/1".equals(AnalyzeRule.getString(c, item, "url")));
            List<Object> els = AnalyzeRule.getElements(c, item, "title");
            check("C 裸键 getElements", els.size() == 1 && "第1话".equals(els.get(0)));
        }

        // ---------- 本轮 D：模板在对象根上不产生双斜杠 ----------
        {
            RuleContext c = ctx();
            Map<String, Object> inner = map("id", "a787b10a");
            String v = AnalyzeRule.getString(c, inner,
                    "https://api.mangadex.org/manga/{$.id}/feed");
            check("D tocUrl 模板单斜杠",
                    "https://api.mangadex.org/manga/a787b10a/feed".equals(v));
        }

        if (failures > 0) {
            System.out.println("FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("ALL OK");
    }
}
