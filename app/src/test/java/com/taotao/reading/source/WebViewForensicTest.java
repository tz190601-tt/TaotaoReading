package com.taotao.reading.source;

import com.taotao.reading.util.Http;

/**
 * WebView 兜底加强回归（v2.2.9）：
 *
 * <p>v2.2.8 真机仍空且取证是盲的：兜底失败抛原异常，截图分不清
 * 「没触发/超时/拿到空页」。本测试守：①轮询收尾决策
 * {@code WebViewFetcher.pollDecision}（标记即停、稳定+最短等待才停、
 * 最长等待强制停）；②章节容器标记判定 {@code containsTocMarker}；
 * ③WebView 结局取证段 {@code SourceEngine.summarizeWebViewOutcome}
 * （未触发/失败类别/成功三态）；④「目录为空」全文拼装
 * {@code buildEmptyTocMessage} 在真机同构输入（长 tocUrl 带选项
 * JSON、75KB 级响应、WV 段在尾）下总长 ≤390——不被 FriendlyError
 * 的 400 字透传上限整句吞掉，且 WV 段不被截掉。</p>
 */
public final class WebViewForensicTest {

    private static int failures = 0;

    private WebViewForensicTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    public static void main(String[] args) {
        // ---------- 1) 轮询决策 ----------
        check("有标记立即停", WebViewFetcher.pollDecision(true, 0, 300)
                == WebViewFetcher.POLL_STOP);
        check("刚开始长度未稳继续等", WebViewFetcher.pollDecision(false, 0, 300)
                == WebViewFetcher.POLL_CONTINUE);
        check("稳定但未满最短等待继续等", WebViewFetcher.pollDecision(false, 5, 1000)
                == WebViewFetcher.POLL_CONTINUE);
        check("稳定且满最短等待停", WebViewFetcher.pollDecision(false, 2, 2000)
                == WebViewFetcher.POLL_STOP);
        check("满最长等待强制停", WebViewFetcher.pollDecision(false, 0, 15000)
                == WebViewFetcher.POLL_STOP);
        check("未稳未到最长等待继续等", WebViewFetcher.pollDecision(false, 1, 5000)
                == WebViewFetcher.POLL_CONTINUE);

        // ---------- 2) 章节标记判定 ----------
        check("含 chapterlistload",
                WebViewFetcher.containsTocMarker("<div id=\"chapterlistload\">x</div>"));
        check("含 detail-list-select",
                WebViewFetcher.containsTocMarker("<ul class=\"detail-list-select\">"));
        check("空页无标记", !WebViewFetcher.containsTocMarker("<html><body></body></html>"));
        check("null 无标记", !WebViewFetcher.containsTocMarker(null));

        // ---------- 3) WV 取证段三态 ----------
        check("未触发", "｜WV:未触发".equals(
                SourceEngine.summarizeWebViewOutcome(null, 80)));
        check("超时类别", "｜WV:timeout".equals(SourceEngine.summarizeWebViewOutcome(
                new WebViewFetcher.Outcome(null, "timeout"), 80)));
        check("错误类别", "｜WV:error:-2".equals(SourceEngine.summarizeWebViewOutcome(
                new WebViewFetcher.Outcome(null, "error:-2"), 80)));
        check("空结果类别", "｜WV:null".equals(SourceEngine.summarizeWebViewOutcome(
                new WebViewFetcher.Outcome(null, "null"), 80)));
        String okSeg = SourceEngine.summarizeWebViewOutcome(new WebViewFetcher.Outcome(
                new WebViewFetcher.Result(
                        "<html><div id=\"chapterlistload\">列表</div></html>",
                        "https://www.dm5.com/manhua-x/"), null), 80);
        check("成功段含最终地址", okSeg.contains("https://www.dm5.com/manhua-x/"));
        check("成功段含标记=是", okSeg.contains("含章节标记 是"));
        String noSeg = SourceEngine.summarizeWebViewOutcome(new WebViewFetcher.Outcome(
                new WebViewFetcher.Result("<html>变体页</html>",
                        "https://www.dm5.com/manhua-x/"), null), 80);
        check("成功段含标记=否", noSeg.contains("含章节标记 否"));

        // ---------- 4) 全文拼装长度与完整性（真机同构输入） ----------
        String tocUrl = "https://www.dm5.com/manhua-huoyingrenzhe-naruto/,"
                + "{\"headers\":{\"User-Agent\":\"Mozilla/5.0 (Windows NT 10.0; "
                + "Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/131.0.0.0 Safari/537.36\"}}";
        Http.Response resp = new Http.Response();
        resp.code = 200;
        resp.finalUrl = "https://www.dm5.com/manhua-huoyingrenzhe-naruto/";
        StringBuilder body = new StringBuilder("<!DOCTYPE html PUBLIC "
                + "\"-//W3C//DTD XHTML 1.0 Transitional//EN\" "
                + "\"http://www.w3.org/TR/xhtml1/DTD/xhtml1-transitional.dtd\">"
                + "<html xmlns=\"http://www.w3.org/1999/xhtml\">");
        while (body.length() < 75815) {
            body.append('x');
        }
        resp.body = body.toString();
        String msg = SourceEngine.buildEmptyTocMessage(
                "漫画小屋", tocUrl, resp, okSeg);
        check("全文 ≤390 字", msg.length() <= 390);
        check("全文含 HTTP 摘要", msg.contains("HTTP 200") && msg.contains("75815 字节"));
        check("全文尾部 WV 段未被截", msg.contains("｜WV:") && msg.contains("含章节标记 是"));
        check("全文以书源名前缀开头", msg.startsWith("书源[漫画小屋]目录为空: "));

        String msg2 = SourceEngine.buildEmptyTocMessage("漫画小屋", tocUrl, resp, null);
        check("无 WV 记录时记未触发且 ≤390",
                msg2.length() <= 390 && msg2.contains("｜WV:未触发"));

        String msg3 = SourceEngine.buildEmptyTocMessage("漫画小屋", tocUrl, resp,
                "｜WV:timeout");
        check("WV 超时段完整保留", msg3.contains("｜WV:timeout") && msg3.length() <= 390);

        if (failures > 0) {
            System.out.println("WebViewForensicTest FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("WebViewForensicTest ALL PASS");
    }
}
