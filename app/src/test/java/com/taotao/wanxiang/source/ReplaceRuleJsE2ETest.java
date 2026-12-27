package com.taotao.wanxiang.source;

import com.taotao.wanxiang.data.ReplaceRule;
import com.taotao.wanxiang.util.BuiltinRulePack;
import com.taotao.wanxiang.util.ReplaceRuleImport;
import com.taotao.wanxiang.util.ReplaceRules;
import com.taotao.wanxiang.util.RuleSamples;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class ReplaceRuleJsE2ETest {

    private static int failures = 0;

    private ReplaceRuleJsE2ETest() {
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
            System.out.println(" expected: " + expected);
            System.out.println(" actual:   " + actual);
        }
        check(name, ok);
    }

    private static ReplaceRules.Rule rule(String pattern, String replacement) {
        return new ReplaceRules.Rule("t", pattern, replacement, true);
    }

    public static void main(String[] args) throws Exception {
        JsEngine.installIntoReplaceRules();
        check("求值器已接线", ReplaceRules.jsEvaluator != null);
        checkEquals("同规则多次求值不共享脚本变量和原型", "甲1乙1",
                ReplaceRules.apply("甲乙", Arrays.asList(rule(".",
                        "@js:Object.prototype.used = (Object.prototype.used || 0)+1; result + ({}).used"))));
        checkEquals("跨规则复用不串脚本", "丙丙", ReplaceRules.apply("甲甲",
                Arrays.asList(rule("甲", "@js:'乙'"), rule("乙", "@js:'丙'"))));

        String jsFanJian = "@js:\nvar r = result\n"
                + "r=r.replace(/們/g,'们')\n"
                + "r=r.replace(/個/g,'个')\n"
                + "r=r.replace(/夢/g,'梦')\n"
                + "r=r.replace(/妳/g,'你')\n"
                + "r=r.replace(/這/g,'这')";
        checkEquals("简繁脚本真变换", "他们每个人都有个梦想，你呢？这就是青春",
                ReplaceRules.apply("他們每個人都有個夢想，妳呢？這就是青春",
                        Arrays.asList(rule("(.|\n)*", jsFanJian))));

        String jsTitle = "@js:\nvar r = result\n"
                + "r=r.replace(/十二/g,'12')\n"
                + "r=r.replace(/一/g,'1')";
        checkEquals("标题脚本只变换匹配段", "第12章 开始",
                ReplaceRules.apply("第十二章 开始",
                        Arrays.asList(rule("^.*(?=(章|节|回)" + " )", jsTitle))));

        checkEquals("脚本抛错保留原文", "他們",
                ReplaceRules.apply("他們",
                        Arrays.asList(rule("他", "@js:throw new Error('x')"))));

        List<ReplaceRules.Rule> unicodeRules = new ArrayList<>();
        for (ReplaceRule r : BuiltinRulePack.builtinRules()) {
            unicodeRules.add(new ReplaceRules.Rule(r.name, "(?U)" + r.pattern, r.replacement, r.enabled));
        }
        String sample = "周六清晨，门外来了一位客人。\n她把书包挂在椅背上，摊开地图。\n"
                + "“我打算下周再出发。”她说。\n大家纷纷点头。";
        checkEquals("Unicode 字符类下内置规则保留中文段落与对话", sample,
                new ReplaceRules().applyChapter(sample, unicodeRules, () -> false));

        {
            String json = RuleSamples.read();
            ReplaceRuleImport.Result parsed = ReplaceRuleImport.parse(json);
            List<ReplaceRules.Rule> all = new ArrayList<>();
            for (ReplaceRule rr : parsed.rules) {
                if (rr.enabled) {
                    all.add(new ReplaceRules.Rule(rr.name, rr.pattern, rr.replacement, true));
                }
            }
            String prose = "外殿。\n日月星三殿中央。\n有一座三层的秀气阁楼立于清晨薄雾中。\n"
                    + "朦胧的牌匾上写着：\u3010明阁\u3011二字。\n明阁是外殿举行例会之地。\n"
                    + "每月底储太子便会召集五大太保和十三位守堂开例会，商议下月学社的日常管理事项。\n"
                    + "这一日。\n又是例会之日。\n一道道身影拾级而上，面色忧虑的入阁。";
            String out = ReplaceRules.apply(prose, all);
            check("全量回放无 @js: 残留", out != null && !out.contains("@js:"));
            check("全量回放无脚本源码残留", out != null && !out.contains("r.replace("));

            List<ReplaceRules.Rule> jsOnly = new ArrayList<>();
            for (ReplaceRules.Rule r : all) {
                if (r.replacement != null && r.replacement.trim().startsWith("@js:")) {
                    jsOnly.add(r);
                }
            }
            check("@js: 子集非空", !jsOnly.isEmpty());

            String converted = ReplaceRules.apply("妳的個子壹隻", jsOnly);
            check("@js: 子集繁转简生效", converted != null
                    && converted.contains("你的个子") && converted.contains("一只"));
            check("@js: 子集无脚本残留", converted != null && !converted.contains("@js:"));
        }

        if (failures == 0) {
            System.out.println("PASS");
        } else {
            System.out.println("FAIL (" + failures + " assertions failed)");
            System.exit(1);
        }
    }
}
