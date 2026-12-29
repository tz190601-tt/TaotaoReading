package com.taotao.wanxiang.ui;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class IaInvariantTest {

    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    private static String read(String rel) {
        String[] prefixes = {"", "app/", "../", "../../"};
        for (String prefix : prefixes) {
            File f = new File(prefix + rel);
            if (f.isFile()) {
                try {
                    return new String(Files.readAllBytes(f.toPath()),
                            StandardCharsets.UTF_8);
                } catch (Exception ignored) {
                }
            }
        }
        return "";
    }

    public static void main(String[] args) {
        String main = read("src/main/java/com/taotao/wanxiang/MainActivity.java");
        check("main readable", !main.isEmpty());
        check("five slots", main.contains("new PageView[PageKeys.ORDER.length]")
                && main.contains("new FrameLayout[PageKeys.ORDER.length]"));
        check("tab labels", main.contains("tabBar.setTabs(PageKeys.TITLES"));
        check("no discover tab", !main.contains("\"发现\""));
        check("no sources tab", !main.contains("\"书源\", \"我的\""));
        check("slot order home shelf video music mine",
                main.indexOf("new HomePage") < main.indexOf("new BookshelfPage")
                        && main.indexOf("new BookshelfPage") < main.indexOf("new VideoHomePage")
                        && main.indexOf("new VideoHomePage") < main.indexOf("new MusicPage")
                        && main.indexOf("new MusicPage") < main.indexOf("new MinePage"));

        String shelf = read("src/main/java/com/taotao/wanxiang/ui/BookshelfPage.java");
        check("shelf readable", !shelf.isEmpty());
        check("shelf no video data", !shelf.contains("VideoDao")
                && !shelf.contains("VodItem") && !shelf.contains("WatchEntry"));
        check("shelf segments", shelf.contains("\"全部\", \"小说\", \"漫画\", \"本地\", \"未读完\""));
        check("shelf search capsule", shelf.contains("搜索书 · 漫画"));
        check("shelf badges", shelf.contains("mediaBadge"));

        String mine = read("src/main/java/com/taotao/wanxiang/ui/MinePage.java");
        check("mine entries", mine.contains("阅读统计") && mine.contains("阅读记录")
                && mine.contains("播放记录") && mine.contains("聚合源导入")
                && !mine.contains("影视源管理") && !mine.contains("音乐源管理")
                && mine.contains("启动页"));

        String videoHome = read("src/main/java/com/taotao/wanxiang/video/VideoHomePage.java");
        check("video home no continue strip", !videoHome.contains("继续观看"));
        check("video home no import menu", !videoHome.contains("showImportMenu"));

        check("shelf single empty copy", !shelf.contains("countText")
                && shelf.contains("书架暂无书籍"));

        String discover = read("src/main/java/com/taotao/wanxiang/ui/DiscoverPage.java");
        check("discover no header counts", !discover.contains("按源浏览（")
                && !discover.contains("+ h.count"));
        check("activity reserves the keyboard for all pages",
                main.contains("imeBottomInset + Dimen.dp(")
                        && main.contains("p.onInsetsChanged(lastTopInset, lastBottomSpace)"));
        check("shelf forwards the same space to discovery",
                shelf.contains("searchPage.onInsetsChanged(topInsetPx, bottomSpacePx)"));
        check("video uses the host keyboard inset only", !videoHome.contains("Type.ime()"));
        check("discovery uses the host keyboard inset only", !discover.contains("Type.ime()"));

        String sources = read("src/main/java/com/taotao/wanxiang/ui/SourcesPage.java");
        check("sources single empty copy", !sources.contains("countText")
                && sources.contains("暂无书源"));

        String videoDetail = read("src/main/java/com/taotao/wanxiang/video/VideoDetailActivity.java");
        check("video detail title and intro heading", videoDetail.contains("影视详情")
                && videoDetail.contains("\"简介\""));

        String manifest = read("src/main/AndroidManifest.xml");
        check("manifest package label", manifest.contains("涛涛万象"));
        check("manifest activities", manifest.contains("SourcesActivity")
                && manifest.contains("RecordsActivity")
                && manifest.contains("VideoSourcesActivity"));

        System.out.println("IaInvariantTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
