package com.taotao.wanxiang.reader;

public final class GlPageSync {

    public enum Action { NONE, PUSH_TO_GL, PULL_FROM_GL }

    private int synced = -1;

    public void reset() { synced = -1; }

    public int syncedIndex() { return synced; }

    private static int clamp(int idx, int pageCount) {
        if (idx < 0) return 0;
        if (idx > pageCount - 1) return pageCount - 1;
        return idx;
    }

    public Action decide(int glIndex, int readerIndex, int pageCount) {
        if (pageCount <= 0) return Action.NONE;
        int g = clamp(glIndex, pageCount);
        int r = clamp(readerIndex, pageCount);
        if (g == r) {
            synced = g;
            return Action.NONE;
        }
        if (synced < 0) {
            synced = r;
            return Action.PUSH_TO_GL;
        }
        boolean glMoved = g != synced;
        boolean readerMoved = r != synced;
        if (glMoved && !readerMoved) {
            synced = g;
            return Action.PULL_FROM_GL;
        }

        synced = r;
        return Action.PUSH_TO_GL;
    }

    public int targetIndex() { return synced; }
}
