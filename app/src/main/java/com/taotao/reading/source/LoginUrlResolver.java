package com.taotao.reading.source;

import com.taotao.reading.util.Json;

import java.util.Map;

/**
 * 书源 loginUrl 形态判定（纯类，JVM 可测）。v1.1.2 新增。
 *
 * <p>Legado 生态的 loginUrl 形态很杂（tickmao 369 条样本实测）：
 * http(s) 绝对链接、相对路径（{@code /passport}、{@code /}）、
 * {@code {"url": "..."}} JSON、JS 函数（用 source.getLoginInfoMap 取
 * 账密再提交）。本版只支持「能用 WebView 打开让用户手动登录」的形态；
 * JS / loginUi 表单形态明确判 UNSUPPORTED 并给原因，不静默失败。</p>
 */
public final class LoginUrlResolver {

    public enum Kind {
        /** 无登录配置。 */
        NONE,
        /** 可用 WebView 打开登录。 */
        WEBVIEW,
        /** 本版不支持的登录形态（附 reason 说明）。 */
        UNSUPPORTED
    }

    public static final class Result {
        public Kind kind = Kind.NONE;
        /** kind=WEBVIEW 时为绝对登录地址。 */
        public String url = "";
        /** kind=UNSUPPORTED 时给用户看的原因。 */
        public String reason = "";
    }

    private LoginUrlResolver() {
    }

    /** 该源是否声明了登录（loginUrl 非空），决定「登录」入口是否显示。 */
    public static boolean hasLogin(BookSource src) {
        return src != null && src.loginUrl != null && !src.loginUrl.trim().isEmpty();
    }

    /**
     * 搜索排序用的「需登录」判定（v1.1.3，B 组）：只有 loginUrl 能解析为
     * 可打开的 WebView 登录页（Kind.WEBVIEW）才算需登录。JS 脚本型
     * loginUrl（如番茄小说2 的音色设置脚本）不是登录门槛、按免登录计，
     * 与书源包「免登录优先」的分类口径一致；loginUi 表单型同理不在此列。
     */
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
        // JS 形态：函数定义 / @js / <js> / 用到登录信息 API
        if (lower.startsWith("@js:") || lower.startsWith("<js>")
                || lower.contains("function") || raw.contains("getLoginInfoMap")
                || raw.contains("source.login")) {
            r.kind = Kind.UNSUPPORTED;
            r.reason = "该书源的登录是 JS 脚本形式（自动填账密提交），本版暂不支持；"
                    + "可先在浏览器登录该站点，或换用支持网页登录的源。";
            return r;
        }
        // JSON 形态：{"url": "..."}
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
        // loginUi 表单形态（loginUrl 不是可打开地址时）
        if (src.loginUi != null && !src.loginUi.trim().isEmpty()
                && !lower.startsWith("http") && !raw.startsWith("/")) {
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
