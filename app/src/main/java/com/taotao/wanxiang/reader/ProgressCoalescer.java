package com.taotao.wanxiang.reader;

import java.util.concurrent.Executor;

public final class ProgressCoalescer {

    private final Executor executor;
    private Runnable pending;
    private long pendingSeq;
    private long nextSeq;
    private long lastWrittenSeq;
    private boolean writing;

    public ProgressCoalescer(Executor executor) {
        this.executor = executor;
    }

    public synchronized void submit(Runnable write) {
        if (write == null) return;
        pending = write;
        pendingSeq = ++nextSeq;
        if (!writing) {
            writing = true;
            dispatchLocked();
        }
    }

    public synchronized void flush() {
        if (pending != null && !writing) {
            writing = true;
            dispatchLocked();
        }
    }

    private void dispatchLocked() {
        final Runnable task = pending;
        final long seq = pendingSeq;
        pending = null;
        if (task == null) {
            writing = false;
            return;
        }
        try {
            executor.execute(new Runnable() {
                @Override public void run() {
                    try {
                        synchronized (ProgressCoalescer.this) {
                            if (seq <= lastWrittenSeq) return;
                            lastWrittenSeq = seq;
                        }
                        task.run();
                    } finally {
                        synchronized (ProgressCoalescer.this) {
                            if (pending != null) {
                                dispatchLocked();
                            } else {
                                writing = false;
                            }
                        }
                    }
                }
            });
        } catch (RuntimeException rejected) {

            if (pending == null) {
                pending = task;
                pendingSeq = seq;
            }
            writing = false;
        }
    }

    public synchronized boolean hasPending() {
        return pending != null || writing;
    }
}
