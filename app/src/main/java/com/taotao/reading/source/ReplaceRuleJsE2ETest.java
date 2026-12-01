package com.taotao.reading.source;

import com.taotao.reading.data.ReplaceRule;
import com.taotao.reading.util.ReplaceRuleImport;
import com.taotao.reading.util.ReplaceRules;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 净化规则 @js: 替换的端到端 JVM 自测：经 JsEngine 真求值器接线后，
 * Legado 的 JS 替换规则（如简繁转换）应真正变换文本，而不是把脚本源码写进正文
 * （v1.0.2 真机「打开书还是乱码」根因回归）。
 *
 * 真实数据用例读 ../testdata/clean_rules.json（可用 -Dtestdata.dir=路径 覆盖），
 * 文件不存在则 SKIP（与 ReplaceRuleImportTest 同约定）。
 *
 * 注意：全量回放只断言与正则方言无关的性质（无脚本残留、简繁真变换）。
 * 社区规则按 Android（ICU 正则，\w 含汉字）语义编写，JVM 的 \w 仅 ASCII，
 * 个别规则（如「#08 标点」中 [^\n\w...]{3,}$ 一支）在 JVM 上会误伤中文行、
 * 在真机上不会——故 JVM 上不对全量回放的正文保留程度做断言，真机为准。
 */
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

        // 简繁转换型：全文匹配 + @js: 脚本（luanmuc「简繁转换#JS」的等价缩略版）
        String jsFanJian = "@js:\nvar r = result\n"
                + "r=r.replace(/們/g,'们')\n"
                + "r=r.replace(/個/g,'个')\n"
                + "r=r.replace(/夢/g,'梦')\n"
                + "r=r.replace(/妳/g,'你')\n"
                + "r=r.replace(/這/g,'这')";
        checkEquals("简繁脚本真变换", "他们每个人都有个梦想，你呢？这就是青春",
                ReplaceRules.apply("他們每個人都有個夢想，妳呢？這就是青春",
                        Arrays.asList(rule("(.|\n)*", jsFanJian))));

        // 标题转数字型：局部匹配 + @js: 脚本（「js中文标题转数字」的等价缩略版）
        String jsTitle = "@js:\nvar r = result\n"
                + "r=r.replace(/十二/g,'12')\n"
                + "r=r.replace(/一/g,'1')";
        checkEquals("标题脚本只变换匹配段", "第12章 开始",
                ReplaceRules.apply("第十二章 开始",
                        Arrays.asList(rule("^.*(?=(章|节|回)" + " )", jsTitle))));

        // 脚本抛错：保留原文，不毁文
        checkEquals("脚本抛错保留原文", "他們",
                ReplaceRules.apply("他們",
                        Arrays.asList(rule("他", "@js:throw new Error('x')"))));

        // 真实规则集全量回放：正常正文过全部导入规则不得出现脚本源码
        String dir = System.getProperty("testdata.dir", "../testdata");
        File f = new File(dir, "clean_rules.json");
        if (!f.isFile()) {
            System.out.println("SKIP - clean_rules.json 不存在: " + f.getPath());
        } else {
            String json = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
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

            // 导入后的 @js: 子集（标题专用规则已被导入器按 scopeContent=false 剔除）
            // 对繁体句应真变换出简体，而不是留下脚本源码
            List<ReplaceRules.Rule> jsOnly = new ArrayList<>();
            for (ReplaceRules.Rule r : all) {
                if (r.replacement != null && r.replacement.trim().startsWith("@js:")) {
                    jsOnly.add(r);
                }
            }
            check("@js: 子集非空", !jsOnly.isEmpty());
            // 真实「简繁转换#JS」脚本只转换其列出的字（妳/個/壹/隻等），按其实际语义断言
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
