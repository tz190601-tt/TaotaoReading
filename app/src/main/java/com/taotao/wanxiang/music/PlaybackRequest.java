package com.taotao.wanxiang.music;

final class PlaybackRequest {
    private long generation;
    private boolean resolving;
    private boolean play;
    private long start;

    long begin(long position, boolean autoplay) {
        resolving = true;
        play = autoplay;
        start = Math.max(0, position);
        return ++generation;
    }

    void cancel() {
        generation++;
        resolving = false;
        play = false;
        start = 0;
    }

    boolean complete(long request) {
        if (!resolving || request != generation) return false;
        resolving = false;
        return true;
    }

    void setPlaying(boolean value) {
        play = value;
    }

    boolean resolving() {
        return resolving;
    }

    boolean wantsPlay() {
        return play;
    }

    long position(long pendingSeek, long playerPosition) {
        if (pendingSeek >= 0) return pendingSeek;
        return resolving ? start : Math.max(0, playerPosition);
    }
}
