package com.taotao.wanxiang.source;

import java.util.Arrays;

public final class SourceCompatibilityTest {

    private static int failures;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "ok - " : "FAIL - ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception {
        BookSource ready = BookSource.parse("{\"bookSourceUrl\":\"https://e.test\","
                + "\"bookSourceName\":\"可用源\",\"searchUrl\":\"/s?q={{key}}\","
                + "\"ruleSearch\":{\"bookList\":\"class.item\",\"name\":\"a@text\","
                + "\"bookUrl\":\"a@href\"},\"ruleToc\":{\"chapterList\":\"class.ch\","
                + "\"chapterName\":\"text\",\"chapterUrl\":\"href\"},"
                + "\"ruleContent\":{\"content\":\"id.content@html\"}}");
        SourceCompatibility.Report rr = SourceCompatibility.analyze(ready);
        check("完整基础源可用", rr.ready() && rr.warnings.isEmpty());

        BookSource login = BookSource.parse("{\"bookSourceUrl\":\"https://e.test\","
                + "\"bookSourceName\":\"登录源\",\"searchUrl\":\"/s?q={{key}}\","
                + "\"loginUrl\":\"@js:login()\","
                + "\"ruleSearch\":{\"bookList\":\"class.item\",\"name\":\"a@text\","
                + "\"bookUrl\":\"a@href\"},\"ruleToc\":{\"chapterList\":\"class.ch\","
                + "\"chapterName\":\"text\",\"chapterUrl\":\"href\"},"
                + "\"ruleContent\":{\"content\":\"id.content@html\"}}");
        SourceCompatibility.Report lr = SourceCompatibility.analyze(login);
        check("识别登录依赖", lr.needsLogin);
        check("识别 JS 登录限制", lr.limited);

        BookSource advanced = BookSource.parse("{\"bookSourceUrl\":\"https://e.test\","
                + "\"bookSourceName\":\"高级源\",\"searchUrl\":\"/s?q={{key}}\","
                + "\"ruleSearch\":{\"bookList\":\"class.item\",\"name\":\"a@text\","
                + "\"bookUrl\":\"a@href\"},\"ruleToc\":{\"chapterList\":\"class.ch\","
                + "\"chapterName\":\"text\",\"chapterUrl\":\"href\"},"
                + "\"ruleContent\":{\"content\":\"@js:java.startBrowserAwait(url);\"}}");
        SourceCompatibility.Report ar = SourceCompatibility.analyze(advanced);
        check("未知 Java 桥被发现", ar.limited
                && ar.warnings.toString().contains("java.startBrowserAwait"));

        String summary = SourceCompatibility.summarizeBatch(Arrays.asList(ready, login, advanced));
        check("批量摘要含三类计数", summary.contains("1 个可直接用")
                && summary.contains("1 个需登录")
                && summary.contains("2 个依赖高级功能"));

        if (failures > 0) throw new AssertionError(failures + " 项失败");
        System.out.println("SourceCompatibilityTest ALL PASS");
    }
}
