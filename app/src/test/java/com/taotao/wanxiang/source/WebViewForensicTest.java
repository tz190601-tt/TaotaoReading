package com.taotao.wanxiang.source;

import com.taotao.wanxiang.util.Http;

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

        check("含 chapterlistload",
                WebViewFetcher.containsTocMarker("<div id=\"chapterlistload\">x</div>"));
        check("含 detail-list-select",
                WebViewFetcher.containsTocMarker("<ul class=\"detail-list-select\">"));
        check("空页无标记", !WebViewFetcher.containsTocMarker("<html><body></body></html>"));
        check("null 无标记", !WebViewFetcher.containsTocMarker(null));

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
