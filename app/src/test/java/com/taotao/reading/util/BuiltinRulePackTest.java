package com.taotao.reading.util;

import com.taotao.reading.data.ReplaceRule;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * BuiltinRulePack（v2.2.1 全套内置净化规则）的 JVM 自测。
 * 数据源 taotao-rules-latest-v4.json 共 1182 条，按导入同口径转换后
 * 保留 1132 条（47 条带 scope 跳过、3 条 Java 正则编译失败跳过——与
 * 手动导入的落库集合一致）；本测试锁定条数、文件顺序、(name,pattern)
 * 判重与「主包播种后清理包补 0 条」的衔接不变量。
 */
public final class BuiltinRulePackTest {

    private static int failures = 0;

    private BuiltinRulePackTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    public static void main(String[] args) {
        check("内置条数 1132（1182 - 47 scope - 3 无效）", BuiltinRulePack.builtinSize() == 1132);
        List<ReplaceRule> all = BuiltinRulePack.builtinRules();
        check("builtinRules 条数一致", all.size() == 1132);

        // 文件顺序：首条与末条
        check("首条为包内第一条", "🌈正文非首尾的广告".equals(all.get(0).name));
        check("末条为包内最后一条", "🧹星号乱码段清除".equals(all.get(all.size() - 1).name));

        // (name, pattern) 全包唯一（15 组重名靠 pattern 区分，2 条空名已以 pattern 兜底为名）
        Set<String> keys = new HashSet<String>();
        boolean unique = true;
        for (ReplaceRule r : all) {
            if (!keys.add(r.name + '' + r.pattern)) unique = false;
        }
        check("(name,pattern) 全包唯一", unique);

        // 空名兜底：至少两条规则的 name 等于其 pattern（原包 id 356/369 空名）
        int fallback = 0;
        for (ReplaceRule r : all) {
            if (r.name != null && r.name.equals(r.pattern)) fallback++;
        }
        check("空名以 pattern 兜底（>=2 条）", fallback >= 2);

        // 全部 pattern 可编译、replacement 非 null、enabled 与包一致（全 true）
        boolean ok = true;
        for (ReplaceRule r : all) {
            try {
                Pattern.compile(r.pattern);
            } catch (Exception e) {
                ok = false;
            }
            if (r.replacement == null || !r.enabled) ok = false;
        }
        check("全部 pattern 可编译且字段完整", ok);

        // 清理 6 条位于包末尾 6 位且顺序与 BuiltinCleanupRules 一致
        List<ReplaceRule> cleanup = BuiltinCleanupRules.builtinRules();
        boolean tailOk = cleanup.size() == 6;
        for (int i = 0; i < cleanup.size() && tailOk; i++) {
            ReplaceRule a = all.get(all.size() - 6 + i);
            ReplaceRule b = cleanup.get(i);
            tailOk = a.name.equals(b.name) && a.pattern.equals(b.pattern);
        }
        check("清理 6 条在主包末尾且逐条一致", tailOk);

        // 衔接不变量：主包全量存在时，清理包缺失为 0（全新装不重复播种）
        check("主包播种后清理包补 0 条", BuiltinCleanupRules.missingFrom(all).isEmpty());

        // 判重：空集全补 / 全有补 0 / 幂等
        check("空集补 1132 条", BuiltinRulePack.missingFrom(new ArrayList<ReplaceRule>()).size() == 1132);
        check("null 集补 1132 条", BuiltinRulePack.missingFrom(null).size() == 1132);
        check("全有补 0 条", BuiltinRulePack.missingFrom(all).isEmpty());
        List<ReplaceRule> after = new ArrayList<ReplaceRule>();
        after.addAll(BuiltinRulePack.missingFrom(after));
        check("幂等：播种后再算为空", BuiltinRulePack.missingFrom(after).isEmpty());

        // 判重只认 (name, pattern)：同组合不同 replacement/禁用态算已有；
        // 同名不同 pattern 不算已有
        List<ReplaceRule> mutated = new ArrayList<ReplaceRule>();
        for (ReplaceRule r : all) {
            ReplaceRule c = new ReplaceRule();
            c.name = r.name;
            c.pattern = r.pattern;
            c.replacement = "用户改过的替换";
            c.enabled = false;
            mutated.add(c);
        }
        check("同组合改 replacement/禁用仍补 0 条", BuiltinRulePack.missingFrom(mutated).isEmpty());
        List<ReplaceRule> diffPattern = new ArrayList<ReplaceRule>();
        for (ReplaceRule r : all) {
            ReplaceRule c = new ReplaceRule();
            c.name = r.name;
            c.pattern = r.pattern + "x";
            c.replacement = r.replacement;
            c.enabled = true;
            diffPattern.add(c);
        }
        check("同名不同 pattern 仍全补", BuiltinRulePack.missingFrom(diffPattern).size() == 1132);

        System.out.println(failures == 0 ? "PASS" : "FAIL (" + failures + ")");
        System.exit(failures == 0 ? 0 : 1);
    }
}
