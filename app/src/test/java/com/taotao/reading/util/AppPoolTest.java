package com.taotao.reading.util;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * App 双池隔离的 JVM 自测（1.0.1 搜索卡死链修复的针对性测试）。
 *
 * <p>验证三件事：</p>
 * <ol>
 *   <li>搜索池固定 24 线程：第 25 个任务必须排队，不能靠扩容线程绕过上限；</li>
 *   <li>池间隔离：搜索池被 24 个阻塞任务占满时，交互池的任务仍能立即执行
 *       （1.0 的故障正是单池共用导致详情/书架/阅读被搜索洪水饿死）；</li>
 *   <li>交互池基本可用。</li>
 * </ol>
 * 全部断言通过打印 PASS 并以 0 退出；任一失败打印 FAIL 并以 1 退出。
 */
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
        // ---- 交互池基本可用 ----
        final CountDownLatch ioRan = new CountDownLatch(1);
        App.io().execute(ioRan::countDown);
        check("交互池能执行任务", ioRan.await(5, TimeUnit.SECONDS));

        // ---- 搜索池固定 24：第 25 个任务排队 ----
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

        // ---- 池间隔离：搜索池满载，交互池照常 ----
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
