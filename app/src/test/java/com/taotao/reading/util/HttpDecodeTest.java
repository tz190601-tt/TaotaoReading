package com.taotao.reading.util;

import java.nio.charset.Charset;

/**
 * Http.decode 字符集策略的 JVM 自测（无网络）：覆盖杂站 charset 谎报 / 漏报场景。
 * 运行方式：javac 编译 util 包后 java 运行本类 main（与 Http 同包，直接调包内可见的 decode）。
 * 全部断言通过打印 PASS 并以 0 退出；任一失败打印 FAIL 并以 1 退出。
 */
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

        // A. GBK 页，meta 声明在前部 + Content-Type 无 charset（旧实现可过，新实现必须保持）
        check("A meta声明GBK", readable(Http.decode(page(metaGbk, "GBK"), null, "text/html")));

        // B. GBK 页，meta 被 40KB 注释垫到嗅探窗口之外 + 无任何其他声明（字节兜底救援）
        String pad = "<!--" + "x".repeat(40000) + "-->";
        check("B meta超窗GBK", readable(Http.decode(page(pad + metaGbk, "GBK"), null, "text/html")));

        // C. GBK 页，零声明（旧实现按 UTF-8 硬解满屏乱码）
        check("C 零声明GBK", readable(Http.decode(page("", "GBK"), null, "text/html")));

        // D. GBK 页，Content-Type 谎报 utf-8（声明优先但解出乱码时须被字节证据推翻）
        check("D 谎报utf-8的GBK", readable(Http.decode(
                page(metaGbk, "GBK"), null, "text/html; charset=utf-8")));

        // E. GBK 页，Content-Type 正确声明 GBK
        check("E CT声明GBK", readable(Http.decode(
                page("", "GBK"), null, "text/html; charset=GBK")));

        // F. UTF-8 页，正常声明（不能被 GB18030 候选误伤）
        check("F 正常UTF-8", readable(Http.decode(
                page("<meta charset=\"utf-8\">", "UTF-8"), null, "text/html; charset=UTF-8")));

        // G. UTF-8 页，零声明（UTF-8 候选应胜出，GB18030 解 UTF-8 字节必出替换符）
        check("G 零声明UTF-8", readable(Http.decode(page("", "UTF-8"), null, "text/html")));

        // H. 显式 charset 参数无条件信任：GBK 字节 + 参数 GBK（即使 CT 谎报 utf-8）
        check("H 参数GBK优先", readable(Http.decode(
                page("", "GBK"), "GBK", "text/html; charset=utf-8")));

        // I. 空 / null 输入
        check("I 空输入", "".equals(Http.decode(new byte[0], null, null))
                && "".equals(Http.decode(null, null, null)));

        // J. 纯 ASCII 任意候选结果一致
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
