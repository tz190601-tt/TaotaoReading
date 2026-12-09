package com.taotao.reading.source;

import org.jsoup.Jsoup;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 跨详情/目录/正文的 Legado java.put/get 状态回归。 */
public final class SourceRuleStateTest {

    private static int failures;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "ok - " : "FAIL - ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception {
        SourceRuleState.clearAll();
        BookSource src = BookSource.parse(
                "{\"bookSourceUrl\":\"https://example.com\",\"bookSourceName\":\"状态源\"}");
        String key = SourceRuleState.key(src, "https://example.com/book/1");

        RuleContext writer = new RuleContext(src);
        writer.vars.put("bid", "2304");
        writer.vars.put("quoted", "a'b");
        writer.vars.put("count", 3);
        List<Object> list = new ArrayList<>();
        list.add("x");
        list.add(7);
        writer.vars.put("chapters", list);
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", "n");
        writer.vars.put("meta", map);
        writer.vars.put("dom", Jsoup.parse("<p>x</p>"));
        SourceRuleState.saveFrom(key, writer.vars);

        RuleContext reader = new RuleContext(src);
        SourceRuleState.loadInto(key, reader);
        check("字符串变量跨阶段保留", "2304".equals(reader.vars.get("bid")));
        check("引号字符串原样保留", "a'b".equals(reader.vars.get("quoted")));
        check("数值变量保留", Integer.valueOf(3).equals(reader.vars.get("count")));
        check("小列表保留", reader.vars.get("chapters") instanceof List
                && ((List<?>) reader.vars.get("chapters")).size() == 2);
        check("小 Map 保留", reader.vars.get("meta") instanceof Map);
        check("DOM 页面对象不长期持有", !reader.vars.containsKey("dom"));

        RuleContext other = new RuleContext(src);
        SourceRuleState.loadInto(
                SourceRuleState.key(src, "https://example.com/book/2"), other);
        check("不同书籍状态隔离", other.vars.isEmpty());

        SourceRuleState.clearAll();
        for (int i = 0; i < 65; i++) {
            Map<String, Object> vars = new LinkedHashMap<>();
            vars.put("id", i);
            SourceRuleState.saveFrom(SourceRuleState.key(src, "book/" + i), vars);
        }
        check("状态最多保留 64 本", !SourceRuleState.has(
                SourceRuleState.key(src, "book/0")));
        check("最新状态保留", SourceRuleState.has(
                SourceRuleState.key(src, "book/64")));

        if (failures > 0) throw new AssertionError(failures + " 项失败");
        System.out.println("SourceRuleStateTest ALL PASS");
    }
}
