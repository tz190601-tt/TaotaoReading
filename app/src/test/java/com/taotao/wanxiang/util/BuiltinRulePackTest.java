package com.taotao.wanxiang.util;

import com.taotao.wanxiang.data.ReplaceRule;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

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

        check("首条为包内第一条", "🌈正文非首尾的广告".equals(all.get(0).name));
        check("末条为包内最后一条", "🧹星号乱码段清除".equals(all.get(all.size() - 1).name));

        Set<String> keys = new HashSet<String>();
        boolean unique = true;
        for (ReplaceRule r : all) {
            if (!keys.add(r.name + '' + r.pattern)) unique = false;
        }
        check("(name,pattern) 全包唯一", unique);

        int fallback = 0;
        for (ReplaceRule r : all) {
            if (r.name != null && r.name.equals(r.pattern)) fallback++;
        }
        check("空名以 pattern 兜底（>=2 条）", fallback >= 2);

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

        List<ReplaceRule> cleanup = BuiltinCleanupRules.builtinRules();
        boolean tailOk = cleanup.size() == 6;
        for (int i = 0; i < cleanup.size() && tailOk; i++) {
            ReplaceRule a = all.get(all.size() - 6 + i);
            ReplaceRule b = cleanup.get(i);
            tailOk = a.name.equals(b.name) && a.pattern.equals(b.pattern);
        }
        check("清理 6 条在主包末尾且逐条一致", tailOk);

        check("主包播种后清理包补 0 条", BuiltinCleanupRules.missingFrom(all).isEmpty());

        check("空集补 1132 条", BuiltinRulePack.missingFrom(new ArrayList<ReplaceRule>()).size() == 1132);
        check("null 集补 1132 条", BuiltinRulePack.missingFrom(null).size() == 1132);
        check("全有补 0 条", BuiltinRulePack.missingFrom(all).isEmpty());
        List<ReplaceRule> after = new ArrayList<ReplaceRule>();
        after.addAll(BuiltinRulePack.missingFrom(after));
        check("幂等：播种后再算为空", BuiltinRulePack.missingFrom(after).isEmpty());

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
