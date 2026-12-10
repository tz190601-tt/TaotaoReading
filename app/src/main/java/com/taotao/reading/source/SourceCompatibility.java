package com.taotao.reading.source;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 书源导入兼容体检：只提示，不阻止导入。 */
public final class SourceCompatibility {

    private static final Pattern JAVA_CALL =
            Pattern.compile("java\\.([A-Za-z_][A-Za-z0-9_]*)\\s*\\(");
    private static final Pattern SOURCE_CALL =
            Pattern.compile("source\\.([A-Za-z_][A-Za-z0-9_]*)\\s*\\(");
    private static final Pattern COOKIE_CALL =
            Pattern.compile("cookie\\.([A-Za-z_][A-Za-z0-9_]*)\\s*\\(");

    private static final Set<String> JAVA_SUPPORTED = new HashSet<>(Arrays.asList(
            "ajax", "connect", "get", "post", "base64Encode", "base64Decode",
            "base64DecodeToByteArray", "md5Encode", "md5Encode16",
            "encodeURI", "encodeURIComponent", "encodeUrl", "hexEncodeToString",
            "hexDecodeToString", "getElements", "getElement", "getString",
            "getStringList", "setContent", "put", "log", "toast", "longToast",
            "toURL", "getWebViewUA", "cacheFile", "randomUUID", "timeFormat",
            "timeFormatUTC", "createSymmetricCrypto", "aesBase64DecodeToByteArray",
            "aesBase64DecodeToString", "t2s", "s2t",
            "webView", "webViewGetSource", "webViewGetOverrideUrl"));
    private static final Set<String> SOURCE_SUPPORTED = new HashSet<>(Arrays.asList(
            "getKey", "getVariable", "setVariable", "getLoginHeader", "putLoginHeader"));
    private static final Set<String> COOKIE_SUPPORTED = new HashSet<>(Arrays.asList(
            "getCookie", "replaceCookie", "removeCookie"));

    public static final class Report {
        public final BookSource source;
        public final Set<String> warnings = new LinkedHashSet<>();
        public boolean needsLogin;
        public boolean limited;

        Report(BookSource source) {
            this.source = source;
        }

        public boolean ready() {
            return warnings.isEmpty() && !needsLogin && !limited;
        }
    }

    private SourceCompatibility() {
    }

    public static Report analyze(BookSource source) {
        Report report = new Report(source);
        if (source == null) {
            report.limited = true;
            report.warnings.add("书源为空");
            return report;
        }
        if (empty(source.bookSourceUrl)) {
            report.limited = true;
            report.warnings.add("缺少 bookSourceUrl");
        }
        if (empty(source.bookSourceName)) report.warnings.add("缺少书源名称");
        if (empty(source.searchUrl) || source.ruleSearch == null
                || empty(source.ruleSearch.get("bookList"))) {
            report.limited = true;
            report.warnings.add("搜索规则不完整");
        }
        if (source.ruleToc == null || empty(source.ruleToc.get("chapterList"))) {
            report.limited = true;
            report.warnings.add("缺少目录列表规则");
        }
        if (source.ruleContent == null || empty(source.ruleContent.get("content"))) {
            report.limited = true;
            report.warnings.add("缺少正文/图片规则");
        }
        if (!empty(source.loginUrl) || !empty(source.loginUi)) report.needsLogin = true;
        if (!empty(source.loginUi) || startsWithJs(source.loginUrl)) {
            report.limited = true;
            report.warnings.add("登录需要表单、脚本或浏览器");
        }

        String raw = source.rawJson == null ? "" : source.rawJson;
        addUnsupported(report, raw, JAVA_CALL, JAVA_SUPPORTED, "java.");
        addUnsupported(report, raw, SOURCE_CALL, SOURCE_SUPPORTED, "source.");
        addUnsupported(report, raw, COOKIE_CALL, COOKIE_SUPPORTED, "cookie.");
        return report;
    }

    public static String summarizeBatch(List<BookSource> sources) {
        if (sources == null || sources.isEmpty()) return "";
        int ready = 0, login = 0, limited = 0;
        for (BookSource source : sources) {
            Report report = analyze(source);
            if (report.ready()) ready++;
            if (report.needsLogin) login++;
            if (report.limited) limited++;
        }
        List<String> parts = new ArrayList<>();
        if (ready > 0) parts.add(ready + " 个可直接用");
        if (login > 0) parts.add(login + " 个需登录");
        if (limited > 0) parts.add(limited + " 个依赖高级功能");
        return parts.isEmpty() ? "" : "兼容检查：" + String.join("，", parts);
    }

    private static void addUnsupported(Report report, String raw, Pattern pattern,
                                       Set<String> supported, String prefix) {
        Matcher m = pattern.matcher(raw);
        Set<String> missing = new LinkedHashSet<>();
        while (m.find()) {
            String name = m.group(1);
            if (!supported.contains(name)) missing.add(prefix + name);
        }
        if (!missing.isEmpty()) {
            report.limited = true;
            report.warnings.add("未完整支持 " + String.join("/", missing));
        }
    }

    private static boolean startsWithJs(String value) {
        if (value == null) return false;
        String v = value.trim();
        return v.startsWith("@js:") || v.startsWith("<js>");
    }

    private static boolean empty(String value) {
        return value == null || value.trim().isEmpty();
    }
}
