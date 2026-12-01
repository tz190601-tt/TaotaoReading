package com.taotao.reading.util;

import com.taotao.reading.data.ReplaceRule;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * ReplaceRuleMigration 的 JVM 自测（非单测框架，直接 javac/java 运行）。
 * 运行方式：
 * javac -d /tmp/mig-test ReplaceRuleMigration.java ReplaceRuleMigrationTest.java
 * java -cp /tmp/mig-test com.taotao.reading.util.ReplaceRuleMigrationTest
 * 全部断言通过打印 PASS 并以 0 退出；任一失败打印 FAIL 并以 1 退出。
 * 真实数据用例读 ../testdata/clean_rules.json（可用 -Dtestdata.dir=路径 覆盖），文件不存在则 SKIP。
 */
public final class ReplaceRuleMigrationTest {

    private static int failures = 0;

    private ReplaceRuleMigrationTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static ReplaceRule rule(String name, String pattern) {
        ReplaceRule r = new ReplaceRule();
        r.name = name;
        r.pattern = pattern;
        r.replacement = "";
        r.enabled = true;
        return r;
    }

    public static void main(String[] args) throws Exception {
        check("名单恰 28 条", ReplaceRuleMigration.blocklistSize() == 28);

        // 精确匹配：name 与 pattern 须同时命中
        ReplaceRule hit = rule("📄格式", "[\\S\\s]+");
        check("名单内 (name,pattern) 命中", ReplaceRuleMigration.isTitleOnly(hit));
        check("同 pattern 异 name 不命中",
                !ReplaceRuleMigration.isTitleOnly(rule("我自己写的规则", "[\\S\\s]+")));
        check("同 name 异 pattern 不命中",
                !ReplaceRuleMigration.isTitleOnly(rule("📄格式", "[\\S]+")));
        check("普通正文规则不命中",
                !ReplaceRuleMigration.isTitleOnly(rule("去广告", "www\\.example\\.com")));
        check("null 安全", !ReplaceRuleMigration.isTitleOnly(null)
                && ReplaceRuleMigration.filterTitleOnly(null).isEmpty());

        // 筛选 + 幂等：删完再筛为空
        List<ReplaceRule> all = new ArrayList<ReplaceRule>();
        all.add(rule("去广告", "www\\.example\\.com"));
        all.add(hit);
        all.add(rule("目录展示忽略缩进", "^\\s{1,}"));
        List<ReplaceRule> doomed = ReplaceRuleMigration.filterTitleOnly(all);
        check("筛出 2 条标题规则", doomed.size() == 2);
        all.removeAll(doomed);
        check("删除后正文规则保留", all.size() == 1);
        check("幂等：再筛为空", ReplaceRuleMigration.filterTitleOnly(all).isEmpty());

        realData();
        System.out.println(failures == 0 ? "PASS" : "FAIL (" + failures + ")");
        System.exit(failures == 0 ? 0 : 1);
    }

    /**
     * 真实数据交叉核对：把 clean_rules.json 按旧版导入的存量形态（name + 原始 pattern，
     * isRegex=false 者经 Pattern.quote，与旧导入一致）构造存量列表，迁移筛选应恰好
     * 命中 scopeContent=false 的 28 条、且不误伤其余任何一条。
     */
    private static void realData() throws Exception {
        String dir = System.getProperty("testdata.dir", "../testdata");
        File f = new File(dir, "clean_rules.json");
        if (!f.exists()) {
            System.out.println("SKIP - clean_rules.json 不存在: " + f.getPath());
            return;
        }
        String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        Object root = Json.parse(text);
        @SuppressWarnings("unchecked")
        List<Object> entries = (List<Object>) root;

        List<ReplaceRule> stored = new ArrayList<ReplaceRule>();
        List<ReplaceRule> expected = new ArrayList<ReplaceRule>();
        for (Object e : entries) {
            Map<String, Object> m = Json.asObject(e);
            String rawPattern = Json.getString(m, "pattern", null);
            if (rawPattern == null || rawPattern.trim().isEmpty()) {
                continue;
            }
            boolean isRegex = Json.getBool(m, "isRegex", true);
            String pattern = isRegex ? rawPattern : java.util.regex.Pattern.quote(rawPattern);
            String name = Json.getString(m, "name", "");
            ReplaceRule r = rule((name == null || name.trim().isEmpty()) ? rawPattern : name, pattern);
            stored.add(r);
            if (Boolean.FALSE.equals(m.get("scopeContent"))) {
                expected.add(r);
            }
        }
        check("真实数据 scopeContent=false 恰 28 条", expected.size() == 28);
        List<ReplaceRule> doomed = ReplaceRuleMigration.filterTitleOnly(stored);
        check("迁移恰命中 28 条", doomed.size() == 28);
        check("命中集合与 scopeContent=false 集合完全一致",
                doomed.containsAll(expected) && expected.containsAll(doomed));
        stored.removeAll(doomed);
        check("真实数据幂等：删后再筛为空",
                ReplaceRuleMigration.filterTitleOnly(stored).isEmpty());
    }
}
