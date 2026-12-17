package com.taotao.wanxiang.util;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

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

    public static void main(String[] args) throws Exception {
        check("M14 队列容量有界", App.IO_QUEUE_CAPACITY > 0
                && App.SEARCH_QUEUE_CAPACITY >= 2048);
        check("M14 交互池队列有界",
                ((ThreadPoolExecutor) App.io()).getQueue().remainingCapacity()
                        <= App.IO_QUEUE_CAPACITY);
        check("M14 搜索池队列有界",
                ((ThreadPoolExecutor) App.searchIo()).getQueue().remainingCapacity()
                        <= App.SEARCH_QUEUE_CAPACITY);

        ThreadPoolExecutor pool = App.newBoundedPool(1, 1, "audit-test-");
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        int droppedBefore = App.droppedTaskCount();
        pool.execute(() -> {
            started.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        });
        check("M14 首任务开跑", started.await(5, TimeUnit.SECONDS));
        pool.execute(() -> { });
        pool.execute(() -> { });
        check("M14 满载丢弃计数", App.droppedTaskCount() == droppedBefore + 1);
        release.countDown();
        pool.shutdown();
        check("M14 池可正常收尾", pool.awaitTermination(5, TimeUnit.SECONDS));

        String prefs = read("app/src/main/java/com/taotao/wanxiang/util/Prefs.java");
        check("L1 同步落盘 API 在位", prefs.contains("putBoolSync")
                && prefs.contains("putStringSync") && prefs.contains("putIntSync")
                && prefs.contains("public static boolean flush"));
        String main = read("app/src/main/java/com/taotao/wanxiang/MainActivity.java");
        check("L1 退后台刷盘接线", main.contains("Prefs.flush(this)")
                && main.contains("flushPending(this)"));

        if (failures > 0) {
            System.out.println("AuditV2320DataUiTest(util): " + failures + " FAIL");
            System.exit(1);
        }
        System.out.println("PASS");
    }
}
