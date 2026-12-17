package com.taotao.wanxiang.reader;

public final class GlPollPolicy {

    public static final long FAST_MS = 120L;
    public static final long SLOW_MS = 600L;

    public static final int IDLE_ROUNDS_TO_SLOW = 10;

    private int idleRounds;

    public long onPoll(boolean changed) {
        if (changed) {
            idleRounds = 0;
            return FAST_MS;
        }
        if (idleRounds < IDLE_ROUNDS_TO_SLOW) idleRounds++;
        return idleRounds >= IDLE_ROUNDS_TO_SLOW ? SLOW_MS : FAST_MS;
    }

    public void onInteraction() {
        idleRounds = 0;
    }

    public long currentIntervalMs() {
        return idleRounds >= IDLE_ROUNDS_TO_SLOW ? SLOW_MS : FAST_MS;
    }

    public static boolean shouldPoll(boolean glActive, boolean menuVisible, boolean alive) {
        return glActive && !menuVisible && alive;
    }
}
