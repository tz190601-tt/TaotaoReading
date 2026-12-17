package com.taotao.wanxiang.util;

import java.nio.charset.Charset;

public final class HttpDecodeTest {

    private static int failures = 0;

    private HttpDecodeTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static final String PROSE =
            "外殿。日月星三殿中央，有一座三层的秀气阁楼立于清晨薄雾中。"
                    + "明阁是外殿举行例会之地，每月底储太子便会召集五大太保和十三位守堂开例会。";

    private static byte[] page(String head, String charset) throws Exception {
        String html = "<html><head><title>武道</title>" + head + "</head><body>"
                + "<div id=\"content\">" + PROSE + "</div></body></html>";
        return html.getBytes(charset);
    }

    private static boolean readable(String s) {
        return s != null && s.contains("明阁是外殿举行例会之地") && !s.contains("�");
    }

    public static void main(String[] args) throws Exception {
        Charset gbk = Charset.forName("GBK");
        String metaGbk = "<meta http-equiv=\"Content-Type\" "
                + "content=\"text/html; charset=gb2312\">";

        check("A meta声明GBK", readable(Http.decode(page(metaGbk, "GBK"), null, "text/html")));

        String pad = "<!--" + "x".repeat(40000) + "-->";
        check("B meta超窗GBK", readable(Http.decode(page(pad + metaGbk, "GBK"), null, "text/html")));

        check("C 零声明GBK", readable(Http.decode(page("", "GBK"), null, "text/html")));

        check("D 谎报utf-8的GBK", readable(Http.decode(
                page(metaGbk, "GBK"), null, "text/html; charset=utf-8")));

        check("E CT声明GBK", readable(Http.decode(
                page("", "GBK"), null, "text/html; charset=GBK")));

        check("F 正常UTF-8", readable(Http.decode(
                page("<meta charset=\"utf-8\">", "UTF-8"), null, "text/html; charset=UTF-8")));

        check("G 零声明UTF-8", readable(Http.decode(page("", "UTF-8"), null, "text/html")));

        check("H 参数GBK优先", readable(Http.decode(
                page("", "GBK"), "GBK", "text/html; charset=utf-8")));

        check("I 空输入", "".equals(Http.decode(new byte[0], null, null))
                && "".equals(Http.decode(null, null, null)));

        byte[] ascii = "<html><body>hello</body></html>".getBytes("UTF-8");
        check("J ASCII", Http.decode(ascii, null, "text/html").contains("hello"));

        if (failures == 0) {
            System.out.println("PASS");
        } else {
            System.out.println("FAIL (" + failures + " assertions failed)");
            System.exit(1);
        }
    }
}
