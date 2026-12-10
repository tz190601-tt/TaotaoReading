package com.taotao.reading.source;

import java.util.HashMap;
import java.util.Map;

public final class RuleContext {

    public final BookSource source;

    public String baseUrl = "";

    public String key = "";

    public int page = 1;

    public String bookName = "";
    public String bookAuthor = "";
    public String bookUrl = "";
    public String tocUrl = "";
    public String bookKind = "";
    public String bookIntro = "";
    public String bookCover = "";
    public String lastChapter = "";

    public String chapterUrl = "";
    public String chapterTitle = "";
    public int chapterIndex = 0;

    public long jsTimeoutMs = 10_000L;

    public long jsBudgetEndMs = 0L;

    public final Map<String, Object> vars = new HashMap<>();

    private long regexDeadlineNanos = 0L;

    public synchronized long regexDeadlineNanos() {
        if (regexDeadlineNanos == 0L) {
            regexDeadlineNanos = com.taotao.reading.util.RegexGuard.deadlineAfter(12_000L);
        }
        return regexDeadlineNanos;
    }

    public void extendJsBudgetBy(long elapsedMs) {
        if (jsBudgetEndMs > 0L && elapsedMs > 0L) {
            jsBudgetEndMs += elapsedMs;
        }
    }

    public int bridgeNetworkCalls;

    public int bridgeWebViewCalls;

    public volatile String lastBridgeError = "";

    public void noteBridgeError(String kind) {
        lastBridgeError = kind == null ? "" : kind;
    }

    private JsEngine jsEngine;

    public RuleContext(BookSource source) {
        this.source = source;
    }

    public synchronized JsEngine js() {
        if (jsEngine == null) {
            jsEngine = new JsEngine(this);
        }
        return jsEngine;
    }

    public boolean hasJs() {
        return jsEngine != null;
    }
}
