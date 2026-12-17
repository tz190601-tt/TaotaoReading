package com.taotao.wanxiang.ui;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class AuditV2320DataUiTest {

    private static int failures = 0;

    private AuditV2320DataUiTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static String read(String rel) {
        try {
            File f = new File(rel);
            if (!f.isFile()) return "";
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    public static void main(String[] args) {

        SourcesPage.ToggleSequencer seq = new SourcesPage.ToggleSequencer();
        int s1 = seq.next("u1");
        int s2 = seq.next("u1");
        check("M5 旧序号失效", !seq.isLatest("u1", s1) && seq.isLatest("u1", s2));
        int s3 = seq.next("u2");
        check("M5 不同源互不干扰", seq.isLatest("u1", s2) && seq.isLatest("u2", s3));
        check("M5 未知源非最新", !seq.isLatest("nope", 1));

        check("M10 首批立即渲染", DiscoverPage.shouldRenderNow(0, 1000, 300));
        check("M10 窗口内合并", !DiscoverPage.shouldRenderNow(1000, 1100, 300));
        check("M10 窗口满渲染", DiscoverPage.shouldRenderNow(1000, 1300, 300));

        String base = "app/src/main/java/com/taotao/wanxiang/";
        String mine = read(base + "ui/MinePage.java");
        check("文案 设置副说明已删", !mine.contains("替换正文中的广告与杂质")
                && !mine.contains("自动保留最干净的一章")
                && !mine.contains("找更干净的同一章"));
        check("文案 页脚标语已删", !mine.contains("为你一个人做的阅读器"));
        check("文案 关于只留名+版本", mine.contains("\"涛涛万象 v\" + versionName()")
                && !mine.contains("内容版权归原作者"));
        String sources = read(base + "ui/SourcesPage.java");
        check("文案 书源页说明已删", !sources.contains("导入你信任的")
                && !sources.contains("就能在「发现」里搜书"));
        check("M5 getView 不再主线程 parse", !sources.contains("parseRowSource(r)")
                && sources.contains("loginByUrl.get(r.url)"));
        String replace = read(base + "ui/ReplaceRulesActivity.java");
        check("文案 净化规则说明已删", !replace.contains("应用于正文显示前")
                && !replace.contains("会被自动替换"));
        String shelf = read(base + "ui/BookshelfPage.java");
        check("文案 书架空状态说明已删", !shelf.contains("或者去「发现」用书源搜书"));
        check("L6 书架走嗅探", shelf.contains("TxtImporter.sniffKind"));
        String theme = read(base + "ui/ThemeActivity.java");
        check("文案 主题描述不再渲染", !theme.contains("def.desc"));
        String login = read(base + "ui/SourceLoginActivity.java");
        check("文案 登录页说明已删", !login.contains("点右上角「完成」保存登录状态"));
        check("L2 登录返回/暂停同步", login.contains("onBackPressed")
                && login.contains("protected void onPause()")
                && login.contains("syncCookies()"));
        String discover = read(base + "ui/DiscoverPage.java");
        check("M10 流式渲染走节流", discover.contains("requestSearchRender(token")
                && discover.contains("cancelPendingSearchRender()"));

        if (failures > 0) {
            System.out.println("AuditV2320DataUiTest(ui): " + failures + " FAIL");
            System.exit(1);
        }
        System.out.println("PASS");
    }
}
