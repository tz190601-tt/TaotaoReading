package com.taotao.reading.util;

import com.taotao.reading.data.ReplaceRule;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * BuiltinCleanupRules 的 JVM 自测（非单测框架，直接 javac/java 运行）。
 * 覆盖播种判重四情形（空集补 6 / 全有补 0 / 缺 1 只补 1 / 重复执行幂等）
 * 与 6 条规则的功能用例（脚手架/汤面签名/星号段清除、正常文本零误伤）。
 * 全部断言通过打印 PASS 并以 0 退出；任一失败打印 FAIL 并以 1 退出。
 */
public final class BuiltinCleanupRulesTest {

    private static int failures = 0;

    private BuiltinCleanupRulesTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static ReplaceRule named(String name) {
        ReplaceRule r = new ReplaceRule();
        r.name = name;
        r.pattern = "用户自己的pattern";
        r.replacement = "";
        r.enabled = true;
        return r;
    }

    private static List<ReplaceRules.Rule> engineRules() {
        List<ReplaceRules.Rule> out = new ArrayList<ReplaceRules.Rule>();
        for (ReplaceRule r : BuiltinCleanupRules.builtinRules()) {
            out.add(new ReplaceRules.Rule(r.name, r.pattern, r.replacement, r.enabled));
        }
        return out;
    }

    private static String applyAll(String text) {
        return ReplaceRules.apply(text, engineRules());
    }

    public static void main(String[] args) {
        check("内置恰 6 条", BuiltinCleanupRules.builtinSize() == 6);

        List<ReplaceRule> builtin = BuiltinCleanupRules.builtinRules();
        List<String> names = new ArrayList<String>();
        for (ReplaceRule r : builtin) {
            names.add(r.name);
        }
        check("内置顺序与规则包 order 9001-9006 一致", names.equals(Arrays.asList(
                "🧹残留脚手架清除", "🧹孤儿碎片清除·前置", "🧹孤儿碎片清除·落单",
                "🧹汤面签名清除", "🧹残留标记清除", "🧹星号乱码段清除")));
        boolean fieldsOk = true;
        for (ReplaceRule r : builtin) {
            fieldsOk &= "".equals(r.replacement) && r.enabled
                    && r.pattern != null && !r.pattern.isEmpty();
        }
        check("内置规则 replacement 恒空、enabled=true、pattern 非空", fieldsOk);

        // 情形 1：空规则集 → 补 6 条
        check("空集补 6 条",
                BuiltinCleanupRules.missingFrom(new ArrayList<ReplaceRule>()).size() == 6);
        check("null 集补 6 条", BuiltinCleanupRules.missingFrom(null).size() == 6);

        // 情形 2：已有全部 6 条（同 name+pattern）→ 补 0 条；禁用状态也算已有
        List<ReplaceRule> full = new ArrayList<ReplaceRule>();
        for (ReplaceRule r : builtin) {
            ReplaceRule copy = new ReplaceRule();
            copy.name = r.name;
            copy.pattern = r.pattern;
            copy.replacement = r.replacement;
            copy.enabled = false; // 用户已导入并禁用，仍不许重复播种/改状态
            full.add(copy);
        }
        check("全有（含禁用）补 0 条", BuiltinCleanupRules.missingFrom(full).isEmpty());

        // v2.2.1 新口径：同名但 pattern 不同 → 不算已有，仍要补
        // （主包 15 组重名规则靠 pattern 区分，判重必须带 pattern）
        List<ReplaceRule> sameNameDiffPattern = new ArrayList<ReplaceRule>();
        for (ReplaceRule r : builtin) {
            sameNameDiffPattern.add(named(r.name));
        }
        check("同名不同 pattern 仍补 6 条",
                BuiltinCleanupRules.missingFrom(sameNameDiffPattern).size() == 6);

        // 情形 3：已有 5 条（缺第 6 条星号乱码段——第二个规则包未导入的真实情形）→ 只补那 1 条
        List<ReplaceRule> five = new ArrayList<ReplaceRule>(full.subList(0, 5));
        List<ReplaceRule> miss1 = BuiltinCleanupRules.missingFrom(five);
        check("缺 1 条时只补 1 条", miss1.size() == 1);
        check("补的正是星号乱码段清除",
                miss1.size() == 1 && "🧹星号乱码段清除".equals(miss1.get(0).name));

        // 情形 4：幂等——补完再算，缺失为空
        List<ReplaceRule> after = new ArrayList<ReplaceRule>(five);
        after.addAll(miss1);
        check("幂等：补后再算为空", BuiltinCleanupRules.missingFrom(after).isEmpty());
        List<ReplaceRule> after2 = new ArrayList<ReplaceRule>();
        after2.addAll(BuiltinCleanupRules.missingFrom(after2));
        check("幂等：从空集播种后第二次补 0 条",
                BuiltinCleanupRules.missingFrom(after2).isEmpty());

        // 无关规则不影响判重
        List<ReplaceRule> mixed = new ArrayList<ReplaceRule>();
        mixed.add(named("去广告"));
        check("只有无关规则时仍补 6 条", BuiltinCleanupRules.missingFrom(mixed).size() == 6);

        // ---- 功能用例：6 条规则经引擎实际应用 ----
        // 残留脚手架（规则 #02 还原失败漏出的形态）整段清除；
        // 尾部 \S{0,3} 吃掉 $3 碎片后以空格为界停住（与原规则包桌面实测语义一致）
        check("脚手架清除", "前文 后文".equals(
                applyAll("前文🅱？！：汤面内容🅱ab🅰中段🅰cd 后文")));
        // 孤儿碎片（🅰…🅱 之间）连同残留标记一并清除
        check("孤儿碎片+残留标记清除", "甲丙".equals(applyAll("甲🅰xyz🅱丙")));
        // 汤面签名段清除
        StringBuilder soup = new StringBuilder("补快凌万八九勃勃波插潮成人床洞龟国军黄激");
        for (int i = 0; i < 90; i++) {
            soup.append('啊');
        }
        soup.append("液体性器uc");
        check("汤面签名清除", "正文".equals(applyAll(soup + "正文")));
        // 星号乱码段清除（《活着》第一、二章实见形态）
        check("星号长段清除", "他说然后继续".equals(
                applyAll("他说*沂怯滞纯煊纸粽牛毛鹗悄歉鼋*然后继续")));
        check("星号短段清除", "前后".equals(applyAll("前*坏健*后")));
        // 零误伤：正常文本、算式、分隔线、单字星号段都不动
        String normal = "福贵老了，坐在田边，3*5=15 是他算过的账。";
        check("正常文本零误伤", normal.equals(applyAll(normal)));
        check("星号分隔线不动", "上***下".equals(applyAll("上***下")));
        check("单字星号段不动", "前*坏*后".equals(applyAll("前*坏*后")));

        System.out.println(failures == 0 ? "PASS" : "FAIL (" + failures + ")");
        System.exit(failures == 0 ? 0 : 1);
    }
}
