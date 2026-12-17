package com.taotao.wanxiang.source;

public final class SourceHealth {

    public enum Status { UNKNOWN, OK, SLOW, DEAD }

    public static final int CODE_UNKNOWN = 0;

    public static final int CODE_OK = 1;

    public static final int CODE_SLOW = 2;

    public static final int CODE_DEAD = 3;

    public static final long SLOW_THRESHOLD_MS = 3000L;

    private SourceHealth() {
    }

    public static Status classify(boolean responded, long elapsedMs) {
        if (!responded) {
            return Status.DEAD;
        }
        return elapsedMs > SLOW_THRESHOLD_MS ? Status.SLOW : Status.OK;
    }

    public static boolean shouldSkipForSearch(Status status) {
        return status == Status.DEAD;
    }

    public static Status statusFromCode(int code) {
        switch (code) {
            case CODE_OK:
                return Status.OK;
            case CODE_SLOW:
                return Status.SLOW;
            case CODE_DEAD:
                return Status.DEAD;
            default:
                return Status.UNKNOWN;
        }
    }

    public static int codeOf(Status status) {
        if (status == null) {
            return CODE_UNKNOWN;
        }
        switch (status) {
            case OK:
                return CODE_OK;
            case SLOW:
                return CODE_SLOW;
            case DEAD:
                return CODE_DEAD;
            default:
                return CODE_UNKNOWN;
        }
    }
}
