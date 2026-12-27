package com.taotao.wanxiang.music;

import com.taotao.wanxiang.util.GuardedFetch;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class MusicSearchTasks {
    private static final int WORKERS = 3;
    private final Executor cleanup;
    private final List<Future<?>> jobs = new ArrayList<>();
    private final List<GuardedFetch.RequestScope> scopes = new ArrayList<>();
    private ThreadPoolExecutor pool;

    MusicSearchTasks(Executor cleanup) {
        this.cleanup = cleanup;
    }

    synchronized <T> void submit(List<T> sources, BooleanSupplier valid, Consumer<T> search) {
        cancel();
        if (sources.isEmpty()) return;
        if (pool == null) {
            pool = new ThreadPoolExecutor(WORKERS, WORKERS, 15, TimeUnit.SECONDS,
                    new ArrayBlockingQueue<>(WORKERS));
            pool.allowCoreThreadTimeOut(true);
        }
        AtomicInteger next = new AtomicInteger();
        for (int i = 0; i < Math.min(WORKERS, sources.size()); i++) {
            GuardedFetch.RequestScope scope = new GuardedFetch.RequestScope();
            scopes.add(scope);
            jobs.add(pool.submit(() -> {
                while (!Thread.currentThread().isInterrupted() && valid.getAsBoolean()) {
                    int index = next.getAndIncrement();
                    if (index >= sources.size()) return;
                    scope.run(() -> {
                        if (valid.getAsBoolean()) search.accept(sources.get(index));
                    });
                }
            }));
        }
    }

    synchronized void cancel() {
        for (Future<?> job : jobs) job.cancel(true);
        for (GuardedFetch.RequestScope scope : scopes) scope.cancel(cleanup);
        jobs.clear();
        scopes.clear();
        if (pool != null) pool.purge();
    }

    synchronized void close() {
        cancel();
        if (pool != null) pool.shutdownNow();
        pool = null;
    }
}
