package com.taotao.wanxiang.util;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class App {

    static final int IO_QUEUE_CAPACITY = 1024;
    static final int SEARCH_QUEUE_CAPACITY = 4096;
    private static final AtomicInteger droppedTasks = new AtomicInteger();

    private static volatile ExecutorService ioPool;
    private static volatile ExecutorService searchPool;
    private static volatile Handler mainHandler;
    private static final ExecutorService storage =
            Executors.newSingleThreadExecutor(namedFactory("taotao-storage-"));
    private static final ExecutorService disconnects =
            Executors.newFixedThreadPool(2, namedFactory("taotao-disconnect-"));

    private App() {
    }

    private static ThreadFactory namedFactory(final String prefix) {
        return new ThreadFactory() {
            private final AtomicInteger seq = new AtomicInteger();

            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, prefix + seq.incrementAndGet());
                t.setDaemon(true);
                return t;
            }
        };
    }

    public static int droppedTaskCount() {
        return droppedTasks.get();
    }

    public static void persist(Runnable task) {
        storage.execute(task);
    }

    public static void disconnect(Runnable task) {
        disconnects.execute(task);
    }

    public static Executor interactive(Runnable onBusy) {
        return task -> io().execute(new Interactive(task, onBusy));
    }

    public static void submitSearch(Runnable task, Runnable onBusy) {
        searchIo().execute(new Interactive(task, onBusy));
    }

    private static final class Interactive implements Runnable {
        final Runnable task;
        final Runnable onBusy;

        Interactive(Runnable task, Runnable onBusy) {
            this.task = task;
            this.onBusy = onBusy;
        }

        @Override public void run() {
            task.run();
        }
    }

    static ThreadPoolExecutor newBoundedPool(int threads, int queueCapacity, String prefix) {
        RejectedExecutionHandler dropNewest = (r, executor) -> {
            droppedTasks.incrementAndGet();
            if (r instanceof Interactive) ((Interactive) r).onBusy.run();
            else if (r instanceof java.util.concurrent.Future<?>) ((java.util.concurrent.Future<?>) r).cancel(false);
        };
        return new ThreadPoolExecutor(threads, threads, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<Runnable>(queueCapacity),
                namedFactory(prefix), dropNewest);
    }

    public static ExecutorService io() {
        ExecutorService p = ioPool;
        if (p == null) {
            synchronized (App.class) {
                p = ioPool;
                if (p == null) {
                    p = newBoundedPool(8, IO_QUEUE_CAPACITY, "taotao-io-");
                    ioPool = p;
                }
            }
        }
        return p;
    }

    public static ExecutorService searchIo() {
        ExecutorService p = searchPool;
        if (p == null) {
            synchronized (App.class) {
                p = searchPool;
                if (p == null) {
                    p = newBoundedPool(24, SEARCH_QUEUE_CAPACITY, "taotao-search-");
                    searchPool = p;
                }
            }
        }
        return p;
    }

    public static Handler mainHandler() {
        Handler h = mainHandler;
        if (h == null) {
            synchronized (App.class) {
                h = mainHandler;
                if (h == null) {
                    h = new Handler(Looper.getMainLooper());
                    mainHandler = h;
                }
            }
        }
        return h;
    }

    public static void onMain(Runnable r) {
        if (r == null) {
            return;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            r.run();
        } else {
            mainHandler().post(r);
        }
    }
}
