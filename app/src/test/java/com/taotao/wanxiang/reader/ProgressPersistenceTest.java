package com.taotao.wanxiang.reader;

import com.taotao.wanxiang.util.App;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class ProgressPersistenceTest {
    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) throw new AssertionError("write timeout");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    public static void main(String[] args) {
        ThreadPoolExecutor io = (ThreadPoolExecutor) App.io();
        CountDownLatch busy = new CountDownLatch(io.getCorePoolSize());
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch first = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        CountDownLatch saved = new CountDownLatch(1);
        ProgressCoalescer saver = new ProgressCoalescer(App::persist);
        AtomicInteger position = new AtomicInteger();
        Thread submitter = Thread.currentThread();
        try {
            for (int i = 0; i < io.getCorePoolSize(); i++) {
                io.execute(() -> {
                    busy.countDown();
                    await(release);
                });
            }
            await(busy);
            int free = io.getQueue().remainingCapacity();
            for (int i = 0; i < free; i++) io.execute(() -> {});
            int dropped = App.droppedTaskCount();
            io.execute(() -> {});
            if (App.droppedTaskCount() != dropped + 1) throw new AssertionError("IO not saturated");
            AtomicInteger rejected = new AtomicInteger();
            App.interactive(rejected::incrementAndGet).execute(() -> { throw new AssertionError("inline"); });
            if (rejected.get() != 1 || !io.submit(() -> {}).isCancelled()) {
                throw new AssertionError("rejection must finish interactive jobs and futures");
            }
            saver.submit(() -> {
                if (Thread.currentThread() == submitter) throw new AssertionError("main thread");
                first.countDown();
                await(finish);
                position.set(1);
            });
            await(first);
            for (int i = 2; i <= 100; i++) {
                final int page = i;
                saver.submit(() -> position.set(page));
            }
            saver.submit(() -> {
                if (position.get() != 1) throw new AssertionError("intermediate stale write");
                position.set(101);
                saved.countDown();
            });
            saver.flush();
            finish.countDown();
            await(saved);
            CountDownLatch drained = new CountDownLatch(1);
            App.persist(drained::countDown);
            await(drained);
            if (saver.hasPending() || position.get() != 101) throw new AssertionError("stuck");
        } finally {
            finish.countDown();
            release.countDown();
        }
        CountDownLatch next = new CountDownLatch(1);
        saver.submit(next::countDown);
        await(next);
        System.out.println("ProgressPersistenceTest passed");
    }
}
