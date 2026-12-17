package com.taotao.wanxiang.source;

import com.taotao.wanxiang.util.Json;

import java.util.Map;

public final class LoginUrlResolver {

    public enum Kind {

        NONE,

        WEBVIEW,

        UNSUPPORTED
    }

    public static final class Result {
        public Kind kind = Kind.NONE;

        public String url = "";

        public String reason = "";
    }

    private LoginUrlResolver() {
    }

    public static boolean hasLogin(BookSource src) {
        if (src == null || src.loginUrl == null) {
            return false;
        }
        String t = src.loginUrl.trim();

        return !t.isEmpty() && !"null".equalsIgnoreCase(t)
                && !"undefined".equalsIgnoreCase(t) && !"#".equals(t);
    }

    public static boolean requiresLogin(BookSource src) {
        return hasLogin(src) && resolve(src).kind == Kind.WEBVIEW;
    }

    public static Result resolve(BookSource src) {
        Result r = new Result();
        if (!hasLogin(src)) {
            r.kind = Kind.NONE;
            return r;
        }
        String raw = src.loginUrl.trim();
        String lower = raw.toLowerCase(java.util.Locale.ROOT);

        String code = lower;

        while (true) {
            code = code.trim();
            if (code.startsWith("//")) {
                int nl = code.indexOf('\n');
                code = nl < 0 ? "" : code.substring(nl + 1);
            } else if (code.startsWith("/*")) {
                int end = code.indexOf("*/");
                code = end < 0 ? "" : code.substring(end + 2);
            } else {
                break;
            }
        }
        boolean jsForm = code.startsWith("@js:") || code.startsWith("<js>")
                || code.startsWith("function") || code.startsWith("var ")
                || code.startsWith("let ") || code.startsWith("const ")
                || raw.contains("getLoginInfoMap(") || raw.contains("source.login(");
        if (jsForm) {
            r.kind = Kind.UNSUPPORTED;
            r.reason = "该书源的登录是 JS 脚本形式（自动填账密提交），本版暂不支持；"
                    + "可先在浏览器登录该站点，或换用支持网页登录的源。";
            return r;
        }

        if (raw.startsWith("{")) {
            try {
                Map<String, Object> obj = Json.asObject(Json.parse(raw));
                String u = Json.getString(obj, "url", "");
                if (u.isEmpty() || "null".equalsIgnoreCase(u)) {
                    r.kind = Kind.UNSUPPORTED;
                    r.reason = "该书源的登录地址为空（站点未提供网页登录入口），本版无法登录。";
                    return r;
                }
                return webview(src, u.trim());
            } catch (RuntimeException e) {
                r.kind = Kind.UNSUPPORTED;
                r.reason = "该书源的登录配置无法解析，本版暂不支持。";
                return r;
            }
        }

        boolean openable = lower.startsWith("http://") || lower.startsWith("https://")
                || raw.startsWith("/") || raw.matches("[\\w./~-]+(\\?[^\\s]*)?");
        if (src.loginUi != null && !src.loginUi.trim().isEmpty() && !openable) {
            r.kind = Kind.UNSUPPORTED;
            r.reason = "该书源使用表单式登录（loginUi），本版暂不支持；"
                    + "可先在浏览器登录该站点，或换用支持网页登录的源。";
            return r;
        }
        return webview(src, raw);
    }

    private static Result webview(BookSource src, String url) {
        Result r = new Result();
        String abs = SourceEngine.resolve(
                src.bookSourceUrl == null ? "" : src.bookSourceUrl, url);
        if (abs == null || !(abs.startsWith("http://") || abs.startsWith("https://"))) {
            r.kind = Kind.UNSUPPORTED;
            r.reason = "该书源的登录地址无法打开（" + url + "），本版暂不支持。";
            return r;
        }
        r.kind = Kind.WEBVIEW;
        r.url = abs;
        return r;
    }
}
