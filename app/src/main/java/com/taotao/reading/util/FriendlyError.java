package com.taotao.reading.util;

import java.io.IOException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 把底层异常翻译成给用户看的简短人话。
 *
 * <p>动机（v1.0.2）：发现页曾把整段 BoringSSL 报错与 Java 异常类名原文糊到
 * 界面上（{@code Read error: ssl=0xb40...: error:1e000065:Cipher functions:
 * OPENSSL_internal:BAD_DECRYPT ...}）。约定：原始异常只进日志
 * （调用方 catch 处用 {@code e.printStackTrace()} / Log 记录），界面文案
 * 一律走本类。</p>
 *
 * <p>翻译顺序：先沿 cause 链找网络类异常（证书 / SSL / 超时 / 解析 /
 * 拒绝 / 重置 / 其他 IO）→ 对应人话；找不到时，若顶层消息本身是干净的
 * 中文业务文案（如引擎自抛的「书源[X]目录为空: …」）则原样保留；
 * 再退一步：超长但仍是纯文本业务文案的（如 v2.2.5 目录为空的取证摘要，
 * 状态码+最终地址+字节数+开头 200 字，必然超过 {@link #isClean} 的
 * 90 字上限）截断保留而不是整句替换（v2.2.6）；其余退回通用文案。</p>
 */
public final class FriendlyError {

    private FriendlyError() {
    }

    /** 全限定类名样式（如 java.security.cert.CertPathValidatorException）。 */
    private static final Pattern CLASS_NAME_LIKE =
            Pattern.compile("[a-z][a-z0-9_]*(\\.[a-z0-9_]+){2,}\\.[A-Z]\\w*");
    /** OpenSSL 风格错误码（如 error:1e000065:）。 */
    private static final Pattern OPENSSL_JUNK = Pattern.compile("error:[0-9a-fA-F]{6,}:");
    /** 十六进制句柄（如 ssl=0xb4000078）。 */
    private static final Pattern HEX_HANDLE = Pattern.compile("0x[0-9a-fA-F]{6,}");
    /** URL 查询参数串（如 ?id=12&token=ab），属原始请求碎屑而非业务文案。 */
    private static final Pattern QUERY_PARAMS = Pattern.compile("\\?\\S*=");
    /** 堆栈行（如换行后 at com.foo.Bar.baz(Bar.java:12)）。 */
    private static final Pattern STACK_LINE = Pattern.compile("\\n\\s*at\\s+[\\w.$]+\\(");

    /** 纯文本业务文案的放行长度上限：须容纳目录为空取证摘要的完整形态。 */
    static final int MAX_BUSINESS_LEN = 400;

    /** 把任意异常翻译为简短人话；e 为 null 返回「未知错误」。 */
    public static String of(Throwable e) {
        if (e == null) {
            return "未知错误";
        }
        // 第一遍只找证书问题：它常埋在 SSLHandshakeException 的 cause 深处，
        // 若按链顺序判定会被上层 SSL 通用分支抢先命中、丢掉「证书异常」的准话。
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (isCertProblem(t)) {
                return "网站证书异常，无法建立安全连接";
            }
            if (t.getCause() == t) {
                break; // 自引用 cause 防死循环（极罕见）
            }
        }
        for (Throwable t = e; t != null; t = t.getCause()) {
            String hit = networkPhrase(t);
            if (hit != null) {
                return hit;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        String m = e.getMessage();
        if (isClean(m)) {
            return m.trim();
        }
        String biz = businessText(m);
        if (biz != null) {
            return biz;
        }
        return "操作失败，请稍后重试";
    }

    /** 是否证书链问题（站点证书不完整/自签）：Trust anchor、CertPathValidator 等。 */
    private static boolean isCertProblem(Throwable t) {
        String name = t.getClass().getName();
        String msg = t.getMessage() == null ? "" : t.getMessage();
        String lower = msg.toLowerCase(Locale.ROOT);
        return name.contains("CertPathValidator") || msg.contains("Trust anchor")
                || lower.contains("certification path")
                || (name.contains("Certificate") && t instanceof IOException);
    }

    /** 单个异常的网络类判定；不是网络问题返回 null。 */
    private static String networkPhrase(Throwable t) {
        String name = t.getClass().getName();
        String msg = t.getMessage() == null ? "" : t.getMessage();
        String lower = msg.toLowerCase(Locale.ROOT);

        // SSL/TLS 层（含 BoringSSL BAD_DECRYPT 这类记录层错误）
        if (name.contains("SSL") || msg.contains("BAD_DECRYPT")
                || msg.contains("DECRYPTION_FAILED") || lower.contains("ssl")) {
            return "与网站的加密连接中断，请重试";
        }
        if (name.contains("SocketTimeout") || lower.contains("timed out")
                || lower.contains("timeout")) {
            return "连接超时，请检查网络后重试";
        }
        if (name.contains("UnknownHost") || lower.contains("unable to resolve host")
                || lower.contains("no address associated")) {
            return "无法解析网站地址，请检查网络";
        }
        if (name.contains("ConnectException") || lower.contains("connection refused")
                || lower.contains("econnrefused")) {
            return "网站拒绝连接，可能已关停";
        }
        if (lower.contains("connection reset") || lower.contains("econnreset")
                || lower.contains("read error") || lower.contains("connection abort")
                || lower.contains("broken pipe")) {
            return "连接被重置，请重试";
        }
        if (name.contains("SocketException")) {
            return "网络连接异常，请重试";
        }
        if (t instanceof IOException) {
            return "网络请求失败，请重试";
        }
        return null;
    }

    /** 是否含原始技术碎屑：异常类名 / OpenSSL 错误码 / 十六进制句柄等。 */
    private static boolean hasJunk(String t) {
        if (t.contains("Exception") || t.contains("Error:")) {
            return true;
        }
        return CLASS_NAME_LIKE.matcher(t).find()
                || OPENSSL_JUNK.matcher(t).find()
                || HEX_HANDLE.matcher(t).find();
    }

    /**
     * 顶层消息是否「干净」：足够短、不含技术碎屑。引擎自抛的中文业务文案属此类。
     */
    static boolean isClean(String m) {
        if (m == null) {
            return false;
        }
        String t = m.trim();
        if (t.isEmpty() || t.length() > 90) {
            return false;
        }
        return !hasJunk(t);
    }

    /**
     * 超长纯文本业务文案的放行（v2.2.6）：{@link #isClean} 只因长度被拒、
     * 但通篇不含技术碎屑、不含 URL 查询参数串、不含堆栈行时，视为已成型
     * 的业务文案（如目录为空取证摘要），截断到 {@link #MAX_BUSINESS_LEN}
     * 字加省略号后保留；不合资格返回 null，调用方退回通用文案。
     */
    static String businessText(String m) {
        if (m == null) {
            return null;
        }
        String t = m.trim();
        if (t.isEmpty() || hasJunk(t)) {
            return null;
        }
        if (QUERY_PARAMS.matcher(t).find() || STACK_LINE.matcher(t).find()) {
            return null;
        }
        return t.length() > MAX_BUSINESS_LEN
                ? t.substring(0, MAX_BUSINESS_LEN) + "…" : t;
    }
}
