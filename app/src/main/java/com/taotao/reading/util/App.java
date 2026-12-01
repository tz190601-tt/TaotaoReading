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
 * 全局线程调度：双池隔离 + 主线程 Handler。
 *
 * <p>1.0.1 拆池（修搜索卡死链）：1.0 把无界缓存池改成 ThreadPoolExecutor(8, 24, 无界队列)
 * 时踩了 JDK 语义坑——无界队列永不满，线程数永远停在 core=8，且全 App 共用一池：
 * 发现页 1735 个搜索任务以 FIFO 占满队列后，详情/书架/目录/换源等交互任务
 * 排在上千个搜索任务后面被饿死几十分钟，表现为「搜索永不结束、点什么都没反应」。</p>
 *
 * <ul>
 *   <li>{@link #io()} 交互池：固定 8 线程，只跑用户正在等的任务（详情、目录、正文、
 *       书架读写、换源外层、封面、规则导入等），任务量天然小，不会被洪水灌满；</li>
 *   <li>{@link #searchIo()} 搜索池：固定 24 线程，专供发现页搜索与换源候选的全源扇出，
 *       队列再长也只堵自己；配合调用方的总超时与「过期任务免跑」，收尾后秒级排空。</li>
 * </ul>
 * 两池线程均为守护线程，不阻止进程退出。
 */
public final class App {

    private static volatile ExecutorService ioPool;
    private static volatile ExecutorService searchPool;
    private static volatile Handler mainHandler;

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

    /** 交互线程池（固定 8 线程）：用户正在等待的异步任务专用，禁止全源扇出往这里提交。 */
    public static ExecutorService io() {
        ExecutorService p = ioPool;
        if (p == null) {
            synchronized (App.class) {
                p = ioPool;
                if (p == null) {
                    p = new ThreadPoolExecutor(8, 8, 0L, TimeUnit.MILLISECONDS,
                            new LinkedBlockingQueue<Runnable>(), namedFactory("taotao-io-"));
                    ioPool = p;
                }
            }
        }
        return p;
    }

    /** 搜索专用线程池（固定 24 线程）：发现页搜索、换源候选搜索的全源扇出只许走这里。 */
    public static ExecutorService searchIo() {
        ExecutorService p = searchPool;
        if (p == null) {
            synchronized (App.class) {
                p = searchPool;
                if (p == null) {
                    p = new ThreadPoolExecutor(24, 24, 0L, TimeUnit.MILLISECONDS,
                            new LinkedBlockingQueue<Runnable>(), namedFactory("taotao-search-"));
                    searchPool = p;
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
