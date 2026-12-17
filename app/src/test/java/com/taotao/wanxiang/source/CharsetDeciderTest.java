package com.taotao.wanxiang.source;

import java.nio.charset.Charset;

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

        String s1 = CharsetDecider.decode(gbkBytes, "gbk", "text/html");
        check("强制gbk解GBK", s1.contains("福贵年轻时嗜赌成性") && !s1.contains("�"));

        String s2 = CharsetDecider.decode(gbkBytes, null, null);
        check("零声明GBK嗅探", s2.contains("一贫如洗") && !s2.contains("�"));

        String s3 = CharsetDecider.decode(gbkBytes, null, "text/html; charset=GBK");
        check("CT声明GBK", s3.contains("活着") && !s3.contains("�"));

        byte[] gbkMeta = ("<html><head><meta charset=\"gb2312\"></head><body>" + PROSE
                + "</body></html>").getBytes(gbk);
        String s4 = CharsetDecider.decode(gbkMeta, null, "text/html");
        check("meta gb2312", s4.contains("嗜赌成性") && !s4.contains("�"));

        String s5 = CharsetDecider.decode(utf8Bytes, null, "text/html; charset=UTF-8");
        check("UTF-8正常", s5.contains("福贵年轻时嗜赌成性") && !s5.contains("�"));

        String s6 = CharsetDecider.decode(gbkBytes, "utf-8", "text/html; charset=utf-8");
        check("强制判错兜底重试", s6.contains("一贫如洗") && !s6.contains("�"));

        CharsetDecider.UrlOptions opt = CharsetDecider.parseUrlOptions(
                "http://example.com/search.php,{\"charset\":\"gbk\",\"method\":\"POST\",\"body\":\"q={{key}}\"}");
        check("选项解析URL", "http://example.com/search.php".equals(opt.url));
        check("选项解析charset", "gbk".equals(opt.charset));
        check("选项解析method", "POST".equals(opt.method));
        check("选项解析body", "q={{key}}".equals(opt.body));

        CharsetDecider.UrlOptions plain = CharsetDecider.parseUrlOptions("http://example.com/a,b.html");
        check("无选项URL", "http://example.com/a,b.html".equals(plain.url) && plain.charset == null);

        check("严格UTF8正例", CharsetDecider.isStrictUtf8(utf8Bytes));
        check("严格UTF8反例", !CharsetDecider.isStrictUtf8(gbkBytes));

        String enc = CharsetDecider.encodeFormValue("活着", "gbk");
        String expect = java.net.URLEncoder.encode("活着", "GBK").replace("+", "%20");
        check("gbk关键词编码", expect.equals(enc) && !enc.contains("活"));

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
