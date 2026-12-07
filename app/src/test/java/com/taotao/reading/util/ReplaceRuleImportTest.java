package com.taotao.reading.util;

import com.taotao.reading.data.ReplaceRule;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * ReplaceRuleImport 的 JVM 自测（非单测框架，直接 javac/java 运行）。
 * 运行方式（在 app/src/main/java 目录下）：
 * javac -d /tmp/replace-import-test com/taotao/reading/util/Json.java \
 *       com/taotao/reading/data/ReplaceRule.java \
 *       com/taotao/reading/util/ReplaceRuleImport.java \
 *       com/taotao/reading/util/ReplaceRuleImportTest.java
 * java -cp /tmp/replace-import-test com.taotao.reading.util.ReplaceRuleImportTest
 * 真实数据用例读 ../testdata/clean_rules.json（可用 -Dtestdata.dir=路径 覆盖），文件不存在则 SKIP。
 * 全部断言通过打印 PASS 并以 0 退出；任一失败打印 FAIL 并以 1 退出。
 */
public final class ReplaceRuleImportTest {

    private static int failures = 0;

    private ReplaceRuleImportTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static void checkEquals(String name, Object expected, Object actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (!ok) {
            System.out.println("  expected: " + expected);
            System.out.println("  actual:   " + actual);
        }
        check(name, ok);
    }

    public static void main(String[] args) throws Exception {
        // ---- 字段映射 ----
        ReplaceRuleImport.Result r1 = ReplaceRuleImport.parse(
                "[{\"name\":\"去广告\",\"pattern\":\"广告.*\",\"replacement\":\"\","
                        + "\"isRegex\":true,\"isEnabled\":false,\"order\":3}]");
        checkEquals("字段映射 条数", 1, r1.rules.size());
        checkEquals("字段映射 跳过数", 0, r1.skippedInvalid + r1.skippedScoped);
        ReplaceRule a = r1.rules.get(0);
        checkEquals("字段映射 name", "去广告", a.name);
        checkEquals("字段映射 pattern", "广告.*", a.pattern);
        checkEquals("字段映射 replacement", "", a.replacement);
        checkEquals("字段映射 isEnabled=false", false, a.enabled);

        // ---- 缺省值：isEnabled 缺省 true、name 空用 pattern 兜底、replacement 缺失按 "" ----
        ReplaceRuleImport.Result r2 = ReplaceRuleImport.parse(
                "[{\"pattern\":\"xyz\"},{\"name\":\"  \",\"pattern\":\"abc\",\"replacement\":\"R\"}]");
        checkEquals("缺省值 条数", 2, r2.rules.size());
        checkEquals("isEnabled 缺省 true", true, r2.rules.get(0).enabled);
        checkEquals("name 缺失用 pattern 兜底", "xyz", r2.rules.get(0).name);
        checkEquals("replacement 缺失按空串", "", r2.rules.get(0).replacement);
        checkEquals("name 空白用 pattern 兜底", "abc", r2.rules.get(1).name);

        // ---- isRegex=false：pattern 按字面量 quote 转义 ----
        ReplaceRuleImport.Result r3 = ReplaceRuleImport.parse(
                "[{\"name\":\"字面量\",\"pattern\":\"a.b(c)\",\"replacement\":\"X\",\"isRegex\":false}]");
        checkEquals("isRegex=false 条数", 1, r3.rules.size());
        checkEquals("isRegex=false 转义存储", Pattern.quote("a.b(c)"), r3.rules.get(0).pattern);
        // 转义后语义：只命中字面文本，不命中正则等价文本
        Pattern quoted = Pattern.compile(r3.rules.get(0).pattern);
        check("quote 后命中字面量", quoted.matcher("a.b(c)").find());
        check("quote 后不命中正则解释", !quoted.matcher("axb(c)").find());

        // ---- 非法跳过：非法正则 / 空 pattern / 缺 pattern / 非对象条目 ----
        ReplaceRuleImport.Result r4 = ReplaceRuleImport.parse(
                "[{\"pattern\":\"([\"},{\"pattern\":\"\"},{\"name\":\"无pattern\"},\"junk\","
                        + "{\"pattern\":\"ok.*\"}]");
        checkEquals("非法跳过 成功条数", 1, r4.rules.size());
        checkEquals("非法跳过 skippedInvalid", 4, r4.skippedInvalid);
        checkEquals("非法跳过 skippedScoped", 0, r4.skippedScoped);

        // ---- 带 scope 跳过计数 ----
        ReplaceRuleImport.Result r5 = ReplaceRuleImport.parse(
                "[{\"pattern\":\"a\",\"scope\":\"某本书\"},"
                        + "{\"pattern\":\"b\",\"scopeContent\":\"标题范围\"},"
                        + "{\"pattern\":\"c\",\"scope\":\"\"},"
                        + "{\"pattern\":\"d\",\"scope\":\"\",\"scopeContent\":true,\"scopeTitle\":true}]");
        checkEquals("scope 跳过 成功条数", 2, r5.rules.size());
        checkEquals("scope 跳过 skippedScoped", 2, r5.skippedScoped);
        // 上面第 4 条：scopeContent/scopeTitle 是 Legado 布尔标志、scope 为空 → 不算带范围，应成功导入
        checkEquals("布尔 scope 标志不误杀", "d", r5.rules.get(1).pattern);

        // ---- order 升序排序（缺失按 0，稳定排序） ----
        ReplaceRuleImport.Result r6 = ReplaceRuleImport.parse(
                "[{\"name\":\"o3\",\"pattern\":\"p3\",\"order\":3},"
                        + "{\"name\":\"o1\",\"pattern\":\"p1\",\"order\":1},"
                        + "{\"name\":\"o2\",\"pattern\":\"p2\",\"order\":2}]");
        checkEquals("order 排序 1", "o1", r6.rules.get(0).name);
        checkEquals("order 排序 2", "o2", r6.rules.get(1).name);
        checkEquals("order 排序 3", "o3", r6.rules.get(2).name);
        ReplaceRuleImport.Result r6b = ReplaceRuleImport.parse(
                "[{\"name\":\"o5\",\"pattern\":\"q5\",\"order\":5},"
                        + "{\"name\":\"m1\",\"pattern\":\"qm1\"},"
                        + "{\"name\":\"m2\",\"pattern\":\"qm2\"},"
                        + "{\"name\":\"om1\",\"pattern\":\"q-1\",\"order\":-1}]");
        checkEquals("order 稳定排序 -1 在前", "om1", r6b.rules.get(0).name);
        checkEquals("order 稳定排序 缺失保持原序 1", "m1", r6b.rules.get(1).name);
        checkEquals("order 稳定排序 缺失保持原序 2", "m2", r6b.rules.get(2).name);
        checkEquals("order 稳定排序 5 在后", "o5", r6b.rules.get(3).name);

        // ---- 单对象输入 ----
        ReplaceRuleImport.Result r7 = ReplaceRuleImport.parse(
                "{\"name\":\"单条\",\"pattern\":\"solo\",\"replacement\":\"S\"}");
        checkEquals("单对象 条数", 1, r7.rules.size());
        checkEquals("单对象 name", "单条", r7.rules.get(0).name);

        // ---- 整体非法输入不抛异常、返回空结果 ----
        checkEquals("非法 JSON 空结果", 0, ReplaceRuleImport.parse("{not json").rules.size());
        checkEquals("null 输入空结果", 0, ReplaceRuleImport.parse(null).rules.size());
        checkEquals("顶层字符串空结果", 0, ReplaceRuleImport.parse("\"hi\"").rules.size());

        // ---- 导出再解析往返 ----
        List<ReplaceRule> src = new ArrayList<ReplaceRule>();
        ReplaceRule e1 = new ReplaceRule();
        e1.name = "规则一";
        e1.pattern = "foo(\\d+)";
        e1.replacement = "bar$1";
        e1.enabled = true;
        src.add(e1);
        ReplaceRule e2 = new ReplaceRule();
        e2.name = "规则二";
        e2.pattern = Pattern.quote("a.b");
        e2.replacement = "";
        e2.enabled = false;
        src.add(e2);
        String exported = ReplaceRuleImport.toLegadoJson(src);
        check("导出含 isRegex:true", exported.contains("\"isRegex\":true"));
        check("导出含 scope 空串", exported.contains("\"scope\":\"\""));
        ReplaceRuleImport.Result rt = ReplaceRuleImport.parse(exported);
        checkEquals("往返 条数", 2, rt.rules.size());
        checkEquals("往返 无跳过", 0, rt.skippedInvalid + rt.skippedScoped);
        checkEquals("往返 name", "规则一", rt.rules.get(0).name);
        checkEquals("往返 pattern", "foo(\\d+)", rt.rules.get(0).pattern);
        checkEquals("往返 replacement", "bar$1", rt.rules.get(0).replacement);
        checkEquals("往返 enabled", true, rt.rules.get(0).enabled);
        checkEquals("往返 quote pattern 不变", Pattern.quote("a.b"), rt.rules.get(1).pattern);
        checkEquals("往返 enabled=false", false, rt.rules.get(1).enabled);
        checkEquals("空列表导出为 []", "[]", ReplaceRuleImport.toLegadoJson(null));

        // ---- 真实数据：luanmuc 配套净化规则 ----
        String dir = System.getProperty("testdata.dir", "../testdata");
        File f = new File(dir, "clean_rules.json");
        if (f.isFile()) {
            String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            ReplaceRuleImport.Result real = ReplaceRuleImport.parse(text);
            System.out.println("real data: rules=" + real.rules.size()
                    + " skippedInvalid=" + real.skippedInvalid
                    + " skippedScoped=" + real.skippedScoped);
            check("真实数据 成功 >1100 条", real.rules.size() > 1100);
            check("真实数据 skippedScoped >=10", real.skippedScoped >= 10);
        } else {
            System.out.println("SKIP - 真实数据文件不存在: " + f.getPath());
        }

        // ---- v2.0.1 导入判重 dedupe ----
        {
            ReplaceRuleImport.Result r = ReplaceRuleImport.parse(
                    "[{\"name\":\"甲\",\"pattern\":\"a\",\"replacement\":\"b\"},"
                    + "{\"name\":\"甲\",\"pattern\":\"a\",\"replacement\":\"b\"},"
                    + "{\"name\":\"甲\",\"pattern\":\"a2\",\"replacement\":\"b\"},"
                    + "{\"name\":\"乙\",\"pattern\":\"c\",\"replacement\":\"d\"}]");
            check("判重前置 解析 4 条", r.rules.size() == 4);
            List<ReplaceRule> existing = new ArrayList<ReplaceRule>();
            ReplaceRule e = new ReplaceRule();
            e.name = "乙"; e.pattern = "c"; e.replacement = "d"; e.enabled = false;
            existing.add(e);
            ReplaceRuleImport.dedupe(r, existing);
            check("判重 与存量全同剔除（enabled 不同也算重复）",
                    r.skippedDuplicate >= 1);
            check("判重 本批重复剔除后剩 2 条", r.rules.size() == 2);
            check("判重 同名不同 pattern 不误杀",
                    r.rules.size() == 2 && "a2".equals(r.rules.get(1).pattern));
            ReplaceRuleImport.Result rd = ReplaceRuleImport.parse(
                    "[{\"name\":\"丙\",\"pattern\":\"x\",\"replacement\":\"y\"}]");
            ReplaceRuleImport.dedupe(rd, null);
            check("判重 存量为 null 不炸、零剔除",
                    rd.rules.size() == 1 && rd.skippedDuplicate == 0);
        }

        // ---- 结论 ----
        if (failures == 0) {
            System.out.println("PASS");
        } else {
            System.out.println("FAIL (" + failures + " assertions failed)");
            System.exit(1);
        }
    }
}
