package com.taotao.reading.util;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateException;

import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;

/**
 * FriendlyError + Http 宽松 SSL 的 JVM 自测（无网络）：
 * 异常→人话映射、干净业务文案保留、原始技术碎屑拦截、宽松 SSL 配置确实生效。
 */
public class FriendlyErrorTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) throws Exception {
        // ---- 证书链异常（快书网真机形态：Trust anchor not found） ----
        CertPathValidatorException cpv = new CertPathValidatorException(
                "Trust anchor for certification path not found.");
        SSLHandshakeException hs = new SSLHandshakeException("握手失败");
        hs.initCause(cpv);
        checkEq("证书链异常→网站证书异常", "网站证书异常，无法建立安全连接",
                FriendlyError.of(new Exception("书源[快书网]发现加载失败", hs)));

        // ---- BoringSSL 记录层错误（得奇小说网真机形态） ----
        String boring = "Read error: ssl=0xb4000078e1731fd8: Failure in SSL library, "
                + "usually a protocol error error:1e000065:Cipher functions:"
                + "OPENSSL_internal:BAD_DECRYPT error:1000008b:SSL routines:"
                + "OPENSSL_internal:DECRYPTION_FAILED_OR_BAD_RECORD_MAC";
        checkEq("BoringSSL BAD_DECRYPT→加密连接中断", "与网站的加密连接中断，请重试",
                FriendlyError.of(new SSLException(boring)));

        // ---- 超时 / 解析 / 拒绝 / 重置 / 一般 IO ----
        checkEq("超时", "连接超时，请检查网络后重试",
                FriendlyError.of(new SocketTimeoutException("Read timed out")));
        checkEq("域名解析失败", "无法解析网站地址，请检查网络",
                FriendlyError.of(new UnknownHostException("www.example.com")));
        checkEq("连接被重置", "连接被重置，请重试",
                FriendlyError.of(new IOException("Connection reset")));
        checkEq("一般 IO", "网络请求失败，请重试",
                FriendlyError.of(new IOException("something io")));

        // ---- 干净的中文业务文案原样保留 ----
        checkEq("目录为空文案保留", "书源[速读谷]目录为空: https://www.sudugu.cc/1659/",
                FriendlyError.of(new Exception("书源[速读谷]目录为空: https://www.sudugu.cc/1659/")));
        checkEq("引擎包装后的友好文案保留", "书源[快书网]发现加载失败: 网站证书异常，无法建立安全连接",
                FriendlyError.of(new Exception("书源[快书网]发现加载失败: 网站证书异常，无法建立安全连接")));

        // ---- 原始技术碎屑不得透出 ----
        String junk = FriendlyError.of(new RuntimeException(
                "java.security.cert.CertPathValidatorException: Trust anchor for certification path not found."));
        check("类名原文被拦截", !junk.contains("CertPathValidatorException"));
        String junk2 = FriendlyError.of(new RuntimeException(boring));
        check("BoringSSL 原文被拦截", !junk2.contains("OPENSSL") && !junk2.contains("0xb4"));
        checkEq("null 异常", "未知错误", FriendlyError.of(null));
        checkEq("无消息异常退回通用文案", "操作失败，请稍后重试",
                FriendlyError.of(new IllegalStateException()));

        // ---- 宽松 SSL 配置确实生效 ----
        check("宽松 TrustManager 接受任意证书链", acceptsAnyChain());
        check("宽松主机名校验恒通过",
                Http.PERMISSIVE_HOSTNAME_VERIFIER.verify("anything.example", null));
        check("宽松 SSLSocketFactory 可构造", Http.permissiveSslSocketFactory() != null);
        java.net.HttpURLConnection httpConn =
                (java.net.HttpURLConnection) new java.net.URL("http://example.com/").openConnection();
        Http.relaxSsl(httpConn); // HTTP 连接应安全跳过（不抛异常即通过）
        check("relaxSsl 对 HTTP 连接无副作用", true);
        javax.net.ssl.HttpsURLConnection httpsConn =
                (javax.net.ssl.HttpsURLConnection) new java.net.URL("https://example.com/").openConnection();
        Http.relaxSsl(httpsConn);
        check("relaxSsl 给 HTTPS 装上宽松工厂",
                httpsConn.getSSLSocketFactory() == Http.permissiveSslSocketFactory());
        check("relaxSsl 给 HTTPS 装上宽松主机名校验",
                httpsConn.getHostnameVerifier() == Http.PERMISSIVE_HOSTNAME_VERIFIER);

        System.out.println("==================================");
        System.out.println("PASS: " + passed + "  FAIL: " + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static boolean acceptsAnyChain() {
        try {
            Http.PERMISSIVE_TRUST_MANAGER.checkServerTrusted(
                    new java.security.cert.X509Certificate[0], "RSA");
            Http.PERMISSIVE_TRUST_MANAGER.checkClientTrusted(
                    new java.security.cert.X509Certificate[0], "RSA");
            return Http.PERMISSIVE_TRUST_MANAGER.getAcceptedIssuers().length == 0;
        } catch (CertificateException e) {
            return false;
        }
    }

    private static void check(String label, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("[PASS] " + label);
        } else {
            failed++;
            System.out.println("[FAIL] " + label);
        }
    }

    private static void checkEq(String label, String expected, String actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (ok) {
            passed++;
            System.out.println("[PASS] " + label);
        } else {
            failed++;
            System.out.println("[FAIL] " + label + " 期望=<" + expected + "> 实际=<" + actual + ">");
        }
    }
}
