package com.taotao.wanxiang.source;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class SearchDeadlineTest {

    private static int failures = 0;

    private SearchDeadlineTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    public static void main(String[] args) throws Exception {
        BookSource src = new BookSource();
        src.bookSourceUrl = "https://example.invalid";
        src.bookSourceName = "慢源";
        src.searchUrl = "https://example.invalid/search?q={{key}}";

        long start = System.currentTimeMillis();
        String message = null;
        try {
            SourceEngine.search(src, "斗破", System.currentTimeMillis() - 1L);
        } catch (Exception e) {
            message = e.getMessage();
        }
        long elapsed = System.currentTimeMillis() - start;
        System.out.println("deadline message: " + message);
        check("过期预算直接超时退出", message != null
                && message.contains("慢源") && message.length() > 8);
        check("过期预算不发网络请求", elapsed < 5000L);

        String discover = new String(Files.readAllBytes(new File(
                "app/src/main/java/com/taotao/wanxiang/ui/DiscoverPage.java")
                .toPath()), StandardCharsets.UTF_8);
        check("搜索页传剩余预算",
                discover.contains("SourceEngine.search(src, keyword, deadlineMs)"));
        check("搜索页无无预算调用",
                !discover.contains("SourceEngine.search(src, keyword)"));
        check("提前命中收尾保留", discover.contains("hasExactMatch(keyword)")
                && discover.contains("freeDone.get() >= freeTotal"));

        if (failures > 0) {
            System.out.println("SearchDeadlineTest: " + failures + " failed");
            System.exit(1);
        }
        System.out.println("SearchDeadlineTest: all passed");
    }
}
