package com.taotao.reading.source;

import android.webkit.WebSettings;
import android.widget.Toast;

import com.taotao.reading.util.ChineseConvert;
import com.taotao.reading.util.App;
import com.taotao.reading.util.AppContext;
import com.taotao.reading.util.Http;
import com.taotao.reading.util.Json;
import com.taotao.reading.util.ReplaceRules;
import com.taotao.reading.util.SourceCookies;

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
 *
 * <p>沙箱：书源是用户从网络导入的第三方不可信规则，等同外来代码。
 * Context 装有 {@link #SANDBOX_SHUTTER} 白名单 ClassShutter：脚本只能触达
 * jsoup 解析对象、本类的 java 桥对象与极少数安全 JDK 类；Runtime/ProcessBuilder/
 * File/反射/ClassLoader/Android API 等一律不可见，杜绝经 Packages 或
 * getClass().forName(...) 逃逸到任意 Java 代码执行。JavaBridge 的网络调用
 * 超时受本次求值剩余 deadline 约束，阻塞型 Java 调用也不能绕过 JS 超时。</p>
 */
public final class JsEngine {

    /** JS 超时时由指令观察者抛出的错误（内部使用）。 */
    static final class JsTimeoutError extends Error {
        private static final long serialVersionUID = 1L;

        JsTimeoutError() {
            super("JS 执行超时");
        }
    }

    /**
     * 沙箱白名单：只有这些类对书源脚本可见，其余（默认拒绝）包括
     * java.lang.Runtime/ProcessBuilder/System/Class/ClassLoader/Thread、
     * java.io/java.nio.file（文件系统）、java.lang.reflect、javax.script、
     * android.* 与 org.mozilla.*（Rhino 内部，防二次逃逸）。
     * jsoup 整包放行：它是纯解析库，脚本对 result 调用 select/text 等方法
     * 需要其类型可见（其 connect 的网络能力与已授予的 java.ajax 等价）。
     */
    private static final ClassShutter SANDBOX_SHUTTER = new ClassShutter() {
        @Override
        public boolean visibleToScripts(String fullClassName) {
            if (fullClassName.startsWith("org.jsoup.")) {
                return true;
            }
            if (fullClassName.startsWith("com.taotao.reading.source.JsEngine")) {
                return true; // JavaBridge / JsResponse 等桥对象
            }
            switch (fullClassName) {
                // JS 互操作中常见的安全 JDK 类型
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

    /** 带超时观察的 ContextFactory（全局单例）。 */
    private static final ContextFactory FACTORY = new ContextFactory() {
        @Override
        protected Context makeContext() {
            Context cx = super.makeContext();
            // Android/ART 无法加载运行时生成的 JVM 字节码，必须解释执行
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
    /** 本次求值的子作用域（v2.3.11）：每次 eval 新建、以共享 scope 为原型。
     *  顶层 const/let/var 声明落子作用域、求值结束即弃，避免同上下文多次
     *  求值互相污染——MangaDex 的 name/intro 脚本每条都声明 const list /
     *  const originalLang，此前第二条起恒报 redeclaration of const、
     *  name 为空被整批过滤，搜索只剩第 1 条。 */
    private Scriptable activeScope;
    private boolean libLoaded;

    private Scriptable targetScope() {
        return activeScope != null ? activeScope : scope;
    }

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
            Object prevResult = CURRENT_RESULT.get();
            CURRENT_RESULT.set(result);
            Scriptable prevScope = SCOPE_HOLDER.get();
            // v2.3.19 审查 H2：嵌套求值（java.getString 内含 @js）保存并
            // 恢复外层 deadline/activeScope，嵌套 deadline 取两者较小者，
            // 防脚本循环嵌套无限续命、嵌套返回后外层作用域丢失。
            Scriptable prevActiveScope = activeScope;
            Object prevDeadline = cx.getThreadLocal("deadlineMs");
            try {
                ensureScope(cx);
                Scriptable evalScope = cx.newObject(scope);
                evalScope.setPrototype(scope);
                evalScope.setParentScope(null);
                activeScope = evalScope;
                SCOPE_HOLDER.set(evalScope);
                bindCommon(cx, result);
                long deadline = evalDeadlineMs();
                if (prevDeadline instanceof Long) {
                    deadline = Math.min(deadline, (Long) prevDeadline);
                }
                cx.putThreadLocal("deadlineMs", deadline);
                Object raw = cx.evaluateString(evalScope, script, "rule", 1, null);
                return fromJs(raw);
            } catch (Throwable t) {
                // JS 报错 / 超时：隔离处理，返回 null（调用方按空结果走）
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

    /** 求值一个 JS 表达式（{{...}} 内嵌表达式与 URL 模板用），语义同 {@link #eval}。 */
    public Object evalExpr(String expr, Object result) {
        return eval(expr, result);
    }

    /**
     * 把 {@code @js:} 净化替换的求值能力接线到 {@link ReplaceRules}（Legado 语义：
     * 脚本内 {@code result} 绑定为当前匹配串，脚本返回值作替换文本）。
     * 每次求值用独立 RuleContext，与书源规则求值隔离；失败返回 null，
     * ReplaceRules 据此保留原匹配。重复调用无副作用（已接线则跳过）。
     */
    public static void installIntoReplaceRules() {
        if (ReplaceRules.jsEvaluator == null) {
            ReplaceRules.jsEvaluator = (js, matched) -> {
                Object r = new RuleContext(null).js().eval(js, matched);
                return r == null ? null : String.valueOf(r);
            };
        }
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

    /**
     * 可选链 {@code ?.} 归一化（v2.3.11）：本引擎的 Rhino 1.7.15 不支持
     * {@code ?.} 语法（解析期 syntax error，整段脚本恒失败——MangaDex
     * name 脚本的 {@code entry?.[lang]} 即此形态，全包共 3 源 6 处）。
     * 把安全形态 {@code EXPR?.seg.chain} 改写为
     * {@code (EXPR==null?undefined:EXPR.seg.chain)}：EXPR 仅限标识符/
     * 成员链/方括号下标/无嵌套调用的括号表达式（求值无副作用、可重读），
     * 字符串与注释内的 {@code ?.} 不动，{@code ?.(} 可选调用与含函数
     * 调用的左值不改（保持原样、维持既有失败行为，不引入新语义）。
     * 多重可选链逐趟改写至稳定（上限 8 趟）。
     */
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
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    /** 跳过字符串字面量，返回结束下标（不含）。模板串按不透明处理。 */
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

    /**
     * 尝试改写 out 末尾操作数 + code[pos] 处的 {@code ?.}：
     * 成功返回 {操作数原文, 替换文本, 新的 code 下标}，失败返回 null。
     */
    private static String[] tryRewriteAt(String code, int pos, StringBuilder out) {
        // ---- 左操作数：从 out 末尾向前收（操作数须紧贴 ?.，带空格形态不改） ----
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
                // 括号内再含 '(' 视为函数调用结果，不重读
                if (out.substring(open + 1, start - 1).contains("(")) return null;
                start = open;
                // 括号表达式前若紧贴标识符/点，是调用/成员的一部分，继续向前收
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
        if (!operand.matches("[A-Za-z_$\\(][\\w$\\.\\[\\]\\(\\)\\?: '\"\\-]*")) return null;
        // ---- 右侧：首段 + 后续链 ----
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

    /** 从 close 下标向前找配对的 open（计深度，字符串内不计）。 */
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

    /** 从 open 下标向后找配对的 close（计深度，跳过字符串字面量）。 */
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

    /**
     * 本次求值的 deadline：单次超时与操作级累计预算（{@link RuleContext#jsBudgetEndMs}）
     * 取更早者。
     *
     * <p>v2.0.1：累计预算已耗尽时直接返回已过去的预算终点，观察者在首个
     * 指令检查点即掐断。原先给 now+200ms 宽限，后续每次求值都重新领一份
     * 200ms，几百次字段求值能把总时长再拖出几十秒，累计预算形同虚设。
     * （宽限只对「预算未设」的单次求值有意义，那条路走 single 不受影响。）</p>
     */
    private long evalDeadlineMs() {
        long single = System.currentTimeMillis() + Math.max(200L, ctx.jsTimeoutMs);
        if (ctx.jsBudgetEndMs > 0L) {
            return Math.min(single, ctx.jsBudgetEndMs);
        }
        return single;
    }

    private void ensureScope(Context cx) {
        if (scope == null) {
            scope = cx.initStandardObjects();
            ScriptableObject.putProperty(scope, "java",
                    Context.javaToJS(new JavaBridge(ctx), scope));
            ScriptableObject.putProperty(scope, "cookie",
                    Context.javaToJS(new CookieBridge(ctx), scope));
            // v2.3.11（MangaDex 收尾）：JSON.parse 容忍已解析对象。页面级
            // @js 规则（MangaDex chapterList / nextTocUrl / content）写
            // JSON.parse(src)，但本引擎给页面级规则绑定的 src 是
            // prepareRoot 已解析的 Map——Rhino 的 JSON.parse 对普通对象
            // 求默认字符串值失败（Cannot find default value for object），
            // 整段脚本恒空。包装一层：入参是对象时原样返回（脚本要的
            // 本就是解析结果），字符串仍走原生 parse，语义不变。
            try {
                cx.evaluateString(scope,
                        "(function(){ var _p = JSON.parse;"
                                + " JSON.parse = function(t){"
                                + " if (t !== null && typeof t === 'object') return t;"
                                + " return _p(t); }; })();",
                        "jsonParsePatch", 1, null);
            } catch (Throwable ignored) {
                // 包装失败不影响原生 JSON 行为
            }
        }
        if (!libLoaded) {
            libLoaded = true; // 先置位：jsLib 自身报错不反复重试
            String lib = ctx.source == null ? "" : ctx.source.jsLib;
            if (lib != null && !lib.trim().isEmpty()) {
                try {
                    cx.putThreadLocal("deadlineMs", evalDeadlineMs());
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
        if (result instanceof org.jsoup.nodes.Document) {
            jsResult = wrapDocumentResult(cx, (org.jsoup.nodes.Document) result, jsResult);
        }
        ScriptableObject.putProperty(targetScope(), "result", jsResult);
        // 大量书源的 @js 脚本假定 r 就是当前结果（如繁简转换脚本
        // @js:=r.replace(...) / r=r.replace(...)），预绑定 r=result 别名
        ScriptableObject.putProperty(targetScope(), "r", jsResult);
        // v2.3.11：Legado 的 @js 里 src 同样绑定当前条目（MangaDex
        // ruleSearch 的 name/intro 脚本以 JSON.parse(JSON.stringify(src))
        // 取条目字段）——此前未绑定，脚本恒 ReferenceError 被吞成空，
        // 搜索结果因 name 为空被整批过滤。
        ScriptableObject.putProperty(targetScope(), "src", jsResult);
        ScriptableObject.putProperty(targetScope(), "baseUrl", ctx.baseUrl == null ? "" : ctx.baseUrl);
        ScriptableObject.putProperty(targetScope(), "key", ctx.key == null ? "" : ctx.key);
        ScriptableObject.putProperty(targetScope(), "page", ctx.page);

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
            // Legado 的 source.key 即书源唯一标识，与 bookSourceUrl 同值
            // （不少书源的 exploreUrl JS 用 var url = source.key 拼分类地址）
            putStr(source, "key", ctx.source.bookSourceUrl);
            source.put("getKey", source, jsFunction((thisObj, args) ->
                    ctx.source.bookSourceUrl == null ? "" : ctx.source.bookSourceUrl));
            source.put("getVariable", source, jsFunction((thisObj, args) -> {
                String name = argString(args, 0);
                Object local = ctx.vars.get(name);
                return local != null ? local : SourceRuleState.getSourceVariable(ctx.source, name);
            }));
            source.put("setVariable", source, jsFunction((thisObj, args) -> {
                String name = argString(args, 0);
                Object value = args.length > 1 ? Context.javaToJS(args[1], targetScope()) : null;
                SourceRuleState.setSourceVariable(ctx.source, name, fromJs(value));
                return null;
            }));
            source.put("getLoginHeader", source, jsFunction((thisObj, args) ->
                    SourceCookies.headerFor(ctx.source.bookSourceUrl)));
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
                    // 非法登录头不抛出到书源 JS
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

    /** Legado cookie 辅助对象：按当前书源隔离读写 Cookie。 */
    public static final class CookieBridge {
        private final RuleContext ctx;

        CookieBridge(RuleContext ctx) {
            this.ctx = ctx;
        }

        private String sourceKey() {
            return ctx == null || ctx.source == null ? "" : ctx.source.bookSourceUrl;
        }

        public String getCookie(String url) {
            return SourceCookies.headerFor(sourceKey());
        }

        public void replaceCookie(String url, String value) {
            SourceCookies.absorbCookieHeader(sourceKey(), value);
        }

        public void removeCookie(String url) {
            SourceCookies.clear(sourceKey());
        }
    }

    /**
     * 整页 Document 的 result 双语义包装（v2.2.4 诊断修复）。
     *
     * <p>整页 JS 规则对 result 有两种互斥预期，真实书源都在用：
     * 字符串语义（Legado 系：{@code result.match(/data-mid=.../)} 取 ID、
     * {@code result.match(/eval.../)} 解包图片表——吉站漫画 tocUrl、
     * dm5 系漫画正文）与 jsoup 语义（{@code result.select('.name').text()}
     * ——本书源引擎既有约定，见 SourceEngineTest）。此前只给后者：
     * result 是 Document 的 Java 包装，没有 match → 前者 JS 异常被吞、
     * tocUrl/正文静默为空。
     *
     * <p>包装法：以页面 HTML 建 JS String 对象（match/replace/split/
     * indexOf 等 String 原型方法天然可用），再把常用 jsoup 查询方法
     * 作为自有属性委托回 Document（select/selectFirst/getElementsByTag/
     * getElementsByClass/getElementById/text/html/outerHtml/attr/body）。
     * 逐项 Element 的 result 不在此列（字段级脚本走 Java 对象原路）。
     * 包装失败时退回原 Document 包装，不让绑定本身成为新故障点。
     */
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

    // ------------------------------------------------------------------
    // Java <-> JS 值转换
    // ------------------------------------------------------------------

    /**
     * Java 值转 JS 值：Map/List 递归转 NativeObject/NativeArray（使
     * {@code result.xxx}、{@code result[0]} 可用）；jsoup Element/Elements
     * 与标量经 javaToJS 包装（JS 可直接调用其 Java 方法，如 result.text()）。
     */
    /** Java↔JS 转换的递归深度上限：JS 可构造自引用对象（a.self=a），无上限会深递归。 */
    private static final int MAX_CONVERT_DEPTH = 32;

    static Object toJs(Context cx, Object value) {
        return toJs(cx, value, 0);
    }

    private static Object toJs(Context cx, Object value, int depth) {
        if (value == null || depth > MAX_CONVERT_DEPTH) {
            return null;
        }
        if (value instanceof Map) {
            NativeObject obj = new NativeObject();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) value).entrySet()) {
                if (e.getKey() == null) {
                    continue;
                }
                Object v = toJs(cx, e.getValue(), depth + 1);
                obj.put(String.valueOf(e.getKey()), obj, v == null ? Undefined.instance : v);
            }
            return obj;
        }
        if (value instanceof List) {
            List<?> list = (List<?>) value;
            Object[] items = new Object[list.size()];
            for (int i = 0; i < list.size(); i++) {
                Object v = toJs(cx, list.get(i), depth + 1);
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

    /**
     * 本次求值的原始 result（Java 形态，未做 JS 包装）：供 {@link JavaBridge}
     * 的 getElements / getString 等「对当前 result 再按规则求值」的 Legado
     * 桥方法取基底。JS 里对变量 {@code result} 的赋值不影响它（与 Legado
     * AnalyzeRule 的 content 语义一致）；脚本可经 java.setContent 显式替换。
     */
    private static final ThreadLocal<Object> CURRENT_RESULT = new ThreadLocal<>();

    /** JS 返回值转回 Java：NativeObject→Map、NativeArray→List、Wrapper 解包。 */
    static Object fromJs(Object value) {
        return fromJs(value, 0, new int[]{MAX_FROM_JS_ELEMENTS});
    }

    /**
     * v2.0.1：物化元素总数上限——原先只有深度上限（32），一个宽而浅的巨型
     * 数组/对象（如脚本返回百万元素数组）能把内存吃满；超限后截断剩余元素。
     */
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
                    break; // 总量超限：截断，后续元素不再物化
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

        /**
         * 本次网络调用的超时：取「JS 求值剩余 deadline」与单次上限的较小者。
         * 指令观察者只能在 JS 指令间触发，挡不住阻塞在 Java 网络调用里的脚本
         * （循环 java.ajax 每次 15 秒可无限叠加）；让 Http 超时随 deadline 收缩，
         * 到期后调用快速失败，脚本回到 JS 层即被观察者掐断。
         *
         * @return 超时毫秒；-1 表示 deadline 已过，调用方应直接放弃本次请求
         */
        private int httpTimeoutMs() {
            Context cx = Context.getCurrentContext();
            if (cx != null) {
                Object deadline = cx.getThreadLocal("deadlineMs");
                if (deadline instanceof Long) {
                    long remain = (Long) deadline - System.currentTimeMillis();
                    if (remain <= 0) {
                        return -1;
                    }
                    return (int) Math.min(JS_HTTP_TIMEOUT_MS, Math.max(300L, remain));
                }
            }
            return JS_HTTP_TIMEOUT_MS;
        }

        private Map<String, String> sourceHeaders() {
            if (ctx.source == null) {
                return new LinkedHashMap<>();
            }
            return SourceEngine.parseHeader(ctx.source.header);
        }

        /** v1.1.2：JS 发起的请求同样归属当前书源（带 Cookie、吸收 Set-Cookie）。 */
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
                    // headers 非法 JSON 时忽略
                }
            }
            return out;
        }

        /**
         * 发请求并返回响应体（Legado java.ajax）。
         *
         * <p>v2.2.4 诊断修复：Legado 的 ajax 支持 URL 选项后缀
         * {@code url,{"method":"POST","body":"...","headers":{...},"charset":"..."}}
         * （书源常用 {@code java.ajax(api + ',' + JSON.stringify(opts))} 调
         * JSON 接口）。此前实现把整串当普通 URL 发 GET，POST 接口永远拿不到
         * 数据（酷酷追漫正文实测中招）。现与 fetchPage 同口径先经
         * {@link CharsetDecider#parseUrlOptions} 拆选项再分发。
         */
        public String ajax(String url) {
            if (url == null || url.isEmpty()) {
                return "";
            }
            int timeout = httpTimeoutMs();
            if (timeout < 0) {
                return "";
            }
            try {
                CharsetDecider.UrlOptions opt =
                        CharsetDecider.parseUrlOptions(absUrl(url));
                Map<String, String> headers = sourceHeaders();
                headers.putAll(opt.headers);
                Http.Response resp;
                if (opt.body != null
                        || (opt.method != null && !"GET".equalsIgnoreCase(opt.method))) {
                    resp = Http.request(opt.url,
                            opt.method == null ? "POST" : opt.method,
                            headers, opt.body, opt.charset, timeout, cookieKey());
                } else {
                    resp = Http.get(opt.url, headers, timeout, opt.charset, cookieKey());
                }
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
            int timeout = httpTimeoutMs();
            if (timeout < 0) {
                return new JsResponse(null);
            }
            try {
                Http.Response resp = Http.get(absUrl(url), sourceHeaders(), timeout, null, cookieKey());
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
            int timeout = httpTimeoutMs();
            if (timeout < 0) {
                return "";
            }
            try {
                Http.Response resp = Http.get(absUrl(url), mergeHeaders(headersJson), timeout, null, cookieKey());
                return resp.body == null ? "" : resp.body;
            } catch (Exception e) {
                return "";
            }
        }

        /** Legado java.toURL：相对地址按当前 baseUrl 补全。 */
        public String toURL(String url) {
            return url == null ? "" : absUrl(url);
        }

        public String post(String url, String body) {
            return post(url, body, null);
        }

        /** POST 请求（可带 JSON 字符串形式的 headers）。 */
        public String post(String url, String body, String headersJson) {
            if (url == null || url.isEmpty()) {
                return "";
            }
            int timeout = httpTimeoutMs();
            if (timeout < 0) {
                return "";
            }
            try {
                Http.Response resp = Http.request(absUrl(url), "POST",
                        mergeHeaders(headersJson), body, null, timeout, cookieKey());
                return resp.body == null ? "" : resp.body;
            } catch (Exception e) {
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

        /** Legado java.base64DecodeToByteArray：供脚本处理二进制响应。 */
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

        /** Legado java.toast：短提示。JVM 自测无 Android 上下文时退化为日志。 */
        public void toast(Object msg) {
            showToast(String.valueOf(msg), false);
        }

        /** Legado java.longToast：长提示。 */
        public void longToast(Object msg) {
            showToast(String.valueOf(msg), true);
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

        // ----------------------------------------------------------
        // v2.3.15（A4）：Legado java.webView 家族——规则主动用 WebView
        // 取源/取最终 URL。此前完全缺失：规则调到即 NoSuchMethod 静默
        // 失败（开心漫画正文等源因此被迫走整页 webView 选项绕行）。
        // 实现走 WebViewFetcher.runInWebView；一切失败回空串（Legado
        // 桥语义），Cookie 经 sourceKey 与主通道互通（A5）。
        // ----------------------------------------------------------

        /**
         * Legado java.webView(html, url, js)：以 url 为 base 在 WebView
         * 里渲染 html（html 可为 null 表示直接加载 url），渲染稳定后
         * 执行 js 并返回其结果（js 为空时返回渲染后源码）。
         */
        public String webView(String html, String url, String js) {
            return runWebViewBridge(html, url, js, null, WebViewFetcher.WV_MODE_JS);
        }

        /** 双参形态（部分源把 html 省略、直接传 url 与 js）。 */
        public String webView(String url, String js) {
            return runWebViewBridge(null, url, js, null, WebViewFetcher.WV_MODE_JS);
        }

        /**
         * Legado java.webViewGetSource(url[, js[, sourceRegex]])：WebView
         * 加载 url（可选先执行 js），返回渲染后源码；给了 sourceRegex
         * 且页面请求中有 URL 命中时返回该资源 URL。
         */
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

        /**
         * Legado java.webViewGetOverrideUrl(url, js, overrideUrlRegex)：
         * WebView 加载 url（可选先执行 js 触发跳转/请求），返回首个
         * 命中正则的请求 URL（含重定向与子资源请求），未命中回空串。
         */
        public String webViewGetOverrideUrl(String url, String js, String overrideUrlRegex) {
            return runWebViewBridge(null, url, js, overrideUrlRegex,
                    WebViewFetcher.WV_MODE_CAPTURE);
        }

        public String webViewGetOverrideUrl(String url, String overrideUrlRegex) {
            return runWebViewBridge(null, url, null, overrideUrlRegex,
                    WebViewFetcher.WV_MODE_CAPTURE);
        }

        /**
         * 桥的统一入口：超时取 JS 预算口径（下限 5s，避免桥调用被
         * 1~2s 的残余预算掐死）；任何异常收敛为空串——规则侧对桥
         * 失败的预期就是空结果，绝不能让桥异常打断整环求值。
         */
        private String runWebViewBridge(String html, String url, String js,
                                        String regex, int mode) {
            boolean hasHtml = html != null && !html.isEmpty();
            if (!hasHtml && (url == null || url.isEmpty())) {
                return "";
            }
            int timeout = httpTimeoutMs();
            if (timeout < 0) {
                return "";
            }
            int wait = Math.max(timeout, 5000);
            try {
                String target = hasHtml ? url : absUrl(url);
                WebViewFetcher.JsOutcome o = WebViewFetcher.runInWebView(
                        html, target, sourceHeaders(), js, regex, mode, wait, cookieKey());
                return o == null || o.value == null ? "" : o.value;
            } catch (Throwable t) {
                // JVM 桩环境（离线 harness）无真实 WebView：桥回空串，
                // 非 WebView 路径不受影响（欠账：真实渲染只能真机验）
                log("webView 桥调用失败（回空串）: " + t);
                return "";
            }
        }

        /** Legado java.getWebViewUA：优先系统 WebView 默认 UA。 */
        public String getWebViewUA() {
            android.content.Context app = AppContext.get();
            if (app != null) {
                try {
                    return WebSettings.getDefaultUserAgent(app);
                } catch (Throwable ignored) {
                    // JVM 桩或系统 WebView 未就绪时用应用默认 UA
                }
            }
            return Http.DEFAULT_UA;
        }

        /**
         * Legado java.cacheFile：抓取文本到应用缓存并返回本地路径。
         * 网络失败返回空串；文件名用 URL 的 MD5，避免路径注入。
         */
        public String cacheFile(String url) {
            String body = ajax(url);
            android.content.Context app = AppContext.get();
            if (body.isEmpty() || app == null) return "";
            try {
                File dir = new File(app.getCacheDir(), "js_files");
                if (!dir.isDirectory() && !dir.mkdirs()) return "";
                File out = new File(dir, md5Encode(absUrl(url)) + ".cache");
                FileOutputStream fos = new FileOutputStream(out);
                try {
                    fos.write(body.getBytes(StandardCharsets.UTF_8));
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

        /** Legado createSymmetricCrypto：仅开放 AES 解密，不暴露 Cipher 类本身。 */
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

        /** 供少数书源用到的 encodeURI 变体别名。 */
        public String encodeUrl(String s) throws UnsupportedEncodingException {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8").replace("+", "%20");
        }

        // ---- 规则再求值与繁简转换（v2.3.1 新增，Legado AnalyzeRule 桥） ----

        /**
         * 对当前 result 按规则取元素列表（Legado java.getElements）。
         *
         * <p>此前未实现：调用抛 NoSuchMethod 被 JS 求值层吞成 null，
         * 用它的源（包子漫画正文、笔趣阁121 目录等）静默全灭。
         * 返回 JS 数组（元素为 jsoup Element 包装，可继续 .select/.attr），
         * 并补挂 Java List 风格的 size()/get(i)/toArray()，兼容书源里
         * {@code lis.length}、{@code Array.from(n)}、{@code imgs.size()}
         * 三种真实调用形态。</p>
         */
        public Object getElements(String rule) {
            Object base = CURRENT_RESULT.get();
            if (base == null || rule == null || rule.trim().isEmpty()) {
                return toJsList(new ArrayList<>());
            }
            return toJsList(AnalyzeRule.getElements(ctx, base, stripRuleAtPrefix(rule)));
        }

        /** 对当前 result 按规则取首个元素（Legado java.getElement），无结果返回 null。 */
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

        /** 对当前 result 按规则取字符串（Legado java.getString）。 */
        public String getString(String rule) {
            return getString(rule, false);
        }

        /**
         * 对当前 result 按规则取字符串；isUrl=true 时结果按 baseUrl 补全为
         * 绝对地址（Legado 同名重载，晋江文学等源在用）。
         */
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

        /** 对当前 result 按规则取字符串列表（Legado java.getStringList），返回形态同 getElements。 */
        public Object getStringList(String rule) {
            Object base = CURRENT_RESULT.get();
            if (base == null || rule == null || rule.trim().isEmpty()) {
                return toJsList(new ArrayList<>());
            }
            String r = stripRuleAtPrefix(rule);
            // Legado 语义：JSONPath 终点命中一个数组时（如快看漫画
            // java.getStringList("$.data.images")，无 [*] 通配），列表应
            // 展开为逐元素字符串；本引擎 getStrings 对数组节点只取首个
            // 标量，故先经 getElements 识别「单节点且为 List」再展开。
            // 其余形态（HTML 规则、通配路径）仍走 getStrings 原管线。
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

        /** getStringList 展开数组元素用的标量字符串化（Map/元素对象不产出文本）。 */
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

        /**
         * Legado 的 getXxx 规则参数常见 {@code @@} 开头（如
         * {@code java.getString('@@class.x@text')})：首个 @ 是转义标记，
         * 剥掉一个后再交给规则引擎，避免被当成空链步。
         */
        private static String stripRuleAtPrefix(String rule) {
            String r = rule.trim();
            return r.startsWith("@@") ? r.substring(1) : r;
        }

        /** 把 Java 列表转成带 List 风格方法的 JS 数组（不在 JS 上下文中时原样返回）。 */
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
                // 补挂失败不影响数组本身可用
            }
            return arr;
        }

        /**
         * 替换当前 result（Legado java.setContent）：后续 getElements /
         * getString 以新内容为基底。字符串按原文保存，规则求值时由
         * AnalyzeRule 按 HTML 解析。
         */
        public void setContent(Object content) {
            CURRENT_RESULT.set(content);
        }

        /** setContent 重载：第二个参数为新基底的 baseUrl（Legado 同名形态）。 */
        public void setContent(Object content, String baseUrl) {
            CURRENT_RESULT.set(content);
            if (baseUrl != null && !baseUrl.isEmpty()) {
                ctx.baseUrl = baseUrl;
            }
        }

        /**
         * 繁体 → 简体（Legado java.t2s）。入参语义对齐 Legado：字符串
         * 直接转换；result 为整页 Document/Element 时先取 outerHtml 再
         * 转换（包子漫画 chapterList 的 {@code <js>java.t2s(result)</js>}
         * 前缀正是此形态，返回值随后由后缀选择器对 HTML 字符串再求值）。
         * 转换表覆盖范围见 {@link ChineseConvert} 类注释（逐字映射、
         * 常用字覆盖，非 OpenCC 全量词组转换）。
         */
        public String t2s(Object input) {
            return ChineseConvert.t2s(convertInputText(input));
        }

        /** 简体 → 繁体（Legado java.s2t），入参语义同 {@link #t2s(Object)}。 */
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
                // JS String 包装（整页 Document 的双语义包装）/ Java 对象
                // 包装等：取其字符串值（Document 包装的字符串值即页面 HTML）
                return Context.toString(input);
            } catch (Throwable t) {
                return String.valueOf(input);
            }
        }
    }

    /** AES 解密桥：支持书源常用的 CBC/PKCS5(7) 和 CTR/NoPadding。 */
    public static final class CryptoBridge {
        private final String transformation;
        private final byte[] key;
        private final byte[] iv;

        CryptoBridge(String transformation, String key, String iv) {
            String t = transformation == null ? "" : transformation.trim();
            t = t.replaceAll("(?i)pkcs7padding", "PKCS5Padding");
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
