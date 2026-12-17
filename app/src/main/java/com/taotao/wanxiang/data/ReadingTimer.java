package com.taotao.wanxiang.data;

import java.util.ArrayList;
import java.util.List;

public final class ReadingTimer {

    public static final long TEXT_IDLE_LIMIT_MS = 5 * 60 * 1000L;
    public static final long COMIC_IDLE_LIMIT_MS = 3 * 60 * 1000L;
    public static final long IDLE_GRACE_MS = 2 * 60 * 1000L;

    private final long idleLimitMs;
    private final long graceMs;
    private final List<long[]> pending = new ArrayList<>();

    private boolean running;
    private long openStartMs;
    private long lastInteractionMs;
    private long flushedUpToMs;

    public ReadingTimer(long idleLimitMs, long graceMs) {
        this.idleLimitMs = idleLimitMs;
        this.graceMs = graceMs;
    }

    public boolean isRunning() {
        return running;
    }

    public void start(long nowMs) {
        if (running) {
            return;
        }
        running = true;
        openStartMs = nowMs;
        lastInteractionMs = nowMs;
        flushedUpToMs = nowMs;
    }

    public void interaction(long nowMs) {
        if (!running) {
            return;
        }
        if (nowMs - lastInteractionMs > idleLimitMs) {
            long countedEnd = lastInteractionMs + graceMs;
            if (countedEnd > flushedUpToMs) {
                pending.add(new long[]{flushedUpToMs, countedEnd});
            }
            openStartMs = nowMs;
            flushedUpToMs = nowMs;
        }
        lastInteractionMs = nowMs;
    }

    public List<long[]> heartbeat(long nowMs) {
        List<long[]> out = drainPending();
        if (!running) {
            return out;
        }
        long horizon = Math.min(nowMs, lastInteractionMs + graceMs);
        if (horizon > flushedUpToMs) {
            out.add(new long[]{flushedUpToMs, horizon});
            flushedUpToMs = horizon;
        }
        return out;
    }

    public List<long[]> pause(long nowMs) {
        List<long[]> out = drainPending();
        if (!running) {
            return out;
        }
        running = false;
        long countedEnd = nowMs - lastInteractionMs > idleLimitMs
                ? lastInteractionMs + graceMs
                : nowMs;
        if (countedEnd > flushedUpToMs) {
            out.add(new long[]{flushedUpToMs, countedEnd});
        }
        flushedUpToMs = Math.max(flushedUpToMs, countedEnd);
        openStartMs = flushedUpToMs;
        return out;
    }

    private List<long[]> drainPending() {
        List<long[]> out = new ArrayList<>(pending);
        pending.clear();
        return out;
    }
}
