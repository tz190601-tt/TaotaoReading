package com.taotao.reading.util;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 全局线程调度：IO 缓存线程池、单线程串行池（DB/文件）、主线程 Handler。
 */
public final class App {

    private static volatile ExecutorService ioPool;
    private static volatile ExecutorService singlePool;
    private static volatile Handler mainHandler;

    private App() {
    }

    /** 全局 IO 线程池（缓存线程池单例），适合网络等可并行任务。 */
    public static ExecutorService io() {
        ExecutorService p = ioPool;
        if (p == null) {
            synchronized (App.class) {
                p = ioPool;
                if (p == null) {
                    p = Executors.newCachedThreadPool();
                    ioPool = p;
                }
            }
        }
        return p;
    }

    /** 全局单线程池单例，供 DB/文件操作串行化，避免并发写冲突。 */
    public static ExecutorService single() {
        ExecutorService p = singlePool;
        if (p == null) {
            synchronized (App.class) {
                p = singlePool;
                if (p == null) {
                    p = Executors.newSingleThreadExecutor();
                    singlePool = p;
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
