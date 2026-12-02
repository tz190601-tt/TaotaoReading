package com.taotao.reading.reader;

/** 自动阅读的固定速度档位与循环策略（纯 JVM）。 */
public final class AutoReadPolicy {
    private static final long[] INTERVALS_MS = {12000L, 8000L, 5000L};
    private static final String[] LABELS = {"慢", "标准", "快"};

    private AutoReadPolicy() {}

    public static long intervalMs(int speedIndex) {
        return INTERVALS_MS[clamp(speedIndex)];
    }

    public static String label(int speedIndex) {
        return LABELS[clamp(speedIndex)];
    }

    public static int nextSpeed(int speedIndex) {
        return (clamp(speedIndex) + 1) % LABELS.length;
    }

    public static int clamp(int speedIndex) {
        return speedIndex < 0 || speedIndex >= INTERVALS_MS.length ? 1 : speedIndex;
    }
}
