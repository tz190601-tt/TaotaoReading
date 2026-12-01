package com.taotao.reading.source;

import com.taotao.reading.util.Http;
import com.taotao.reading.util.Json;

import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.ContextFactory;
import org.mozilla.javascript.NativeArray;
import org.mozilla.javascript.NativeObject;
import org.mozilla.javascript.Scriptable;
import org.mozilla.javascript.ScriptableObject;
import org.mozilla.javascript.Undefined;
import org.mozilla.javascript.Wrapper;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Legado JS 规则引擎（Rhino 实现）。
 *
 * <p>一个 {@link RuleContext} 对应一个 JsEngine 实例与一个 Rhino 作用域：
 * 书源的 jsLib 在首次求值时执行一次（定义的全局函数可被后续规则 JS 调用）。
 * 每次求值前刷新绑定：{@code result}（当前结果）与别名 {@code r}、
 * {@code baseUrl}、
 * {@code book}、{@code source}、{@code chapter}、{@code key}、{@code page}，
 * 以及 Legado 兼容的 {@code java} 工具对象（见 {@link JavaBridge}）。</p>
 *
 * <p>隔离与健壮性：强制解释执行（optimizationLevel=-1，Android 必需）；
 * 指令计数观察者实现单次求值超时（默认见 {@link RuleContext#jsTimeoutMs}）；
 * 任何异常 / 超时都被吞掉并返回 null，绝不向上抛、绝不拖死调用线程之外的
 * 逻辑（求值在调用方后台线程同步执行，超时后立即放弃本次结果）。</p>
 */
public final class JsEngine {

    /** JS 超时时由指令观察者抛出的错误（内部使用）。 */
    static final class JsTimeoutError extends Error {
        JsTimeoutError() {
            super("JS 执行超时");
        }
    }

    /** 带超时观察的 ContextFactory（全局单例）。 */
    private static final ContextFactory FACTORY = new ContextFactory() {
        @Override
        protected Context makeContext() {
            Context cx = super.makeContext();
            // Android/ART 无法加载运行时生成的 JVM 字节码，必须解释执行
            cx.setOptimizationLevel(-1);
            cx.setLanguageVersion(Context.VERSION_ES6);
            cx.setInstructionObserverThreshold(4096);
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
    private boolean libLoaded;

    JsEngine(RuleContext ctx) {
        this.ctx = ctx;
    }

    // ------------------------------------------------------------------
    // 对外求值入口
    // ------------------------------------------------------------------

    /**
     * 执行一段 JS 代码（脚本语义，返回最后表达式的值），
     * {@code result} 为绑定的当前结果。失败 / 超时返回 null。
     */
    public Object eval(String code, Object result) {
        if (code == null || code.trim().isEmpty()) {
            return null;
        }
        String script = normalizeScript(code);
        synchronized (this) {
            Context cx = FACTORY.enterContext();
            try {
                ensureScope(cx);
                SCOPE_HOLDER.set(scope);
                bindCommon(cx, result);
                cx.putThreadLocal("deadlineMs",
                        System.currentTimeMillis() + Math.max(200L, ctx.jsTimeoutMs));
                Object raw = cx.evaluateString(scope, script, "rule", 1, null);
                return fromJs(raw);
            } catch (Throwable t) {
                // JS 报错 / 超时：隔离处理，返回 null（调用方按空结果走）
                return null;
            } finally {
                SCOPE_HOLDER.remove();
                Context.exit();
            }
        }
    }

    /** 求值一个 JS 表达式（{{...}} 内嵌表达式与 URL 模板用），语义同 {@link #eval}。 */
    public Object evalExpr(String expr, Object result) {
        return eval(expr, result);
    }

    /**
     * 脚本预处理，兼容两类书源写法（不改变正常脚本的语义）：
     * <ol>
     *   <li>{@code @js:} 段以 {@code =} 开头（如繁简转换脚本
     *       {@code @js:=r.replace(...)}）：等号表示「脚本值即结果」，
     *       并非 JS 语法，剥掉一层，否则 Rhino 直接语法错误、整段失效。</li>
     *   <li>首行是未赋值的 {@code r.replace(...)} / {@code result.replace(...)}
     *       调用、后续行又对同一变量赋值（或末行是裸变量收尾）时：首行结果
     *       本会被丢弃（replace 不修改原字符串），按作者意图改写为赋值形式
     *       {@code r = r.replace(...)}。仅当首行是一条完整的 replace 调用链
     *       且后续确有同变量的赋值 / 裸变量收尾时才改写。</li>
     * </ol>
     */
    static String normalizeScript(String code) {
        String script = code.trim();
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
                boolean assignsLater = java.util.regex.Pattern.compile(
                        "(?m)^\\s*" + var + "\\s*=[^=]").matcher(rest).find();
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

    /** 把求值结果转为字符串：null/undefined → ""，Element → text()，其余 toString。 */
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

    // ------------------------------------------------------------------
    // 作用域与绑定
    // ------------------------------------------------------------------

    private void ensureScope(Context cx) {
        if (scope == null) {
            scope = cx.initStandardObjects();
            ScriptableObject.putProperty(scope, "java",
                    Context.javaToJS(new JavaBridge(ctx), scope));
        }
        if (!libLoaded) {
            libLoaded = true; // 先置位：jsLib 自身报错不反复重试
            String lib = ctx.source == null ? "" : ctx.source.jsLib;
            if (lib != null && !lib.trim().isEmpty()) {
                try {
                    cx.putThreadLocal("deadlineMs",
                            System.currentTimeMillis() + Math.max(200L, ctx.jsTimeoutMs));
                    cx.evaluateString(scope, lib, "jsLib", 1, null);
                } catch (Throwable ignored) {
                    // jsLib 报错不影响后续规则求值
                }
            }
        }
    }

    /** 每次求值前刷新易变绑定（result / baseUrl / book / source / chapter / key / page）。 */
    private void bindCommon(Context cx, Object result) {
        Object jsResult = toJs(cx, result);
        ScriptableObject.putProperty(scope, "result", jsResult);
        // 大量书源的 @js 脚本假定 r 就是当前结果（如繁简转换脚本
        // @js:=r.replace(...) / r=r.replace(...)），预绑定 r=result 别名
        ScriptableObject.putProperty(scope, "r", jsResult);
        ScriptableObject.putProperty(scope, "baseUrl", ctx.baseUrl == null ? "" : ctx.baseUrl);
        ScriptableObject.putProperty(scope, "key", ctx.key == null ? "" : ctx.key);
        ScriptableObject.putProperty(scope, "page", ctx.page);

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
        ScriptableObject.putProperty(scope, "book", book);

        NativeObject source = new NativeObject();
        if (ctx.source != null) {
            putStr(source, "bookSourceUrl", ctx.source.bookSourceUrl);
            putStr(source, "bookSourceName", ctx.source.bookSourceName);
            putStr(source, "bookSourceGroup", ctx.source.bookSourceGroup);
            // Legado 的 source.key 即书源唯一标识，与 bookSourceUrl 同值
            // （不少书源的 exploreUrl JS 用 var url = source.key 拼分类地址）
            putStr(source, "key", ctx.source.bookSourceUrl);
        }
        ScriptableObject.putProperty(scope, "source", source);

        NativeObject chapter = new NativeObject();
        putStr(chapter, "url", ctx.chapterUrl);
        putStr(chapter, "title", ctx.chapterTitle);
        chapter.put("index", chapter, ctx.chapterIndex);
        ScriptableObject.putProperty(scope, "chapter", chapter);
    }

    private static void putStr(NativeObject obj, String name, String value) {
        obj.put(name, obj, value == null ? "" : value);
    }

    // ------------------------------------------------------------------
    // Java <-> JS 值转换
    // ------------------------------------------------------------------

    /**
     * Java 值转 JS 值：Map/List 递归转 NativeObject/NativeArray（使
     * {@code result.xxx}、{@code result[0]} 可用）；jsoup Element/Elements
     * 与标量经 javaToJS 包装（JS 可直接调用其 Java 方法，如 result.text()）。
     */
    static Object toJs(Context cx, Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Map) {
            NativeObject obj = new NativeObject();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) value).entrySet()) {
                if (e.getKey() == null) {
                    continue;
                }
                Object v = toJs(cx, e.getValue());
                obj.put(String.valueOf(e.getKey()), obj, v == null ? Undefined.instance : v);
            }
            return obj;
        }
        if (value instanceof List) {
            List<?> list = (List<?>) value;
            Object[] items = new Object[list.size()];
            for (int i = 0; i < list.size(); i++) {
                Object v = toJs(cx, list.get(i));
                items[i] = v == null ? Undefined.instance : v;
            }
            return cx.newArray(SCOPE_HOLDER.get(), items);
        }
        if (value instanceof String || value instanceof Number || value instanceof Boolean) {
            return value;
        }
        // Element / Elements / 其他 Java 对象：包装为 NativeJavaObject
        return Context.javaToJS(value, SCOPE_HOLDER.get());
    }

    /**
     * 当前线程作用域的传递载体：toJs 需要一个 scope 建数组 / 包装对象，
     * 由 eval 在进入时设置。仅在同步块内使用。
     */
    private static final ThreadLocal<Scriptable> SCOPE_HOLDER = new ThreadLocal<>();

    /** JS 返回值转回 Java：NativeObject→Map、NativeArray→List、Wrapper 解包。 */
    static Object fromJs(Object value) {
        if (value == null || value instanceof Undefined) {
            return null;
        }
        if (value instanceof Wrapper) {
            return fromJs(((Wrapper) value).unwrap());
        }
        if (value instanceof NativeArray) {
            NativeArray arr = (NativeArray) value;
            List<Object> out = new ArrayList<>();
            long len = arr.getLength();
            for (long i = 0; i < len && i <= Integer.MAX_VALUE; i++) {
                Object item = arr.get((int) i, arr);
                if (item == Scriptable.NOT_FOUND) {
                    continue;
                }
                out.add(fromJs(item));
            }
            return out;
        }
        if (value instanceof NativeObject) {
            Map<String, Object> out = new LinkedHashMap<>();
            NativeObject obj = (NativeObject) value;
            for (Object id : obj.getIds()) {
                if (id instanceof String) {
                    out.put((String) id, fromJs(obj.get((String) id, obj)));
                }
            }
            return out;
        }
        if (value instanceof CharSequence) {
            return value.toString();
        }
        return value; // Number / Boolean / Element 等原样
    }

    // ------------------------------------------------------------------
    // Legado 的 java 工具对象
    // ------------------------------------------------------------------

    /**
     * 注入 JS 的 {@code java} 对象：Legado AnalyzeRule 的 java 工具高频子集。
     * 网络方法带上书源 header、同步阻塞（JS 本就运行在后台线程），
     * 失败一律返回空串 / 空响应，不抛异常进 JS 之外的世界。
     */
    public static final class JavaBridge {
        private static final int JS_HTTP_TIMEOUT_MS = 15_000;

        private final RuleContext ctx;

        JavaBridge(RuleContext ctx) {
            this.ctx = ctx;
        }

        private Map<String, String> sourceHeaders() {
            if (ctx.source == null) {
                return new LinkedHashMap<>();
            }
            return SourceEngine.parseHeader(ctx.source.header);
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
                    // headers 非法 JSON 时忽略
                }
            }
            return out;
        }

        /** GET 请求并返回响应体（Legado java.ajax）。 */
        public String ajax(String url) {
            if (url == null || url.isEmpty()) {
                return "";
            }
            try {
                Http.Response resp = Http.get(absUrl(url), sourceHeaders(), JS_HTTP_TIMEOUT_MS);
                return resp.body == null ? "" : resp.body;
            } catch (Exception e) {
                return "";
            }
        }

        /** 发起请求并返回响应对象（Legado java.connect，有 body()/header()/code())。 */
        public JsResponse connect(String url) {
            if (url == null || url.isEmpty()) {
                return new JsResponse(null);
            }
            try {
                Http.Response resp = Http.get(absUrl(url), sourceHeaders(), JS_HTTP_TIMEOUT_MS);
                return new JsResponse(resp);
            } catch (Exception e) {
                return new JsResponse(null);
            }
        }

        /**
         * GET 请求（headers 为 JSON 字符串，可为 null）。
         * 注意：单参数的 {@code java.get(x)} 在 Legado 里是读变量（见下方 get(String)），
         * 简单 GET 请用 ajax(url)，带头 GET 用本方法。
         */
        public String get(String url, String headersJson) {
            if (url == null || url.isEmpty()) {
                return "";
            }
            try {
                Http.Response resp = Http.get(absUrl(url), mergeHeaders(headersJson),
                        JS_HTTP_TIMEOUT_MS);
                return resp.body == null ? "" : resp.body;
            } catch (Exception e) {
                return "";
            }
        }

        public String post(String url, String body) {
            return post(url, body, null);
        }

        /** POST 请求（可带 JSON 字符串形式的 headers）。 */
        public String post(String url, String body, String headersJson) {
            if (url == null || url.isEmpty()) {
                return "";
            }
            try {
                Http.Response resp = Http.request(absUrl(url), "POST",
                        mergeHeaders(headersJson), body, null, JS_HTTP_TIMEOUT_MS);
                return resp.body == null ? "" : resp.body;
            } catch (Exception e) {
                return "";
            }
        }

        private String absUrl(String url) {
            if (url.startsWith("http://") || url.startsWith("https://")) {
                return url;
            }
            String resolved = SourceEngine.resolve(ctx.baseUrl, url);
            return resolved.isEmpty() ? url : resolved;
        }

        // ---- 编码 / 摘要 ----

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
                    sb.append(String.format("%02x", b & 0xff));
                }
                String hex = sb.toString();
                return len == 16 ? hex.substring(8, 24) : hex;
            } catch (Exception e) {
                return "";
            }
        }

        /** JS encodeURI 语义：不编码 URI 保留字符。 */
        public String encodeURI(String s) {
            return encode(s, ";/?:@&=+$,-_.!~*'()#");
        }

        /** JS encodeURIComponent 语义：只放行未保留字符。 */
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
                sb.append(String.format("%02x", b & 0xff));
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

        // ---- 变量与日志 ----

        /** 读变量（java.get）：与 @put/@get 共用 RuleContext 变量表。 */
        public Object get(String key) {
            if (key == null) {
                return null;
            }
            return ctx.vars.get(key);
        }

        /** 写变量（java.put）：值在存入前转回 Java 形态。 */
        public void put(String key, Object value) {
            if (key == null) {
                return;
            }
            ctx.vars.put(key, fromJs(value));
        }

        /** JS 日志（java.log）：输出到 stdout（Android 上进 logcat）。 */
        public String log(Object msg) {
            System.out.println("[TaotaoJS] " + String.valueOf(msg));
            return "";
        }

        /** 供少数书源用到的 encodeURI 变体别名。 */
        public String encodeUrl(String s) throws UnsupportedEncodingException {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8").replace("+", "%20");
        }
    }

    /** java.connect 的返回对象：body() / header(name) / code() / url()。 */
    public static final class JsResponse {
        private final Http.Response resp;

        JsResponse(Http.Response resp) {
            this.resp = resp;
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

        /** 取响应头（大小写不敏感），无则返回空串。 */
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
