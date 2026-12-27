package com.taotao.wanxiang.source;

import android.webkit.WebSettings;
import android.widget.Toast;

import com.taotao.wanxiang.util.ChineseConvert;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.AppContext;
import com.taotao.wanxiang.util.Http;
import com.taotao.wanxiang.util.Json;
import com.taotao.wanxiang.util.ReplaceRules;
import com.taotao.wanxiang.util.SourceCookies;

import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.mozilla.javascript.BaseFunction;
import org.mozilla.javascript.ClassShutter;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.ContextFactory;
import org.mozilla.javascript.Function;
import org.mozilla.javascript.NativeArray;
import org.mozilla.javascript.NativeObject;
import org.mozilla.javascript.Scriptable;
import org.mozilla.javascript.ScriptableObject;
import org.mozilla.javascript.Undefined;
import org.mozilla.javascript.Wrapper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class JsEngine {

    static final class JsTimeoutError extends Error {
        private static final long serialVersionUID = 1L;

        JsTimeoutError() {
            super("JS 执行超时");
        }
    }

    private static final java.util.regex.Pattern RESULT_ASSIGN_PATTERN =
            java.util.regex.Pattern.compile("(?m)^\\s*result\\s*=[^=]");

    private static final java.util.regex.Pattern R_ASSIGN_PATTERN =
            java.util.regex.Pattern.compile("(?m)^\\s*r\\s*=[^=]");

    private static final java.util.regex.Pattern PKCS7_PADDING_PATTERN =
            java.util.regex.Pattern.compile("(?i)pkcs7padding");

    private static final java.util.regex.Pattern OPERAND_PATTERN =
            java.util.regex.Pattern.compile("[A-Za-z_$\\(][\\w$\\.\\[\\]\\(\\)\\?: '\"\\-]*");

    static final int MAX_SCRIPT_CHARS = 2 * 1024 * 1024;

    static final int MAX_JS_STRING_CHARS = 16 * 1024 * 1024;

    static final int MAX_BRIDGE_NETWORK_CALLS = 128;

    static final int MAX_BRIDGE_WEBVIEW_CALLS = 16;

    private static final ClassShutter SANDBOX_SHUTTER = new ClassShutter() {
        @Override
        public boolean visibleToScripts(String fullClassName) {
            if (fullClassName.startsWith("org.jsoup.")) {

                if (fullClassName.startsWith("org.jsoup.Connection")
                        || fullClassName.startsWith("org.jsoup.helper.HttpConnection")
                        || fullClassName.startsWith("org.jsoup.helper.DataUtil")) {
                    return false;
                }
                return true;
            }
            if (fullClassName.startsWith("com.taotao.wanxiang.source.JsEngine")) {
                return true;
            }
            switch (fullClassName) {

                case "java.lang.Object":
                case "java.lang.String":
                case "java.lang.StringBuilder":
                case "java.lang.StringBuffer":
                case "java.lang.Boolean":
                case "java.lang.Character":
                case "java.lang.Byte":
                case "java.lang.Short":
                case "java.lang.Integer":
                case "java.lang.Long":
                case "java.lang.Float":
                case "java.lang.Double":
                case "java.lang.Number":
                case "java.lang.Math":
                case "java.lang.CharSequence":
                case "java.lang.Comparable":
                case "java.lang.Iterable":
                case "java.util.ArrayList":
                case "java.util.LinkedList":
                case "java.util.HashMap":
                case "java.util.LinkedHashMap":
                case "java.util.TreeMap":
                case "java.util.HashSet":
                case "java.util.LinkedHashSet":
                case "java.util.TreeSet":
                case "java.util.Date":
                case "java.util.List":
                case "java.util.Map":
                case "java.util.Set":
                case "java.util.Collection":
                case "java.util.Iterator":
                case "java.util.Map$Entry":
                    return true;
                default:
                    return false;
            }
        }
    };

    private static final ContextFactory FACTORY = new ContextFactory() {
        @Override
        protected Context makeContext() {
            Context cx = super.makeContext();

            cx.setOptimizationLevel(-1);
            cx.setLanguageVersion(Context.VERSION_ES6);
            cx.setInstructionObserverThreshold(4096);
            cx.setClassShutter(SANDBOX_SHUTTER);
            return cx;
        }

        @Override
        protected void observeInstructionCount(Context cx, int instructionCount) {
            Object deadline = cx.getThreadLocal("deadlineMs");
            if (deadline instanceof Long
                    && System.currentTimeMillis() > (Long) deadline) {
                throw new JsTimeoutError();
            }
        }
    };

    private final RuleContext ctx;
    private Scriptable scope;

    private Scriptable activeScope;
    private boolean libLoaded;

    private Scriptable targetScope() {
        return activeScope != null ? activeScope : scope;
    }

    JsEngine(RuleContext ctx) {
        this.ctx = ctx;
    }

    public Object eval(String code, Object result) {
        return eval(code, result, null);
    }

    private static final class Compiled {
        org.mozilla.javascript.Script script;
        String code;

        void install(Context cx, Scriptable scope, String source, String name) {
            if (script == null) script = cx.compileString(source, name, 1, null);
            script.exec(cx, scope);
        }
    }

    private static final ThreadLocal<Compiled> JSON_PATCH = ThreadLocal.withInitial(Compiled::new);
    private static final ThreadLocal<Compiled> STRING_PATCH = ThreadLocal.withInitial(Compiled::new);

    private Object eval(String code, Object result, Compiled compiled) {
        if (code == null || code.trim().isEmpty()) {
            return null;
        }
        if (code.length() > MAX_SCRIPT_CHARS) {
            System.out.println("[TaotaoJS] eval rejected: script too long " + code.length());
            return null;
        }
        String script = compiled != null && code.equals(compiled.code) ? null : normalizeScript(code);
        synchronized (this) {
            Context cx = FACTORY.enterContext();
            Object prevResult = CURRENT_RESULT.get();
            CURRENT_RESULT.set(result);
            Scriptable prevScope = SCOPE_HOLDER.get();

            Scriptable prevActiveScope = activeScope;
            Object prevDeadline = cx.getThreadLocal("deadlineMs");
            try {

                long deadline = evalDeadlineMs();
                if (prevDeadline instanceof Long) {
                    deadline = Math.min(deadline, (Long) prevDeadline);
                }
                cx.putThreadLocal("deadlineMs", deadline);
                ensureScope(cx, deadline);
                Scriptable evalScope = cx.newObject(scope);
                evalScope.setPrototype(scope);
                evalScope.setParentScope(null);
                activeScope = evalScope;
                SCOPE_HOLDER.set(evalScope);
                bindCommon(cx, result);
                Object raw;
                if (compiled == null) {
                    raw = cx.evaluateString(evalScope, script, "rule", 1, null);
                } else {
                    if (script != null) {
                        compiled.script = cx.compileString(script, "rule", 1, null);
                        compiled.code = code;
                    }
                    raw = compiled.script.exec(cx, evalScope);
                }
                return fromJs(raw);
            } catch (Throwable t) {

                System.out.println("[TaotaoJS] eval failed: "
                        + t.getClass().getSimpleName() + ": " + t.getMessage());
                return null;
            } finally {
                activeScope = prevActiveScope;
                cx.putThreadLocal("deadlineMs", prevDeadline);
                if (prevResult == null) {
                    CURRENT_RESULT.remove();
                } else {
                    CURRENT_RESULT.set(prevResult);
                }
                if (prevScope == null) {
                    SCOPE_HOLDER.remove();
                } else {
                    SCOPE_HOLDER.set(prevScope);
                }
                Context.exit();
            }
        }
    }

    public Object evalExpr(String expr, Object result) {
        return eval(expr, result);
    }

    public static void installIntoReplaceRules() {
        if (ReplaceRules.jsEvaluator == null) {
            ReplaceRules.jsEvaluator = new Replacement(null);
        }
    }

    private static final class Replacement implements ReplaceRules.JsEvaluator {
        private final Compiled compiled;

        Replacement(Compiled compiled) {
            this.compiled = compiled;
        }

        @Override public ReplaceRules.JsEvaluator forMatches() {
            return new Replacement(new Compiled());
        }

        @Override public String evalReplace(String js, String matched) {
            return evalReplace(js, matched,
                    com.taotao.wanxiang.util.RegexGuard.deadlineAfter(10_000L));
        }

        @Override public String evalReplace(String js, String matched, long deadlineNanos) {
            long remainMs = (deadlineNanos - System.nanoTime() + 999_999L) / 1_000_000L;
            if (remainMs <= 0) {
                return null;
            }
            long bounded = Math.max(1L, Math.min(10_000L, remainMs));
            RuleContext ctx = new RuleContext(null);
            ctx.jsTimeoutMs = bounded;
            ctx.jsBudgetEndMs = System.currentTimeMillis() + bounded;
            Object r = ctx.js().eval(js, matched, compiled);
            return r == null ? null : String.valueOf(r);
        }
    }

    static String normalizeScript(String code) {
        String script = rewriteOptionalChaining(code.trim());
        if (script.startsWith("=")) {
            script = script.substring(1).trim();
        }
        int nl = script.indexOf('\n');
        if (nl > 0) {
            String first = script.substring(0, nl).trim();
            String var = first.startsWith("result.replace(") ? "result"
                    : first.startsWith("r.replace(") ? "r" : null;
            if (var != null && first.endsWith(")")) {
                String rest = script.substring(nl + 1);
                boolean assignsLater = ("result".equals(var)
                        ? RESULT_ASSIGN_PATTERN : R_ASSIGN_PATTERN)
                        .matcher(rest).find();
                String[] restLines = rest.split("\n");
                String lastLine = "";
                for (int i = restLines.length - 1; i >= 0; i--) {
                    if (!restLines[i].trim().isEmpty()) {
                        lastLine = restLines[i].trim();
                        break;
                    }
                }
                if (assignsLater || lastLine.equals(var)) {
                    script = var + " = " + first + script.substring(nl);
                }
            }
        }
        return script;
    }

    static String rewriteOptionalChaining(String code) {
        if (code == null || !code.contains("?.")) {
            return code;
        }
        String cur = code;
        for (int pass = 0; pass < 8; pass++) {
            String next = rewriteOptionalChainingOnce(cur);
            if (next.equals(cur)) {
                return cur;
            }
            cur = next;
            if (!cur.contains("?.")) {
                return cur;
            }
        }
        return cur;
    }

    private static String rewriteOptionalChainingOnce(String code) {
        StringBuilder out = new StringBuilder(code.length());
        int n = code.length();
        int i = 0;
        while (i < n) {
            char c = code.charAt(i);
            if (c == '\'' || c == '"' || c == '`') {
                int end = skipString(code, i);
                out.append(code, i, end);
                i = end;
                continue;
            }
            if (c == '/' && i + 1 < n && code.charAt(i + 1) == '/') {
                int end = code.indexOf('\n', i);
                if (end < 0) end = n;
                out.append(code, i, end);
                i = end;
                continue;
            }
            if (c == '/' && i + 1 < n && code.charAt(i + 1) == '*') {
                int end = code.indexOf("*/", i + 2);
                end = end < 0 ? n : end + 2;
                out.append(code, i, end);
                i = end;
                continue;
            }
            if (c == '?' && i + 1 < n && code.charAt(i + 1) == '.'
                    && (i + 2 >= n || !Character.isDigit(code.charAt(i + 2)))) {
                String[] rewritten = tryRewriteAt(code, i, out);
                if (rewritten != null) {
                    out.setLength(out.length() - rewritten[0].length());
                    out.append(rewritten[1]);
                    i = Integer.parseInt(rewritten[2]);
                    continue;
                }
                int look = i + 2;
                while (look < n && Character.isWhitespace(code.charAt(look))) look++;
                if (look >= n || code.charAt(look) != '[') {
                    out.append('.');
                }
                i += 2;
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    private static int skipString(String s, int start) {
        char q = s.charAt(start);
        int i = start + 1;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\\') {
                i += 2;
                continue;
            }
            if (c == q) {
                return i + 1;
            }
            i++;
        }
        return s.length();
    }

    private static String[] tryRewriteAt(String code, int pos, StringBuilder out) {

        int end = out.length();
        int start = end;
        while (start > 0) {
            char ch = out.charAt(start - 1);
            if (Character.isLetterOrDigit(ch) || ch == '_' || ch == '$' || ch == '.') {
                start--;
            } else if (ch == ']') {
                int open = matchBackward(out, start - 1, '[', ']');
                if (open < 0) return null;
                start = open;
            } else if (ch == ')') {
                int open = matchBackward(out, start - 1, '(', ')');
                if (open < 0) return null;

                if (out.substring(open + 1, start - 1).contains("(")) return null;
                start = open;

                if (start > 0 && (Character.isLetterOrDigit(out.charAt(start - 1))
                        || out.charAt(start - 1) == '_' || out.charAt(start - 1) == '$'
                        || out.charAt(start - 1) == '.')) {
                    continue;
                }
                break;
            } else {
                break;
            }
        }
        if (start == end) return null;
        String operand = out.substring(start, end);
        if (operand.contains("(") && !operand.startsWith("(")) return null;
        if (!OPERAND_PATTERN.matcher(operand).matches()) return null;

        int j = pos + 2;
        StringBuilder chain = new StringBuilder();
        boolean first = true;
        while (j < code.length()) {
            char ch = code.charAt(j);
            if (first && ch == '[') {
                int close = matchForward(code, j, '[', ']');
                if (close < 0) return null;
                chain.append(code, j, close + 1);
                j = close + 1;
            } else if (first && (Character.isLetter(ch) || ch == '_' || ch == '$')) {
                int k = j;
                while (k < code.length() && (Character.isLetterOrDigit(code.charAt(k))
                        || code.charAt(k) == '_' || code.charAt(k) == '$')) k++;
                chain.append('.').append(code, j, k);
                j = k;
            } else if (!first && ch == '.' && j + 1 < code.length()
                    && (Character.isLetter(code.charAt(j + 1)) || code.charAt(j + 1) == '_'
                    || code.charAt(j + 1) == '$')) {
                int k = j + 1;
                while (k < code.length() && (Character.isLetterOrDigit(code.charAt(k))
                        || code.charAt(k) == '_' || code.charAt(k) == '$')) k++;
                chain.append(code, j, k);
                j = k;
            } else if (!first && ch == '[') {
                int close = matchForward(code, j, '[', ']');
                if (close < 0) return null;
                chain.append(code, j, close + 1);
                j = close + 1;
            } else if (!first && ch == '(') {
                int close = matchForward(code, j, '(', ')');
                if (close < 0) return null;
                chain.append(code, j, close + 1);
                j = close + 1;
            } else {
                break;
            }
            first = false;
        }
        if (chain.length() == 0) return null;
        String replacement = "(" + operand + "==null?undefined:" + operand + chain + ")";
        return new String[]{operand, replacement, String.valueOf(j)};
    }

    private static int matchBackward(CharSequence s, int close, char open, char closeCh) {
        int depth = 0;
        for (int i = close; i >= 0; i--) {
            char c = s.charAt(i);
            if (c == closeCh) depth++;
            else if (c == open) {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }

    private static int matchForward(String s, int open, char openCh, char closeCh) {
        int depth = 0;
        int i = open;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\'' || c == '"' || c == '`') {
                i = skipString(s, i);
                continue;
            }
            if (c == openCh) depth++;
            else if (c == closeCh) {
                depth--;
                if (depth == 0) return i;
            }
            i++;
        }
        return -1;
    }

    public static String stringify(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof String) {
            return (String) value;
        }
        if (value instanceof Element) {
            return ((Element) value).text();
        }
        if (value instanceof Number) {
            double d = ((Number) value).doubleValue();
            if (d == Math.floor(d) && !Double.isInfinite(d) && Math.abs(d) < 1e15) {
                return String.valueOf((long) d);
            }
            return value.toString();
        }
        if (value instanceof List) {
            List<?> list = (List<?>) value;
            return list.isEmpty() ? "" : stringify(list.get(0));
        }
        if (value instanceof Map) {
            return "";
        }
        return String.valueOf(value);
    }

    private long evalDeadlineMs() {
        long single = System.currentTimeMillis() + Math.max(200L, ctx.jsTimeoutMs);
        if (ctx.jsBudgetEndMs > 0L) {
            return Math.min(single, ctx.jsBudgetEndMs);
        }
        return single;
    }

    private void ensureScope(Context cx, long deadlineMs) {
        if (scope == null) {
            scope = cx.initStandardObjects();
            ScriptableObject.putProperty(scope, "java",
                    Context.javaToJS(new JavaBridge(ctx), scope));
            ScriptableObject.putProperty(scope, "cookie",
                    Context.javaToJS(new CookieBridge(ctx), scope));

            try {
                JSON_PATCH.get().install(cx, scope,
                        "(function(){ var _p = JSON.parse;"
                                + " JSON.parse = function(t){"
                                + " if (t !== null && typeof t === 'object') return t;"
                                + " return _p(t); }; })();",
                        "jsonParsePatch");
            } catch (Throwable ignored) {

            }

            try {
                STRING_PATCH.get().install(cx, scope,
                        "(function(){ var MAX = " + MAX_JS_STRING_CHARS + ";"
                                + " var rep = String.prototype.repeat;"
                                + " if (rep) String.prototype.repeat = function(n){"
                                + " if (this.length * n > MAX) throw new Error('string too large');"
                                + " return rep.call(this, n); };"
                                + " ['padStart','padEnd'].forEach(function(k){"
                                + " var orig = String.prototype[k]; if (!orig) return;"
                                + " String.prototype[k] = function(len, pad){"
                                + " if (len > MAX) throw new Error('string too large');"
                                + " return orig.call(this, len, pad); }; });"
                                + " })();",
                        "stringGuardPatch");
            } catch (Throwable ignored) {

            }
        }
        if (!libLoaded) {
            libLoaded = true;
            String lib = ctx.source == null ? "" : ctx.source.jsLib;
            if (lib != null && !lib.trim().isEmpty()) {
                try {
                    cx.putThreadLocal("deadlineMs", deadlineMs);
                    cx.evaluateString(scope, lib, "jsLib", 1, null);
                } catch (Throwable ignored) {

                }
            }
        }
    }

    private void bindCommon(Context cx, Object result) {
        Object jsResult = toJs(cx, result);
        if (result instanceof org.jsoup.nodes.Document) {
            jsResult = wrapDocumentResult(cx, (org.jsoup.nodes.Document) result, jsResult);
        }
        ScriptableObject.putProperty(targetScope(), "result", jsResult);

        ScriptableObject.putProperty(targetScope(), "r", jsResult);

        ScriptableObject.putProperty(targetScope(), "src", jsResult);
        ScriptableObject.putProperty(targetScope(), "baseUrl", ctx.baseUrl == null ? "" : ctx.baseUrl);
        ScriptableObject.putProperty(targetScope(), "key", ctx.key == null ? "" : ctx.key);
        ScriptableObject.putProperty(targetScope(), "page", ctx.page);
        ScriptableObject.putProperty(targetScope(), "eval", jsFunction((thisObj, args) -> {
            if (args.length == 0 || args[0] == null) return null;
            String code = String.valueOf(args[0]);
            if (code.length() > MAX_SCRIPT_CHARS) return null;
            Context current = Context.getCurrentContext();
            if (current == null) return null;
            return current.evaluateString(targetScope(),
                    normalizeScript(code), "eval", 1, null);
        }));

        NativeObject book = new NativeObject();
        putStr(book, "name", ctx.bookName);
        putStr(book, "author", ctx.bookAuthor);
        putStr(book, "bookUrl", ctx.bookUrl);
        putStr(book, "tocUrl", ctx.tocUrl);
        putStr(book, "kind", ctx.bookKind);
        putStr(book, "intro", ctx.bookIntro);
        putStr(book, "coverUrl", ctx.bookCover);
        putStr(book, "lastChapter", ctx.lastChapter);
        putStr(book, "origin", ctx.source == null ? "" : ctx.source.bookSourceUrl);
        putStr(book, "originName", ctx.source == null ? "" : ctx.source.bookSourceName);
        ScriptableObject.putProperty(targetScope(), "book", book);

        NativeObject source = new NativeObject();
        if (ctx.source != null) {
            putStr(source, "bookSourceUrl", ctx.source.bookSourceUrl);
            putStr(source, "bookSourceName", ctx.source.bookSourceName);
            putStr(source, "bookSourceGroup", ctx.source.bookSourceGroup);
            putStr(source, "bookSourceComment", ctx.source.bookSourceComment);
            putStr(source, "searchUrl", ctx.source.searchUrl);
            putStr(source, "exploreUrl", ctx.source.exploreUrl);
            putStr(source, "header", ctx.source.header);
            putStr(source, "loginUrl", ctx.source.loginUrl);
            source.put("bookSourceType", source, ctx.source.bookSourceType);

            putStr(source, "key", ctx.source.bookSourceUrl);
            source.put("getKey", source, jsFunction((thisObj, args) ->
                    ctx.source.bookSourceUrl == null ? "" : ctx.source.bookSourceUrl));
            source.put("getVariable", source, jsFunction((thisObj, args) -> {
                String name = args.length > 0 ? argString(args, 0) : "";
                Object local = ctx.vars.get(name);
                Object v = local != null ? local
                        : SourceRuleState.getSourceVariable(ctx.source, name);
                return v == null && name.isEmpty() ? "" : v;
            }));
            source.put("setVariable", source, jsFunction((thisObj, args) -> {
                if (args.length == 1) {
                    Object value = Context.javaToJS(args[0], targetScope());
                    SourceRuleState.setSourceVariable(ctx.source, "", fromJs(value));
                    ctx.vars.put("", fromJs(value));
                    return null;
                }
                String name = argString(args, 0);
                Object value = args.length > 1 ? Context.javaToJS(args[1], targetScope()) : null;
                SourceRuleState.setSourceVariable(ctx.source, name, fromJs(value));
                return null;
            }));
            source.put("getLoginHeader", source, jsFunction((thisObj, args) ->
                    SourceCookies.headerFor(ctx.source.bookSourceUrl,
                            ctx.baseUrl == null || ctx.baseUrl.isEmpty()
                                    ? ctx.source.bookSourceUrl : ctx.baseUrl)));
            source.put("putLoginHeader", source, jsFunction((thisObj, args) -> {
                String json = argString(args, 0);
                try {
                    Map<String, Object> h = Json.asObject(Json.parse(json));
                    String cookie = Json.asString(h.get("Cookie"), "");
                    if (cookie.isEmpty()) cookie = Json.asString(h.get("cookie"), "");
                    if (!cookie.isEmpty()) {
                        SourceCookies.absorbCookieHeader(ctx.source.bookSourceUrl, cookie);
                    }
                } catch (RuntimeException ignored) {

                }
                return null;
            }));
        }
        ScriptableObject.putProperty(targetScope(), "source", source);

        NativeObject chapter = new NativeObject();
        putStr(chapter, "url", ctx.chapterUrl);
        putStr(chapter, "title", ctx.chapterTitle);
        chapter.put("index", chapter, ctx.chapterIndex);
        ScriptableObject.putProperty(targetScope(), "chapter", chapter);
    }

    private static void putStr(NativeObject obj, String name, String value) {
        obj.put(name, obj, value == null ? "" : value);
    }

    private interface JsBridgeCall {
        Object call(Scriptable thisObj, Object[] args);
    }

    private static Function jsFunction(final JsBridgeCall body) {
        return new BaseFunction() {
            @Override
            public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                return body.call(thisObj, args);
            }
        };
    }

    private static String argString(Object[] args, int index) {
        if (args == null || index < 0 || index >= args.length || args[index] == null) return "";
        return Context.toString(args[index]);
    }

    public static final class CookieBridge {
        private final RuleContext ctx;

        CookieBridge(RuleContext ctx) {
            this.ctx = ctx;
        }

        private String sourceKey() {
            return ctx == null || ctx.source == null ? "" : ctx.source.bookSourceUrl;
        }

        public String getCookie(String url) {
            String target = url == null ? "" : SourceEngine.resolve(ctx.baseUrl, url);
            if (!WebViewFetcher.isHttpUrl(target)) target = sourceKey();
            return SourceCookies.headerFor(sourceKey(), target);
        }

        public void replaceCookie(String url, String value) {
            String target = url == null ? "" : SourceEngine.resolve(ctx.baseUrl, url);
            if (!WebViewFetcher.isHttpUrl(target)) target = sourceKey();
            SourceCookies.absorbCookieHeader(sourceKey(), value, target);
        }

        public void removeCookie(String url) {
            String target = url == null ? "" : SourceEngine.resolve(ctx.baseUrl, url);
            if (!WebViewFetcher.isHttpUrl(target)) SourceCookies.clear(sourceKey());
            else SourceCookies.clearForUrl(sourceKey(), target);
        }
    }

    private Object wrapDocumentResult(Context cx, org.jsoup.nodes.Document doc,
                                      Object docJs) {
        try {
            ScriptableObject.putProperty(targetScope(), "__resultDoc", docJs);
            ScriptableObject.putProperty(targetScope(), "__resultHtml", doc.html());
            Object wrapped = cx.evaluateString(targetScope(),
                    "(function(){ var s = new String(__resultHtml);"
                            + " s.select = function(q){ return __resultDoc.select(q); };"
                            + " s.selectFirst = function(q){ return __resultDoc.selectFirst(q); };"
                            + " s.getElementsByTag = function(t){ return __resultDoc.getElementsByTag(t); };"
                            + " s.getElementsByClass = function(c){ return __resultDoc.getElementsByClass(c); };"
                            + " s.getElementById = function(i){ return __resultDoc.getElementById(i); };"
                            + " s.text = function(){ return __resultDoc.text(); };"
                            + " s.html = function(){ return __resultDoc.html(); };"
                            + " s.outerHtml = function(){ return __resultDoc.outerHtml(); };"
                            + " s.attr = function(n){ return __resultDoc.attr(n); };"
                            + " s.body = function(){ return __resultDoc.body(); };"
                            + " return s; })()",
                    "resultWrap", 1, null);
            return wrapped != null ? wrapped : docJs;
        } catch (Throwable t) {
            return docJs;
        }
    }

    private static final int MAX_CONVERT_DEPTH = 32;

    static Object toJs(Context cx, Object value) {
        return toJs(cx, value, 0, new int[]{MAX_FROM_JS_ELEMENTS});
    }

    private static Object toJs(Context cx, Object value, int depth, int[] remaining) {
        if (value == null || depth > MAX_CONVERT_DEPTH || --remaining[0] < 0) {
            return null;
        }
        if (value instanceof Map) {
            NativeObject obj = new NativeObject();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) value).entrySet()) {
                if (e.getKey() == null) {
                    continue;
                }
                Object v = toJs(cx, e.getValue(), depth + 1, remaining);
                obj.put(String.valueOf(e.getKey()), obj, v == null ? Undefined.instance : v);
            }
            return obj;
        }
        if (value instanceof List) {
            List<?> list = (List<?>) value;
            int n = Math.min(list.size(), Math.max(0, remaining[0]));
            Object[] items = new Object[n];
            for (int i = 0; i < n; i++) {
                Object v = toJs(cx, list.get(i), depth + 1, remaining);
                items[i] = v == null ? Undefined.instance : v;
            }
            return cx.newArray(SCOPE_HOLDER.get(), items);
        }
        if (value instanceof String || value instanceof Number || value instanceof Boolean) {
            return value;
        }

        return Context.javaToJS(value, SCOPE_HOLDER.get());
    }

    private static final ThreadLocal<Scriptable> SCOPE_HOLDER = new ThreadLocal<>();

    private static final ThreadLocal<Object> CURRENT_RESULT = new ThreadLocal<>();

    static Object fromJs(Object value) {
        return fromJs(value, 0, new int[]{MAX_FROM_JS_ELEMENTS});
    }

    private static final int MAX_FROM_JS_ELEMENTS = 100_000;

    private static Object fromJs(Object value, int depth, int[] remaining) {
        if (value == null || value instanceof Undefined || depth > MAX_CONVERT_DEPTH) {
            return null;
        }
        if (value instanceof Wrapper) {
            return fromJs(((Wrapper) value).unwrap(), depth + 1, remaining);
        }
        if (value instanceof NativeArray) {
            NativeArray arr = (NativeArray) value;
            List<Object> out = new ArrayList<>();
            long len = arr.getLength();
            for (long i = 0; i < len && i <= Integer.MAX_VALUE; i++) {
                if (--remaining[0] < 0) {
                    break;
                }
                Object item = arr.get((int) i, arr);
                if (item == Scriptable.NOT_FOUND) {
                    continue;
                }
                out.add(fromJs(item, depth + 1, remaining));
            }
            return out;
        }
        if (value instanceof NativeObject) {
            Map<String, Object> out = new LinkedHashMap<>();
            NativeObject obj = (NativeObject) value;
            for (Object id : obj.getIds()) {
                if (id instanceof String) {
                    if (--remaining[0] < 0) {
                        break;
                    }
                    out.put((String) id, fromJs(obj.get((String) id, obj), depth + 1, remaining));
                }
            }
            return out;
        }
        if (value instanceof CharSequence) {
            String str = value.toString();

            return str.length() > MAX_JS_STRING_CHARS
                    ? str.substring(0, MAX_JS_STRING_CHARS) : str;
        }
        return value;
    }

    public static final class JavaBridge {
        private static final int JS_HTTP_TIMEOUT_MS = 15_000;

        static final int CACHE_FILE_MAX_BYTES = 8 * 1024 * 1024;

        static final long CACHE_DIR_MAX_BYTES = 64L * 1024 * 1024;

        static final int CACHE_DIR_MAX_FILES = 256;

        static boolean enforceCacheQuota(File dir, long incomingBytes) {
            File[] files = dir.listFiles();
            if (files == null) {
                return incomingBytes <= CACHE_DIR_MAX_BYTES;
            }
            java.util.List<File> list = new java.util.ArrayList<>();
            long total = 0L;
            for (File f : files) {
                if (f.isFile()) {
                    list.add(f);
                    total += f.length();
                }
            }
            list.sort(java.util.Comparator.comparingLong(File::lastModified));
            int idx = 0;
            while ((total + incomingBytes > CACHE_DIR_MAX_BYTES
                    || list.size() - idx >= CACHE_DIR_MAX_FILES)
                    && idx < list.size()) {
                File old = list.get(idx++);
                total -= old.length();

                old.delete();
            }
            return total + incomingBytes <= CACHE_DIR_MAX_BYTES
                    && list.size() - idx < CACHE_DIR_MAX_FILES;
        }

        private final RuleContext ctx;

        JavaBridge(RuleContext ctx) {
            this.ctx = ctx;
        }

        private int httpTimeoutMs() {
            long deadline = bridgeDeadlineMs();
            if (deadline > 0) {
                long remain = deadline - System.currentTimeMillis();
                if (remain <= 0) {
                    return -1;
                }

                return (int) Math.min(JS_HTTP_TIMEOUT_MS, Math.max(1L, remain));
            }
            return JS_HTTP_TIMEOUT_MS;
        }

        private long bridgeDeadlineMs() {
            Context cx = Context.getCurrentContext();
            if (cx != null) {
                Object deadline = cx.getThreadLocal("deadlineMs");
                if (deadline instanceof Long) {
                    return (Long) deadline;
                }
            }
            return 0L;
        }

        private boolean networkGate() {
            if (++ctx.bridgeNetworkCalls > MAX_BRIDGE_NETWORK_CALLS) {
                ctx.noteBridgeError("call-limit");
                return false;
            }
            return true;
        }

        private String errorKind(Throwable e) {
            if (e instanceof javax.net.ssl.SSLException) return "ssl";
            if (e instanceof java.net.SocketTimeoutException) return "timeout";
            if (e instanceof java.net.UnknownHostException) return "dns";
            if (e instanceof java.net.ConnectException) return "connect";
            String m = e == null ? "" : String.valueOf(e.getMessage());
            if (m.contains("总时长超时")) return "budget";
            if (m.contains("超过上限")) return "too-large";
            if (m.contains("不支持的 URL 协议")) return "scheme";
            return e == null ? "error" : "error:" + e.getClass().getSimpleName();
        }

        private void noteHttpCode(int code) {
            if (code >= 400) {
                ctx.noteBridgeError("http:" + code);
            } else {
                ctx.noteBridgeError("");
            }
        }

        public String lastError() {
            return ctx.lastBridgeError == null ? "" : ctx.lastBridgeError;
        }

        private Map<String, String> sourceHeaders() {
            if (ctx.source == null) {
                return new LinkedHashMap<>();
            }
            return SourceEngine.parseHeader(ctx.source.header);
        }

        private String cookieKey() {
            return ctx != null && ctx.source != null ? ctx.source.bookSourceUrl : null;
        }

        private Map<String, String> mergeHeaders(String headersJson) {
            Map<String, String> out = sourceHeaders();
            if (headersJson != null && !headersJson.trim().isEmpty()) {
                try {
                    Map<String, Object> parsed = Json.asObject(Json.parse(headersJson));
                    for (Map.Entry<String, Object> e : parsed.entrySet()) {
                        if (e.getKey() != null) {
                            out.put(e.getKey(), Json.asString(e.getValue(), ""));
                        }
                    }
                } catch (RuntimeException ignored) {

                }
            }
            return out;
        }

        public String ajax(String url) {
            if (url == null || url.isEmpty()) {
                return "";
            }
            int timeout = httpTimeoutMs();
            if (timeout < 0 || !networkGate()) {
                if (timeout < 0) ctx.noteBridgeError("budget");
                return "";
            }
            try {
                CharsetDecider.UrlOptions opt =
                        CharsetDecider.parseUrlOptions(absUrl(url));
                Map<String, String> headers = sourceHeaders();
                headers.putAll(opt.headers);
                Http.Response resp = Http.requestWithDeadline(opt.url,
                        opt.method == null ? (opt.body != null ? "POST" : "GET") : opt.method,
                        headers, opt.body, opt.charset, timeout, cookieKey(),
                        bridgeDeadlineMs());
                noteHttpCode(resp.code);
                return resp.body == null ? "" : resp.body;
            } catch (Exception e) {
                ctx.noteBridgeError(errorKind(e));
                return "";
            }
        }

        public JsResponse connect(String url) {
            if (url == null || url.isEmpty()) {
                return new JsResponse(null);
            }
            int timeout = httpTimeoutMs();
            if (timeout < 0 || !networkGate()) {
                if (timeout < 0) ctx.noteBridgeError("budget");
                return new JsResponse(null, ctx.lastBridgeError);
            }
            try {
                Http.Response resp = Http.requestWithDeadline(absUrl(url), "GET",
                        sourceHeaders(), null, null, timeout, cookieKey(),
                        bridgeDeadlineMs());
                noteHttpCode(resp.code);
                return new JsResponse(resp, ctx.lastBridgeError);
            } catch (Exception e) {
                ctx.noteBridgeError(errorKind(e));
                return new JsResponse(null, ctx.lastBridgeError);
            }
        }

        public String get(String url, String headersJson) {
            if (url == null || url.isEmpty()) {
                return "";
            }
            int timeout = httpTimeoutMs();
            if (timeout < 0 || !networkGate()) {
                if (timeout < 0) ctx.noteBridgeError("budget");
                return "";
            }
            try {
                Http.Response resp = Http.requestWithDeadline(absUrl(url), "GET",
                        mergeHeaders(headersJson), null, null, timeout, cookieKey(),
                        bridgeDeadlineMs());
                noteHttpCode(resp.code);
                return resp.body == null ? "" : resp.body;
            } catch (Exception e) {
                ctx.noteBridgeError(errorKind(e));
                return "";
            }
        }

        public String toURL(String url) {
            return url == null ? "" : absUrl(url);
        }

        public String post(String url, String body) {
            return post(url, body, null);
        }

        public String post(String url, String body, String headersJson) {
            if (url == null || url.isEmpty()) {
                return "";
            }
            int timeout = httpTimeoutMs();
            if (timeout < 0 || !networkGate()) {
                if (timeout < 0) ctx.noteBridgeError("budget");
                return "";
            }
            try {
                Http.Response resp = Http.requestWithDeadline(absUrl(url), "POST",
                        mergeHeaders(headersJson), body, null, timeout, cookieKey(),
                        bridgeDeadlineMs());
                noteHttpCode(resp.code);
                return resp.body == null ? "" : resp.body;
            } catch (Exception e) {
                ctx.noteBridgeError(errorKind(e));
                return "";
            }
        }

        private String absUrl(String url) {
            if (url.regionMatches(true, 0, "http://", 0, 7)
                    || url.regionMatches(true, 0, "https://", 0, 8)) {
                return url;
            }
            String resolved = SourceEngine.resolve(ctx.baseUrl, url);
            return resolved.isEmpty() ? url : resolved;
        }

        public String base64Encode(String s) {
            if (s == null) {
                return "";
            }
            return Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));
        }

        public String base64Decode(String s) {
            if (s == null) {
                return "";
            }
            try {
                return new String(Base64.getMimeDecoder().decode(s), StandardCharsets.UTF_8);
            } catch (Exception e) {
                return "";
            }
        }

        public byte[] base64DecodeToByteArray(String s) {
            if (s == null) return new byte[0];
            try {
                return Base64.getMimeDecoder().decode(s);
            } catch (Exception e) {
                return new byte[0];
            }
        }

        public String md5Encode(String s) {
            return md5Hex(s, 32);
        }

        public String md5Encode16(String s) {
            return md5Hex(s, 16);
        }

        private String md5Hex(String s, int len) {
            if (s == null) {
                return "";
            }
            try {
                byte[] digest = MessageDigest.getInstance("MD5")
                        .digest(s.getBytes(StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                for (byte b : digest) {
                    sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
                }
                String hex = sb.toString();
                return len == 16 ? hex.substring(8, 24) : hex;
            } catch (Exception e) {
                return "";
            }
        }

        public String encodeURI(String s) {
            return encode(s, ";/?:@&=+$,-_.!~*'()#");
        }

        public String encodeURIComponent(String s) {
            return encode(s, "-_.!~*'()");
        }

        private String encode(String s, String extraSafe) {
            if (s == null) {
                return "";
            }
            StringBuilder out = new StringBuilder();
            for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
                int c = b & 0xff;
                boolean safe = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                        || (c >= '0' && c <= '9') || extraSafe.indexOf(c) >= 0;
                if (safe) {
                    out.append((char) c);
                } else {
                    out.append('%');
                    out.append(Character.toUpperCase(Character.forDigit((c >> 4) & 0xf, 16)));
                    out.append(Character.toUpperCase(Character.forDigit(c & 0xf, 16)));
                }
            }
            return out.toString();
        }

        public String hexEncodeToString(String s) {
            if (s == null) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
                sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
            }
            return sb.toString();
        }

        public String hexDecodeToString(String hex) {
            if (hex == null) {
                return "";
            }
            try {
                String h = hex.trim();
                byte[] bytes = new byte[h.length() / 2];
                for (int i = 0; i < bytes.length; i++) {
                    bytes[i] = (byte) Integer.parseInt(h.substring(i * 2, i * 2 + 2), 16);
                }
                return new String(bytes, StandardCharsets.UTF_8);
            } catch (Exception e) {
                return "";
            }
        }

        public Object get(String key) {
            if (key == null) {
                return null;
            }
            return ctx.vars.get(key);
        }

        public void put(String key, Object value) {
            if (key == null || key.length() > 256) {
                return;
            }

            if (!ctx.vars.containsKey(key) && ctx.vars.size() >= 256) {
                return;
            }
            ctx.vars.put(key, fromJs(value));
        }

        public String log(Object msg) {
            System.out.println("[TaotaoJS] " + String.valueOf(msg));
            return "";
        }

        public void toast(Object msg) {
            showToast(String.valueOf(msg), false);
        }

        public void longToast(Object msg) {
            showToast(String.valueOf(msg), true);
        }

        public String startBrowserAwait(String url, String title) {
            return "";
        }

        public String startBrowserAwait(String url, String title, boolean refetch) {
            return "";
        }

        public void refreshExplore() {
        }

        public Object searchBook(String keyword) {
            return null;
        }

        public Object reGetBook() {
            return null;
        }

        private void showToast(final String msg, final boolean longDuration) {
            final android.content.Context app = AppContext.get();
            if (app == null) {
                log(msg);
                return;
            }
            App.onMain(() -> Toast.makeText(app, msg,
                    longDuration ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show());
        }

        public String webView(String html, String url, String js) {
            return runWebViewBridge(html, url, js, null, WebViewFetcher.WV_MODE_JS);
        }

        public String webView(String url, String js) {
            return runWebViewBridge(null, url, js, null, WebViewFetcher.WV_MODE_JS);
        }

        public String webViewGetSource(String url) {
            return runWebViewBridge(null, url, null, null, WebViewFetcher.WV_MODE_SOURCE);
        }

        public String webViewGetSource(String url, String js) {
            return runWebViewBridge(null, url, js, null, WebViewFetcher.WV_MODE_SOURCE);
        }

        public String webViewGetSource(String url, String js, String sourceRegex) {
            return runWebViewBridge(null, url, js, sourceRegex,
                    WebViewFetcher.WV_MODE_SOURCE);
        }

        public String webViewGetOverrideUrl(String url, String js, String overrideUrlRegex) {
            return runWebViewBridge(null, url, js, overrideUrlRegex,
                    WebViewFetcher.WV_MODE_CAPTURE);
        }

        public String webViewGetOverrideUrl(String url, String overrideUrlRegex) {
            return runWebViewBridge(null, url, null, overrideUrlRegex,
                    WebViewFetcher.WV_MODE_CAPTURE);
        }

        private String runWebViewBridge(String html, String url, String js,
                                        String regex, int mode) {
            boolean hasHtml = html != null && !html.isEmpty();
            if (!hasHtml && (url == null || url.isEmpty())) {
                return "";
            }
            int timeout = httpTimeoutMs();
            if (timeout < 0) {
                ctx.noteBridgeError("budget");
                return "";
            }
            if (++ctx.bridgeWebViewCalls > MAX_BRIDGE_WEBVIEW_CALLS) {
                ctx.noteBridgeError("call-limit");
                return "";
            }

            int wait = timeout;
            try {
                String target = hasHtml ? url : absUrl(url);
                WebViewFetcher.JsOutcome o = WebViewFetcher.runInWebView(
                        html, target, sourceHeaders(), js, regex, mode, wait, cookieKey());
                if (o != null && o.failure != null) {
                    ctx.noteBridgeError("webview:" + o.failure);
                } else {
                    ctx.noteBridgeError("");
                }
                return o == null || o.value == null ? "" : o.value;
            } catch (Throwable t) {
                ctx.noteBridgeError("webview:error:" + t.getClass().getSimpleName());

                log("webView 桥调用失败（回空串）: " + t);
                return "";
            }
        }

        public String getWebViewUA() {
            android.content.Context app = AppContext.get();
            if (app != null) {
                try {
                    return WebSettings.getDefaultUserAgent(app);
                } catch (Throwable ignored) {

                }
            }
            return Http.DEFAULT_UA;
        }

        public String cacheFile(String url) {
            String body = ajax(url);
            android.content.Context app = AppContext.get();
            if (body.isEmpty() || app == null) return "";
            try {
                File dir = new File(app.getCacheDir(), "js_files");
                if (!dir.isDirectory() && !dir.mkdirs()) return "";

                byte[] data = body.getBytes(StandardCharsets.UTF_8);
                if (data.length > CACHE_FILE_MAX_BYTES
                        || !enforceCacheQuota(dir, data.length)) {
                    ctx.noteBridgeError("cache-quota");
                    return "";
                }
                File out = new File(dir, md5Encode(absUrl(url)) + ".cache");
                FileOutputStream fos = new FileOutputStream(out);
                try {
                    fos.write(data);
                } finally {
                    fos.close();
                }
                return out.getAbsolutePath();
            } catch (Exception e) {
                return "";
            }
        }

        public String randomUUID() {
            return UUID.randomUUID().toString();
        }

        public String timeFormat(long time) {
            return timeFormat(time, "yyyy-MM-dd HH:mm");
        }

        public String timeFormat(long time, String pattern) {
            try {
                SimpleDateFormat f = new SimpleDateFormat(
                        pattern == null || pattern.isEmpty() ? "yyyy-MM-dd HH:mm" : pattern,
                        Locale.CHINA);
                return f.format(new Date(time));
            } catch (Exception e) {
                return "";
            }
        }

        public String timeFormatUTC(long time, String pattern, int offsetHours) {
            try {
                SimpleDateFormat f = new SimpleDateFormat(
                        pattern == null || pattern.isEmpty() ? "yyyy-MM-dd HH:mm" : pattern,
                        Locale.ROOT);
                String zone = offsetHours == 0 ? "UTC" : String.format(Locale.ROOT,
                        "GMT%+03d:00", offsetHours);
                f.setTimeZone(TimeZone.getTimeZone(zone));
                return f.format(new Date(time));
            } catch (Exception e) {
                return "";
            }
        }

        public CryptoBridge createSymmetricCrypto(String transformation,
                                                  String key, String iv) {
            return new CryptoBridge(transformation, key, iv);
        }

        public byte[] aesBase64DecodeToByteArray(String data, String key,
                                                 String transformation, String iv) {
            try {
                byte[] encrypted = Base64.getMimeDecoder().decode(data == null ? "" : data);
                return new CryptoBridge(transformation, key, iv).decrypt(encrypted);
            } catch (Exception e) {
                return new byte[0];
            }
        }

        public String aesBase64DecodeToString(String data, String key,
                                              String transformation, String iv) {
            return new String(aesBase64DecodeToByteArray(data, key, transformation, iv),
                    StandardCharsets.UTF_8);
        }

        public String encodeUrl(String s) throws UnsupportedEncodingException {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8").replace("+", "%20");
        }

        public Object getElements(String rule) {
            Object base = CURRENT_RESULT.get();
            if (base == null || rule == null || rule.trim().isEmpty()) {
                return toJsList(new ArrayList<>());
            }
            return toJsList(AnalyzeRule.getElements(ctx, base, stripRuleAtPrefix(rule)));
        }

        public Object getElement(String rule) {
            Object base = CURRENT_RESULT.get();
            if (base == null || rule == null || rule.trim().isEmpty()) {
                return null;
            }
            List<Object> elements = AnalyzeRule.getElements(ctx, base, stripRuleAtPrefix(rule));
            if (elements.isEmpty()) {
                return null;
            }
            Context cx = Context.getCurrentContext();
            Scriptable scope = SCOPE_HOLDER.get();
            return cx == null || scope == null ? elements.get(0) : toJs(cx, elements.get(0));
        }

        public String getString(String rule) {
            return getString(rule, false);
        }

        public String getString(String rule, boolean isUrl) {
            Object base = CURRENT_RESULT.get();
            if (base == null || rule == null || rule.trim().isEmpty()) {
                return "";
            }
            String value = AnalyzeRule.getString(ctx, base, stripRuleAtPrefix(rule));
            if (isUrl && !value.isEmpty()) {
                value = absUrl(value);
            }
            return value;
        }

        public Object getStringList(String rule) {
            Object base = CURRENT_RESULT.get();
            if (base == null || rule == null || rule.trim().isEmpty()) {
                return toJsList(new ArrayList<>());
            }
            String r = stripRuleAtPrefix(rule);

            List<Object> nodes = AnalyzeRule.getElements(ctx, base, r);
            if (nodes.size() == 1 && nodes.get(0) instanceof List) {
                List<String> flat = new ArrayList<>();
                for (Object item : (List<?>) nodes.get(0)) {
                    String s = bridgeScalar(item);
                    if (!s.isEmpty()) {
                        flat.add(s);
                    }
                }
                return toJsList(flat);
            }
            return toJsList(AnalyzeRule.getStrings(ctx, base, r));
        }

        private static String bridgeScalar(Object value) {
            if (value == null) {
                return "";
            }
            if (value instanceof String) {
                return (String) value;
            }
            if (value instanceof Number || value instanceof Boolean) {
                return String.valueOf(value);
            }
            if (value instanceof Element) {
                return ((Element) value).text();
            }
            return "";
        }

        private static String stripRuleAtPrefix(String rule) {
            String r = rule.trim();
            return r.startsWith("@@") ? r.substring(1) : r;
        }

        private Object toJsList(List<?> list) {
            Context cx = Context.getCurrentContext();
            Scriptable scope = SCOPE_HOLDER.get();
            if (cx == null || scope == null) {
                return list;
            }
            Object arr = toJs(cx, new ArrayList<>(list));
            try {
                ScriptableObject.putProperty(scope, "__bridgeList", arr);
                cx.evaluateString(scope,
                        "__bridgeList.size = function(){ return this.length; };"
                                + "__bridgeList.get = function(i){ return this[i]; };"
                                + "__bridgeList.toArray = function(){"
                                + " var a = []; for (var i = 0; i < this.length; i++) { a.push(this[i]); }"
                                + " return a; };",
                        "bridgeList", 1, null);
            } catch (Throwable ignored) {

            }
            return arr;
        }

        public void setContent(Object content) {
            CURRENT_RESULT.set(content);
        }

        public void setContent(Object content, String baseUrl) {
            CURRENT_RESULT.set(content);
            if (baseUrl != null && !baseUrl.isEmpty()) {
                ctx.baseUrl = baseUrl;
            }
        }

        public String t2s(Object input) {
            return ChineseConvert.t2s(convertInputText(input));
        }

        public String s2t(Object input) {
            return ChineseConvert.s2t(convertInputText(input));
        }

        private static String convertInputText(Object input) {
            if (input == null) {
                return "";
            }
            if (input instanceof Element) {
                return ((Element) input).outerHtml();
            }
            if (input instanceof CharSequence || input instanceof Number
                    || input instanceof Boolean) {
                return input.toString();
            }
            try {

                return Context.toString(input);
            } catch (Throwable t) {
                return String.valueOf(input);
            }
        }
    }

    public static final class CryptoBridge {
        private final String transformation;
        private final byte[] key;
        private final byte[] iv;

        CryptoBridge(String transformation, String key, String iv) {
            String t = transformation == null ? "" : transformation.trim();
            t = PKCS7_PADDING_PATTERN.matcher(t).replaceAll("PKCS5Padding");
            this.transformation = t.isEmpty() ? "AES/CBC/PKCS5Padding" : t;
            this.key = normalizedKeyBytes(key);
            this.iv = normalizedIvBytes(iv);
        }

        public byte[] decrypt(byte[] data) {
            if (data == null || data.length == 0) return new byte[0];
            try {
                Cipher cipher = Cipher.getInstance(transformation);
                SecretKeySpec keySpec = new SecretKeySpec(key, "AES");
                if (transformation.toUpperCase(Locale.ROOT).contains("/CBC/")
                        || transformation.toUpperCase(Locale.ROOT).contains("/CTR/")) {
                    cipher.init(Cipher.DECRYPT_MODE, keySpec, new IvParameterSpec(iv));
                } else {
                    cipher.init(Cipher.DECRYPT_MODE, keySpec);
                }
                return cipher.doFinal(data);
            } catch (Exception e) {
                return new byte[0];
            }
        }

        public String decryptStr(Object data) {
            try {
                byte[] bytes;
                if (data instanceof byte[]) {
                    bytes = (byte[]) data;
                } else {
                    bytes = Base64.getMimeDecoder().decode(Context.toString(data));
                }
                return new String(decrypt(bytes), StandardCharsets.UTF_8);
            } catch (Exception e) {
                return "";
            }
        }

        private static byte[] normalizedKeyBytes(String value) {
            byte[] raw = value == null ? new byte[0] : value.getBytes(StandardCharsets.UTF_8);
            int size = raw.length <= 16 ? 16 : raw.length <= 24 ? 24 : 32;
            return Arrays.copyOf(raw, size);
        }

        private static byte[] normalizedIvBytes(String value) {
            byte[] raw = value == null ? new byte[0] : value.getBytes(StandardCharsets.UTF_8);
            return Arrays.copyOf(raw, 16);
        }
    }

    public static final class JsResponse {
        private final Http.Response resp;
        private final String error;

        JsResponse(Http.Response resp) {
            this(resp, "");
        }

        JsResponse(Http.Response resp, String error) {
            this.resp = resp;
            this.error = error == null ? "" : error;
        }

        public String error() {
            return error;
        }

        public String body() {
            return resp == null || resp.body == null ? "" : resp.body;
        }

        public int code() {
            return resp == null ? 0 : resp.code;
        }

        public String url() {
            return resp == null || resp.finalUrl == null ? "" : resp.finalUrl;
        }

        public String header(String name) {
            if (resp == null || name == null) {
                return "";
            }
            for (Map.Entry<String, String> e : resp.headers.entrySet()) {
                if (e.getKey() != null && e.getKey().equalsIgnoreCase(name)) {
                    return e.getValue() == null ? "" : e.getValue();
                }
            }
            return "";
        }

        @Override
        public String toString() {
            return body();
        }
    }

}
