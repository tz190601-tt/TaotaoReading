package com.taotao.reading.util;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 全局线程调度：IO 有界线程池、主线程 Handler。
 * IO 池线程数有上限（核心 8 / 最大 24，任务队列无界），避免上千书源并发搜索时
 * 无界缓存池瞬间拉起大量线程与连接；线程为守护线程，不阻止进程退出。
 */
public final class App {

    private static volatile ExecutorService ioPool;
    private static volatile Handler mainHandler;

    private App() {
    }

    /** 全局 IO 线程池（有界单例），适合网络等可并行任务。 */
    public static ExecutorService io() {
        ExecutorService p = ioPool;
        if (p == null) {
            synchronized (App.class) {
                p = ioPool;
                if (p == null) {
                    p = new ThreadPoolExecutor(8, 24, 60L, TimeUnit.SECONDS,
                            new LinkedBlockingQueue<Runnable>(), new ThreadFactory() {
                        private final AtomicInteger seq = new AtomicInteger();

                        @Override
                        public Thread newThread(Runnable r) {
                            Thread t = new Thread(r, "taotao-io-" + seq.incrementAndGet());
                            t.setDaemon(true);
                            return t;
                        }
                    });
                    ioPool = p;
                }
            }
        }
        return p;
    }

    /** 主线程 Handler（懒加载单例）。 */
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

    /** 在主线程运行：已在主线程则直接执行，否则 post 到主线程。 */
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
