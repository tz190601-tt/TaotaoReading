package com.taotao.wanxiang.music;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

public final class AudioOwnership {

    public static final int OWNER_NONE = 0;
    public static final int OWNER_MUSIC = 1;
    public static final int OWNER_VIDEO = 2;
    public static final int OWNER_TTS = 3;

    private static final AtomicLong GENERATION = new AtomicLong(0);
    private static volatile int owner = OWNER_NONE;

    public interface Listener {
        void onOwnerChanged(int newOwner);
    }

    private static final CopyOnWriteArrayList<Listener> LISTENERS =
            new CopyOnWriteArrayList<>();

    public static void addListener(Listener listener) {
        if (listener != null && !LISTENERS.contains(listener)) LISTENERS.add(listener);
    }

    public static void removeListener(Listener listener) {
        LISTENERS.remove(listener);
    }

    private AudioOwnership() {}

    public static synchronized long claim(int newOwner) {
        owner = newOwner;
        long generation = GENERATION.incrementAndGet();
        for (Listener listener : LISTENERS) {
            try {
                listener.onOwnerChanged(newOwner);
            } catch (Exception ignored) {
            }
        }
        return generation;
    }

    public static synchronized void release(int expectedOwner) {
        if (owner == expectedOwner) {
            owner = OWNER_NONE;
            GENERATION.incrementAndGet();
        }
    }

    public static int owner() {
        return owner;
    }

    public static long generation() {
        return GENERATION.get();
    }

    public static boolean isCurrent(int expectedOwner, long generation) {
        return owner == expectedOwner && GENERATION.get() == generation;
    }
}
