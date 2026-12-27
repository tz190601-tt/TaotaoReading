package com.taotao.wanxiang.ui;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

public class HorizontalGestureInvariantTest {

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

    private static File mainJavaRoot() {
        String[] prefixes = {"", "app/", "../", "../../"};
        for (String prefix : prefixes) {
            File f = new File(prefix + "src/main/java/com/taotao/wanxiang");
            if (f.isDirectory()) {
                return f;
            }
        }
        return null;
    }

    private static void collectJava(File dir, List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) {
                collectJava(child, out);
            } else if (child.getName().endsWith(".java")) {
                out.add(child);
            }
        }
    }

    private static String readFile(File f) {
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    public static void main(String[] args) {
        String main = read("src/main/java/com/taotao/wanxiang/MainActivity.java");
        check("main readable", !main.isEmpty());
        check("no swipe container", !main.contains("SwipePageContainer"));
        check("dispatch only tab long press",
                main.contains("dispatchTouchEvent")
                        && main.contains("tabLongPressFired")
                        && main.contains("showTabMenu(index)")
                        && !main.contains("onInterceptTouchEvent"));
        check("no velocity tracker", !main.contains("VelocityTracker"));
        check("no swipe callback", !main.contains("onSwipe"));
        check("plain frame container",
                main.contains("FrameLayout pageContainer = new FrameLayout(this)"));
        check("tab switch via tab bar listener",
                main.contains("tabBar.setOnTabSelectedListener(this::showPage)"));
        check("tab bar outside container", main.contains("root.addView(tabBar")
                && !main.contains("pageContainer.addView(tabBar"));

        File root = mainJavaRoot();
        check("main java root found", root != null);
        TreeSet<String> interceptFiles = new TreeSet<>();
        TreeSet<String> disallowFiles = new TreeSet<>();
        TreeSet<String> hscrollFiles = new TreeSet<>();
        if (root != null) {
            List<File> files = new ArrayList<>();
            collectJava(root, files);
            check("java files scanned", files.size() > 50);
            for (File f : files) {
                String src = readFile(f);
                if (src.contains("onInterceptTouchEvent")) {
                    interceptFiles.add(f.getName());
                }
                if (src.contains("requestDisallowInterceptTouchEvent")) {
                    disallowFiles.add(f.getName());
                }
                if (src.contains("HorizontalScrollView")) {
                    hscrollFiles.add(f.getName());
                }
            }
        }
        TreeSet<String> wantIntercept = new TreeSet<>();
        wantIntercept.add("EpisodeGridView.java");
        check("intercept surface frozen", interceptFiles.equals(wantIntercept));
        TreeSet<String> wantDisallow = new TreeSet<>();
        wantDisallow.add("EpisodeGridView.java");
        wantDisallow.add("GlassTabBar.java");
        check("disallow surface frozen", disallowFiles.equals(wantDisallow));
        TreeSet<String> wantHscroll = new TreeSet<>();
        wantHscroll.add("EpisodeGridView.java");
        wantHscroll.add("HomePage.java");
        wantHscroll.add("ReplaceRulesActivity.java");
        wantHscroll.add("VideoHomePage.java");
        check("hscroll whitelist", hscrollFiles.equals(wantHscroll));

        String videoHome = read("src/main/java/com/taotao/wanxiang/video/VideoHomePage.java");
        check("video home readable", !videoHome.isEmpty());
        int paneAt = videoHome.indexOf("buildDetailPane");
        int scrollAt = videoHome.indexOf("new ScrollView(");
        check("video home no vertical scroll ancestor",
                scrollAt > paneAt && paneAt > 0
                        && videoHome.indexOf("new ScrollView(",
                                scrollAt + 1) < 0
                        && videoHome.contains(
                                "new PaneLayout(ctx, contentRoot"));
        check("video home parent row scroll",
                videoHome.contains("contentRoot.addView(wrapScroll(ctx, parentRow))"));
        check("video home leaf row scroll",
                videoHome.contains("contentRoot.addView(wrapScroll(ctx, leafRow))"));

        String episode = read("src/main/java/com/taotao/wanxiang/video/EpisodeGridView.java");
        check("episode readable", !episode.isEmpty());
        check("episode line row in scroll", episode.contains("scroll.addView(lineRow"));
        check("episode horizontal disallow",
                episode.contains("requestDisallowInterceptTouchEvent(true)")
                        && episode.contains("requestDisallowInterceptTouchEvent(false)"));
        check("episode line visibility rule", episode.contains("lines.size() > 1"));

        String tabBar = read("src/main/java/com/taotao/wanxiang/glass/GlassTabBar.java");
        check("tab bar readable", !tabBar.isEmpty());
        check("tab items not clickable", tabBar.contains("item.setClickable(false)"));
        int downIdx = tabBar.indexOf("ACTION_DOWN");
        int moveIdx = tabBar.indexOf("ACTION_MOVE");
        int disallowIdx = tabBar.indexOf("requestDisallowInterceptTouchEvent(true)");
        check("tab bar disallow at down", downIdx >= 0 && disallowIdx > downIdx
                && moveIdx > disallowIdx);

        String shelf = read("src/main/java/com/taotao/wanxiang/ui/BookshelfPage.java");
        String discover = read("src/main/java/com/taotao/wanxiang/ui/DiscoverPage.java");
        check("shelf no hscroll", !shelf.contains("HorizontalScrollView"));
        check("discover no hscroll", !discover.contains("HorizontalScrollView"));

        String reader = read("src/main/java/com/taotao/wanxiang/reader/ReaderActivity.java");
        String comic = read("src/main/java/com/taotao/wanxiang/reader/ComicReaderActivity.java");
        check("reader isolated", reader.contains("readingTracker.onInteraction()")
                && !reader.contains("showPage("));
        check("comic reader isolated", comic.contains("readingTracker.onInteraction()")
                && !comic.contains("showPage("));
        String player = read("src/main/java/com/taotao/wanxiang/video/VideoPlayerActivity.java");
        check("player touch dispatch", player.contains("boolean dispatchTouchEvent(")
                && player.contains("scaleDetector.onTouchEvent(event)")
                && player.contains("detector.onTouchEvent(event)")
                && player.contains("handleDrag(event)")
                && player.contains("return videoRoot.performClick()"));

        System.out.println("HorizontalGestureInvariantTest: " + passed + " passed, "
                + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
