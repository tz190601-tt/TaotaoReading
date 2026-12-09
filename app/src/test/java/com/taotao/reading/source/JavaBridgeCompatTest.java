package com.taotao.reading.source;

import com.taotao.reading.util.ChineseConvert;
import com.taotao.reading.util.Json;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * v2.3.1 JavaBridge Legado 兼容回归：java.t2s / s2t / getElements /
 * getElement / getString / getStringList 此前未实现，调用抛错被 JS 层
 * 吞成 null，用到它们的源（包子漫画目录+正文等 22 条）静默失效。
 *
 * <p>包子全链用例使用 v8 源包里的<b>原始未修改规则</b>与真实页面
 * （testdata/baozi-naruto.html 215,776 字节、baozi-chapter1.html），
 * 验证点就是引擎修复后原规则能出章节、正文能出图。另含
 * extractComicImages 的 firstNonEmpty 未判空 NPE 回归
 * （amp-img 内嵌无 src 的 noscript img）。</p>
 */
public final class JavaBridgeCompatTest {

    private static int failures = 0;

    private JavaBridgeCompatTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    // 包子漫画 v8 源包原始规则（逐字摘录，禁止改写）
    private static final String BAOZI_TOC_LIST =
            "<js>java.t2s(result)</js>\n"
                    + "class.pure-u-1-1 pure-u-sm-1-2 pure-u-md-1-3 pure-u-lg-1-4 comics-chapters";
    private static final String BAOZI_TOC_NAME = "tag.span@text";
    private static final String BAOZI_TOC_URL = "tag.a@href";
    private static final String BAOZI_CONTENT =
            "@js:\nlet n =java.getElements('class.comic-contain@amp-img')\nlet c=[];\n"
                    + "    Array.from(n).forEach(x=>{\n    c.push({\n    link:x.attr('data-src')\n"
                    + "})    \n}) \nvar imgTags = c.map(item => `<img src=\"${item.link}\">`).join('\\n');\n"
                    + "    imgTags;";

    public static void main(String[] args) throws Exception {
        BookSource src = BookSource.parse(
                "{\"bookSourceUrl\":\"https://cn.bzmanga.com\",\"bookSourceName\":\"包子漫画\"}");

        // 1) 繁简转换表
        check("t2s 常用字", "漫画龙珠繁体中文".equals(ChineseConvert.t2s("漫畫龍珠繁體中文")));
        check("s2t 常用字", "漫畫龍珠".equals(ChineseConvert.s2t("漫画龙珠")));
        check("t2s 未收录字原样", "abc火影123".equals(ChineseConvert.t2s("abc火影123")));
        check("t2s null/空安全", "".equals(ChineseConvert.t2s(null))
                && "".equals(ChineseConvert.t2s("")));

        // 2) JS 层 t2s / s2t
        RuleContext ctx = new RuleContext(src);
        ctx.baseUrl = "https://cn.bzmanga.com/comic/huoyingrenzhe-anbenqishi";
        Object r = ctx.js().eval("java.t2s('漫畫')", "");
        check("JS java.t2s(字符串)", "漫画".equals(r));
        r = ctx.js().eval("java.s2t('漫画')", "");
        check("JS java.s2t(字符串)", "漫畫".equals(r));

        // 2b) 高频 Java 工具桥
        r = ctx.js().eval("java.toURL('/book/1')", "");
        check("java.toURL 相对地址补全", "https://cn.bzmanga.com/book/1".equals(r));
        r = ctx.js().eval("java.base64DecodeToByteArray('5Lit5paH').length", "");
        check("java.base64DecodeToByteArray 字节长度", "6".equals(String.valueOf(r)));
        r = ctx.js().eval(
                "var ua=java.getWebViewUA(); ua && String(ua).length > 8 ? 'ok' : ''", "");
        check("java.getWebViewUA 非空", "ok".equals(r));
        r = ctx.js().eval("java.toast('提示'); java.longToast('长提示'); 'ok'", "");
        check("java.toast/longToast 不中断脚本", "ok".equals(r));
        r = ctx.js().eval("String(java.cacheFile('/no-network-fixture'))", "");
        check("无上下文时 java.cacheFile 安全返回空", "".equals(r));
        r = ctx.js().eval("source.getKey()", "");
        check("source.getKey 返回书源 URL",
                "https://cn.bzmanga.com".equals(r));
        r = ctx.js().eval(
                "source.setVariable('loginToken','abc'); source.getVariable('loginToken')", "");
        check("source.setVariable/getVariable 往返", "abc".equals(r));
        ctx.js().eval("cookie.replaceCookie('/','sid=one; lang=zh')", "");
        r = ctx.js().eval("cookie.getCookie('/')", "");
        check("cookie.replaceCookie/getCookie", String.valueOf(r).contains("sid=one")
                && String.valueOf(r).contains("lang=zh"));
        ctx.js().eval("cookie.removeCookie('/')", "");
        r = ctx.js().eval("cookie.getCookie('/')", "");
        check("cookie.removeCookie 清空源 Cookie", "".equals(r));
        ctx.js().eval("source.putLoginHeader('{\"Cookie\":\"token=t1\"}')", "");
        r = ctx.js().eval("source.getLoginHeader()", "");
        check("source.putLoginHeader/getLoginHeader", String.valueOf(r).contains("token=t1"));
        r = ctx.js().eval("java.timeFormatUTC(0,'yyyy',0)", "");
        check("java.timeFormatUTC", "1970".equals(r));
        r = ctx.js().eval("String(java.randomUUID()).length", "");
        check("java.randomUUID", "36".equals(String.valueOf(r)));

        String aesKey = "0123456789abcdef";
        String aesIv = "abcdef9876543210";
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE,
                new SecretKeySpec(aesKey.getBytes(StandardCharsets.UTF_8), "AES"),
                new IvParameterSpec(aesIv.getBytes(StandardCharsets.UTF_8)));
        String encrypted = Base64.getEncoder().encodeToString(
                cipher.doFinal("涛涛阅读".getBytes(StandardCharsets.UTF_8)));
        r = ctx.js().eval("java.aesBase64DecodeToString('" + encrypted
                + "','" + aesKey + "','AES/CBC/PKCS5Padding','" + aesIv + "')", "");
        check("java.aesBase64DecodeToString", "涛涛阅读".equals(r));
        r = ctx.js().eval("java.createSymmetricCrypto('AES/CBC/PKCS7Padding','"
                + aesKey + "','" + aesIv + "').decryptStr('" + encrypted + "')", "");
        check("java.createSymmetricCrypto.decryptStr", "涛涛阅读".equals(r));

        // 3) 真实页面：包子目录（原规则全链，含 t2s 前缀 + 后缀选择器）
        Path dir = Paths.get(System.getProperty("testdata.dir", "../testdata"));
        Path detailPath = dir.resolve("baozi-naruto.html");
        if (Files.isRegularFile(detailPath)) {
            String detailHtml = new String(Files.readAllBytes(detailPath),
                    StandardCharsets.UTF_8);
            Document detailDoc = Jsoup.parse(detailHtml, ctx.baseUrl);
            List<TocItem> toc = new ArrayList<>();
            Method parseToc = SourceEngine.class.getDeclaredMethod("parseTocPage",
                    RuleContext.class, Object.class, String.class, String.class,
                    String.class, String.class, String.class, List.class);
            parseToc.setAccessible(true);
            parseToc.invoke(null, ctx, detailDoc, ctx.baseUrl,
                    BAOZI_TOC_LIST, BAOZI_TOC_NAME, BAOZI_TOC_URL, "", toc);
            System.out.println("包子目录章节数 = " + toc.size());
            check("包子原规则目录出 360 章", toc.size() == 360);
            check("包子首章名/址非空", !toc.isEmpty()
                    && toc.get(0).title != null && !toc.get(0).title.isEmpty()
                    && toc.get(0).url.contains("huoyingrenzhe-anbenqishi"));
            System.out.println("首章: " + (toc.isEmpty()
                    ? "<空>" : toc.get(0).title + " -> " + toc.get(0).url));

            // 4) JS getString / getElement（详情页标题）
            RuleContext ctx2 = new RuleContext(src);
            ctx2.baseUrl = ctx.baseUrl;
            r = ctx2.js().eval("java.getString('class.comics-detail__title@text')", detailDoc);
            check("JS java.getString 取标题", r != null && String.valueOf(r).contains("火影"));
            r = ctx2.js().eval(
                    "var e = java.getElement('class.comics-detail__title'); e ? e.text() : ''",
                    detailDoc);
            check("JS java.getElement 取标题元素", r != null && String.valueOf(r).contains("火影"));
        } else {
            System.out.println("[SKIP] 真实数据不存在: " + detailPath);
        }

        // 5) 真实章节页：包子正文（原规则全链，含 getElements + Array.from + attr）
        Method extract = SourceEngine.class.getDeclaredMethod("extractComicImages",
                RuleContext.class, String.class, String.class, String.class);
        extract.setAccessible(true);
        Path chapterPath = dir.resolve("baozi-chapter1.html");
        if (Files.isRegularFile(chapterPath)) {
            String chapterHtml = new String(Files.readAllBytes(chapterPath),
                    StandardCharsets.UTF_8);
            String chapterBase =
                    "https://cn.bzmanga.com/comic/chapter/huoyingrenzhe-anbenqishi/0_0.html";
            RuleContext ctx3 = new RuleContext(src);
            ctx3.baseUrl = chapterBase;
            Document chapterDoc = Jsoup.parse(chapterHtml, chapterBase);
            r = ctx3.js().eval(
                    "var n = java.getElements('class.comic-contain@amp-img');"
                            + " [n.length, n.size(), Array.from(n).length].join(',')",
                    chapterDoc);
            check("JS getElements 三种形态一致(>0)", r != null
                    && String.valueOf(r).matches("^(\\d+),\\1,\\1$")
                    && !String.valueOf(r).startsWith("0,"));
            System.out.println("getElements 计数(length,size,Array.from) = " + r);

            RuleContext ctx4 = new RuleContext(src);
            ctx4.baseUrl = chapterBase;
            @SuppressWarnings("unchecked")
            List<String> images = (List<String>) extract.invoke(
                    null, ctx4, chapterHtml, chapterBase, BAOZI_CONTENT);
            System.out.println("包子正文图片数 = " + images.size());
            check("包子原规则正文出图(>0)", !images.isEmpty());
            check("包子首图为 http 地址", !images.isEmpty() && images.get(0).startsWith("http"));
        } else {
            System.out.println("[SKIP] 真实数据不存在: " + chapterPath);
        }

        // 6) getStringList（JSON 基底，快看/漫蛙同构）
        RuleContext ctx5 = new RuleContext(src);
        Object jsonBase = Json.parse("{\"data\":{\"images\":[\"a.jpg\",\"b.jpg\"]}}");
        r = ctx5.js().eval("java.getStringList('$.data.images').size() + ''", jsonBase);
        check("JS java.getStringList size", "2".equals(String.valueOf(r)));
        r = ctx5.js().eval("java.getStringList('$.data.images').toArray().join('|')", jsonBase);
        check("JS java.getStringList toArray", "a.jpg|b.jpg".equals(String.valueOf(r)));

        // 7) extractComicImages NPE 回归：amp-img 内嵌无 src 的 noscript img
        String npeHtml = "<html><body><div class=\"c\">"
                + "<amp-img><noscript><img></noscript></amp-img>"
                + "<img src=\"https://img.example.com/1.jpg\">"
                + "</div></body></html>";
        RuleContext ctx6 = new RuleContext(src);
        ctx6.baseUrl = "https://example.com/ch1";
        @SuppressWarnings("unchecked")
        List<String> npeImages = (List<String>) extract.invoke(
                null, ctx6, npeHtml, "https://example.com/ch1", "class.c");
        check("无 src 的 noscript img 不再 NPE 且出图",
                npeImages.size() == 1 && npeImages.get(0).contains("1.jpg"));

        if (failures > 0) {
            throw new AssertionError(failures + " 项失败");
        }
        System.out.println("JavaBridgeCompatTest 全部通过");
    }
}
