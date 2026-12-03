package com.taotao.reading.source;

import java.nio.charset.Charset;

/**
 * CharsetDecider 单测（v1.1.2）：GBK 样本、URL 选项 charset 解析、
 * Content-Type/meta 优先级、强制 charset 判错时的 U+FFFD 兜底重试、
 * UTF-8 正常路径、gbk 关键词编码。
 */
public final class CharsetDeciderTest {

    private static int failures = 0;

    private CharsetDeciderTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static final String PROSE = "余华《活着》：福贵年轻时嗜赌成性，终于赌光了家业一贫如洗。";

    public static void main(String[] args) throws Exception {
        Charset gbk = Charset.forName("GBK");
        byte[] gbkBytes = ("<html><head><title>活着</title></head><body>" + PROSE + "</body></html>")
                .getBytes(gbk);
        byte[] utf8Bytes = ("<html><body>" + PROSE + "</body></html>").getBytes("UTF-8");

        // 1. 强制 charset=GBK（来自 URL 选项）解 GBK 字节
        String s1 = CharsetDecider.decode(gbkBytes, "gbk", "text/html");
        check("强制gbk解GBK", s1.contains("福贵年轻时嗜赌成性") && !s1.contains("�"));

        // 2. 无声明零信息：字节嗅探回退 GBK
        String s2 = CharsetDecider.decode(gbkBytes, null, null);
        check("零声明GBK嗅探", s2.contains("一贫如洗") && !s2.contains("�"));

        // 3. Content-Type 声明 GBK
        String s3 = CharsetDecider.decode(gbkBytes, null, "text/html; charset=GBK");
        check("CT声明GBK", s3.contains("活着") && !s3.contains("�"));

        // 4. meta 声明 gb2312（映射 GBK）
        byte[] gbkMeta = ("<html><head><meta charset=\"gb2312\"></head><body>" + PROSE
                + "</body></html>").getBytes(gbk);
        String s4 = CharsetDecider.decode(gbkMeta, null, "text/html");
        check("meta gb2312", s4.contains("嗜赌成性") && !s4.contains("�"));

        // 5. UTF-8 正常路径不被 GBK 候选误伤
        String s5 = CharsetDecider.decode(utf8Bytes, null, "text/html; charset=UTF-8");
        check("UTF-8正常", s5.contains("福贵年轻时嗜赌成性") && !s5.contains("�"));

        // 6. 强制 charset 判错（源谎报 utf-8、实为 GBK）：U+FFFD 兜底换 GBK 重试
        String s6 = CharsetDecider.decode(gbkBytes, "utf-8", "text/html; charset=utf-8");
        check("强制判错兜底重试", s6.contains("一贫如洗") && !s6.contains("�"));

        // 7. URL 选项解析：charset/method/body + 干净 URL
        CharsetDecider.UrlOptions opt = CharsetDecider.parseUrlOptions(
                "http://example.com/search.php,{\"charset\":\"gbk\",\"method\":\"POST\",\"body\":\"q={{key}}\"}");
        check("选项解析URL", "http://example.com/search.php".equals(opt.url));
        check("选项解析charset", "gbk".equals(opt.charset));
        check("选项解析method", "POST".equals(opt.method));
        check("选项解析body", "q={{key}}".equals(opt.body));

        // 8. 无选项 URL 原样
        CharsetDecider.UrlOptions plain = CharsetDecider.parseUrlOptions("http://example.com/a,b.html");
        check("无选项URL", "http://example.com/a,b.html".equals(plain.url) && plain.charset == null);

        // 9. 严格 UTF-8 校验
        check("严格UTF8正例", CharsetDecider.isStrictUtf8(utf8Bytes));
        check("严格UTF8反例", !CharsetDecider.isStrictUtf8(gbkBytes));

        // 10. gbk 关键词编码：与 URLEncoder GBK 结果一致、且不含原文
        String enc = CharsetDecider.encodeFormValue("活着", "gbk");
        String expect = java.net.URLEncoder.encode("活着", "GBK").replace("+", "%20");
        check("gbk关键词编码", expect.equals(enc) && !enc.contains("活"));

        // 11. 空输入
        check("空输入", "".equals(CharsetDecider.decode(null, "gbk", null))
                && "".equals(CharsetDecider.decode(new byte[0], null, null)));

        if (failures == 0) {
            System.out.println("PASS");
        } else {
            System.out.println("FAIL (" + failures + " assertions failed)");
            System.exit(1);
        }
    }
}
