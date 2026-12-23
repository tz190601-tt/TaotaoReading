package com.taotao.wanxiang.util;

import java.io.IOException;
import java.util.Locale;
import java.util.regex.Pattern;

public final class FriendlyError {

    private FriendlyError() {
    }

    private static final Pattern CLASS_NAME_LIKE =
            Pattern.compile("[a-z][a-z0-9_]*(\\.[a-z0-9_]+){2,}\\.[A-Z]\\w*");

    private static final Pattern OPENSSL_JUNK = Pattern.compile("error:[0-9a-fA-F]{6,}:");

    private static final Pattern HEX_HANDLE = Pattern.compile("0x[0-9a-fA-F]{6,}");

    private static final Pattern QUERY_PARAMS = Pattern.compile("\\?\\S*=");

    private static final Pattern STACK_LINE = Pattern.compile("\\n\\s*at\\s+[\\w.$]+\\(");

    static final int MAX_BUSINESS_LEN = 400;

    public static String of(Throwable e) {
        if (e == null) {
            return "未知错误";
        }

        int guard = 0;
        for (Throwable t = e; t != null && guard++ < 32; t = t.getCause()) {
            if (isCertProblem(t)) {
                return "网站证书异常，无法建立安全连接";
            }
        }
        guard = 0;
        for (Throwable t = e; t != null && guard++ < 32; t = t.getCause()) {
            String typed = sourceDataPhrase(t);
            if (typed != null) {
                return typed;
            }
        }
        guard = 0;
        for (Throwable t = e; t != null && guard++ < 32; t = t.getCause()) {
            String hit = networkPhrase(t);
            if (hit != null) {
                return hit;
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

    private static String sourceDataPhrase(Throwable t) {
        if (!t.getClass().getSimpleName().equals("SourceDataException")) {
            return null;
        }
        String kind = "";
        try {
            Object k = t.getClass().getField("kind").get(t);
            kind = k == null ? "" : k.toString();
        } catch (Exception ignored) {

        }
        String msg = t.getMessage() == null ? "" : t.getMessage();
        String head = msg;
        int cut = head.indexOf(": http");
        if (cut < 0) cut = head.indexOf("：http");
        if (cut > 0) head = head.substring(0, cut);
        if (hasJunk(head) || QUERY_PARAMS.matcher(head).find()) head = "";
        head = TextTruncate.ellipsize(head, 90);
        if ("EMPTY".equals(kind)) {
            return head.isEmpty() ? "源站没返回数据，换个源试试" : head;
        }
        if ("INVALID".equals(kind)) {
            return head.isEmpty() ? "源站数据异常，换个源试试" : head;
        }
        return head.isEmpty() ? null : head;
    }

    private static boolean isCertProblem(Throwable t) {
        String name = t.getClass().getName();
        String msg = t.getMessage() == null ? "" : t.getMessage();
        String lower = msg.toLowerCase(Locale.ROOT);
        return name.contains("CertPathValidator") || msg.contains("Trust anchor")
                || lower.contains("certification path")
                || (name.contains("Certificate") && t instanceof IOException);
    }

    private static String networkPhrase(Throwable t) {
        String name = t.getClass().getName();
        String msg = t.getMessage() == null ? "" : t.getMessage();
        String lower = msg.toLowerCase(Locale.ROOT);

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
        java.util.regex.Matcher httpCode =
                Pattern.compile("HTTP ([45]\\d{2})").matcher(msg);
        if (httpCode.find()) {
            return "源站拒绝访问（HTTP " + httpCode.group(1) + "），换个源试试";
        }
        if (name.contains("FileNotFound") || lower.contains("no such file")) {
            return "文件不存在或已被移动";
        }
        if (name.contains("SecurityException") || lower.contains("permission denied")
                || lower.contains("eacces")) {
            return "没有访问权限";
        }
        if (lower.contains("no space") || lower.contains("enospc")) {
            return "存储空间不足，请清理后重试";
        }
        if (name.contains("JSONException") || name.contains("JsonParse")
                || lower.contains("malformed json")) {
            return "数据格式异常，换个文件或源试试";
        }
        if (name.contains("ActivityNotFound")) {
            return "这台设备没有可打开的应用";
        }
        if (name.contains("SQLite")) {
            return "本地数据读写异常，请重试";
        }
        if (t instanceof IOException) {
            return "网络请求失败，请重试";
        }
        return null;
    }

    private static boolean hasJunk(String t) {
        if (t.contains("Exception") || t.contains("Error:")) {
            return true;
        }
        String lower = t.toLowerCase(Locale.ROOT);
        if (lower.contains("cookie:") || lower.contains("cookie=")
                || lower.contains("authorization:")
                || lower.contains("authorization=")
                || lower.contains("bearer ")
                || lower.contains("password=") || lower.contains("passwd=")
                || lower.contains("secret=") || lower.contains("token=")
                || lower.contains("access_token")
                || lower.contains("refresh_token")) {
            return true;
        }
        return CLASS_NAME_LIKE.matcher(t).find()
                || OPENSSL_JUNK.matcher(t).find()
                || HEX_HANDLE.matcher(t).find();
    }

    static boolean isClean(String m) {
        if (m == null) {
            return false;
        }
        String t = m.trim();
        if (t.isEmpty() || t.length() > 90) {
            return false;
        }
        return !hasJunk(t) && !QUERY_PARAMS.matcher(t).find()
                && !STACK_LINE.matcher(t).find();
    }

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
        return TextTruncate.ellipsize(t, MAX_BUSINESS_LEN);
    }
}
