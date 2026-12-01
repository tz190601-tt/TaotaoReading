package com.taotao.reading.util;

import com.taotao.reading.data.ReplaceRule;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * PatternPreview 的 JVM 自测（非单测框架，直接 javac/java 运行），
 * 同时包含对真实净化规则文件 clean_rules.json 的「乱码」诊断用例。
 * 运行方式（在 app/src/main/java 目录下）：
 * javac -d /tmp/pattern-preview-test com/taotao/reading/util/Json.java \
 *       com/taotao/reading/data/ReplaceRule.java \
 *       com/taotao/reading/util/ReplaceRuleImport.java \
 *       com/taotao/reading/util/PatternPreview.java \
 *       com/taotao/reading/util/PatternPreviewTest.java
 * java -cp /tmp/pattern-preview-test com.taotao.reading.util.PatternPreviewTest
 * 真实数据用例读 ../testdata/clean_rules.json（可用 -Dtestdata.dir=路径 覆盖），文件不存在则 SKIP。
 * 全部断言通过打印 PASS 并以 0 退出；任一失败打印 FAIL 并以 1 退出。
 */
public final class PatternPreviewTest {

    private static int failures = 0;

    /** 匹配字面 \\uXXXX 序列（反斜杠 + u + 4 位十六进制）。 */
    private static final Pattern LITERAL_U = Pattern.compile("\\\\u[0-9a-fA-F]{4}");

    private PatternPreviewTest() {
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
        // ---- 基础 ----
        checkEquals("null 返回空串", "", PatternPreview.preview(null));
        checkEquals("空串不变", "", PatternPreview.preview(""));
        checkEquals("普通文本不变", "去广告.*[0-9]+最新章节",
                PatternPreview.preview("去广告.*[0-9]+最新章节"));
        checkEquals("其他转义保持原样", "\\d+\\s\\n\\.\\b\\w",
                PatternPreview.preview("\\d+\\s\\n\\.\\b\\w"));
        checkEquals("末尾孤反斜杠保持原样", "abc\\", PatternPreview.preview("abc\\"));
        checkEquals("分组引用保持原样", "$1-$2", PatternPreview.preview("$1-$2"));

        // ---- \\uXXXX 解码 ----
        checkEquals("\\u3000 解码为全角空格", "x" + (char) 0x3000 + "y",
                PatternPreview.preview("x\\u3000y"));
        checkEquals("字符类内 \\uXXXX 解码", "[" + (char) 0x4E00 + "-" + (char) 0x9FA5 + "]",
                PatternPreview.preview("[\\u4e00-\\u9fa5]"));
        checkEquals("\\u0041 解码为 A", "A", PatternPreview.preview("\\u0041"));
        checkEquals("代理对合并", new String(Character.toChars(0x1F600)),
                PatternPreview.preview("\\uD83D\\uDE00"));
        checkEquals("代理对夹在文本中", "a" + new String(Character.toChars(0x1F600)) + "b",
                PatternPreview.preview("a\\uD83D\\uDE00b"));

        // ---- 解码出的不可见字符占位 ----
        checkEquals("解码控制字符 TAB 占位", "⟨U+0009⟩", PatternPreview.preview("\\u0009"));
        checkEquals("解码控制字符 ESC 占位", "⟨U+001B⟩", PatternPreview.preview("\\u001B"));
        checkEquals("解码 DEL 占位", "⟨U+007F⟩", PatternPreview.preview("\\u007F"));
        checkEquals("解码零宽空格占位", "⟨U+200B⟩", PatternPreview.preview("\\u200B"));
        checkEquals("解码 BOM/零宽不换行空格占位", "⟨U+FEFF⟩", PatternPreview.preview("\\uFEFF"));
        checkEquals("孤高代理项占位", "⟨U+D800⟩", PatternPreview.preview("\\uD800"));
        checkEquals("孤低代理项占位", "⟨U+DC00⟩", PatternPreview.preview("\\uDC00"));
        checkEquals("高代理项后非低代理不合并", "⟨U+D800⟩A",
                PatternPreview.preview("\\uD800\\u0041"));

        // ---- 原文中直接存在的不可见字符同样占位（显示层同等处理） ----
        checkEquals("原文零宽空格占位", "a⟨U+200B⟩b",
                PatternPreview.preview("a" + (char) 0x200B + "b"));
        checkEquals("原文真实 TAB 占位", "a⟨U+0009⟩b", PatternPreview.preview("a\tb"));

        // ---- 双反斜杠不得被误解码 ----
        // 运行时字符串为 \\u0041（两个反斜杠）：正则语义是字面文本 \u0041，预览保持原样
        checkEquals("\\\\u0041 保持原样", "\\\\u0041", PatternPreview.preview("\\\\u0041"));
        // 三个反斜杠 + u0042：前两个是转义反斜杠，第三个与 u 构成转义 → 解码
        checkEquals("\\\\\\u0042 前段保留后段解码", "\\\\B", PatternPreview.preview("\\\\\\u0042"));
        // 混合：\\u3000（字面）与 \u3000（转义）并存
        checkEquals("字面与转义混合", "\\\\u3000|" + (char) 0x3000,
                PatternPreview.preview("\\\\u3000|\\u3000"));

        // ---- 不完整的 \\u 序列原样保留 ----
        checkEquals("\\u 后位数不足原样", "\\u12", PatternPreview.preview("\\u12"));
        checkEquals("\\u 后非十六进制原样", "\\uZZZZ", PatternPreview.preview("\\uZZZZ"));
        checkEquals("\\u 在末尾原样", "end\\u", PatternPreview.preview("end\\u"));

        // ---- 真实数据诊断：坐实「显示问题、非数据损坏」 ----
        String dir = System.getProperty("testdata.dir", "../testdata");
        File f = new File(dir, "clean_rules.json");
        if (f.isFile()) {
            String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);

            // 路径一：App 自己的 Json.parse 直读全部条目
            List<Object> entries = Json.asArray(Json.parse(text));
            checkEquals("诊断 条目总数", 1176, entries.size());
            int fffdInPattern = 0;
            int literalUEntries = 0;
            int controlChars = 0;
            int zwspChars = 0;
            for (Object e : entries) {
                Map<String, Object> m = Json.asObject(e);
                String p = Json.getString(m, "pattern", "");
                if (p == null) {
                    p = "";
                }
                fffdInPattern += countChar(p, '�');
                if (LITERAL_U.matcher(p).find()) {
                    literalUEntries++;
                }
                for (int k = 0; k < p.length(); k++) {
                    char ch = p.charAt(k);
                    if (ch < 0x20 || ch == 0x7F) {
                        controlChars++;
                    }
                    if (ch == 0x200B) {
                        zwspChars++;
                    }
                }
            }
            System.out.println("诊断(Json.parse): U+FFFD=" + fffdInPattern
                    + " 含字面\\uXXXX条数=" + literalUEntries
                    + " 控制字符=" + controlChars
                    + " 原始U+200B=" + zwspChars);
            check("诊断 pattern 不含 U+FFFD（数据未损坏）", fffdInPattern == 0);
            checkEquals("诊断 含字面 \\uXXXX 的条数", 47, literalUEntries);
            checkEquals("诊断 控制字符总数", 6, controlChars);
            check("诊断 存在原始 U+200B 不可见字符", zwspChars > 0);

            // 路径二：App 实际导入路径 ReplaceRuleImport.parse
            ReplaceRuleImport.Result real = ReplaceRuleImport.parse(text);
            System.out.println("诊断(ReplaceRuleImport): rules=" + real.rules.size()
                    + " skippedInvalid=" + real.skippedInvalid
                    + " skippedScoped=" + real.skippedScoped);
            check("诊断 导入成功 >1100 条", real.rules.size() > 1100);
            boolean anyFffd = false;
            boolean previewClean = true;
            boolean foundU3000 = false;
            boolean u3000Decoded = false;
            for (ReplaceRule r : real.rules) {
                if (countChar(nn(r.pattern), '�') > 0 || countChar(nn(r.replacement), '�') > 0) {
                    anyFffd = true;
                }
                String pv = PatternPreview.preview(r.pattern);
                for (int k = 0; k < pv.length(); k++) {
                    char ch = pv.charAt(k);
                    if (ch < 0x20 || ch == 0x7F || ch == 0x200B || ch == '�') {
                        previewClean = false;
                    }
                }
                if (nn(r.pattern).contains("\\u3000")) {
                    foundU3000 = true;
                    if (pv.indexOf((char) 0x3000) >= 0 && !pv.contains("\\u3000")) {
                        u3000Decoded = true;
                    }
                }
            }
            check("诊断 入库 pattern/replacement 不含 U+FFFD", !anyFffd);
            check("诊断 预览无控制字符/零宽空格/替换符残留", previewClean);
            check("诊断 存在含 \\u3000 的规则", foundU3000);
            check("诊断 \\u3000 预览已解码为全角空格", u3000Decoded);
            System.out.println("诊断结论: 数据本身未损坏（U+FFFD=0），列表「乱码」是显示问题——"
                    + "字面 \\uXXXX 正则转义被原样显示 + U+200B 等不可见字符无字形。");
        } else {
            System.out.println("SKIP - 真实数据文件不存在: " + f.getPath());
        }

        // ---- 结论 ----
        if (failures == 0) {
            System.out.println("PASS");
        } else {
            System.out.println("FAIL (" + failures + " assertions failed)");
            System.exit(1);
        }
    }

    private static int countChar(String s, char target) {
        int c = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == target) {
                c++;
            }
        }
        return c;
    }

    private static String nn(String s) {
        return s == null ? "" : s;
    }
}
