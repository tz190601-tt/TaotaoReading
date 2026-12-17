package com.taotao.wanxiang.util;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class AppPoolTest {

    private static int failures = 0;

    private AppPoolTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok   - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    public static void main(String[] args) throws Exception {

        final CountDownLatch ioRan = new CountDownLatch(1);
        App.io().execute(ioRan::countDown);
        check("交互池能执行任务", ioRan.await(5, TimeUnit.SECONDS));

        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch blockersIn = new CountDownLatch(24);
        for (int i = 0; i < 24; i++) {
            App.searchIo().execute(() -> {
                blockersIn.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        check("搜索池 24 个阻塞任务全部开跑", blockersIn.await(10, TimeUnit.SECONDS));

        final AtomicBoolean probeRan = new AtomicBoolean(false);
        final CountDownLatch probeDone = new CountDownLatch(1);
        App.searchIo().execute(() -> {
            probeRan.set(true);
            probeDone.countDown();
        });
        Thread.sleep(400);
        check("搜索池满载时第 25 个任务排队等待（固定 24 线程）", !probeRan.get());

        final CountDownLatch ioRan2 = new CountDownLatch(1);
        App.io().execute(ioRan2::countDown);
        check("搜索池满载时交互池任务仍立即执行（不被饿死）",
                ioRan2.await(3, TimeUnit.SECONDS));

        release.countDown();
        check("释放后排队任务被执行", probeDone.await(10, TimeUnit.SECONDS));

        if (failures > 0) {
            System.out.println("FAIL (" + failures + ")");
            System.exit(1);
        }
        System.out.println("PASS");
    }
}
