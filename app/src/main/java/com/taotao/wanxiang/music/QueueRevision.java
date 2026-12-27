package com.taotao.wanxiang.music;

import java.util.ArrayList;
import java.util.AbstractList;
import java.util.List;

final class QueueRevision {
    static final class Snapshot extends AbstractList<Long> implements java.util.RandomAccess {
        private final List<Long> ids;

        private Snapshot(List<Long> ids) {
            this.ids = new ArrayList<>(ids);
        }

        @Override public Long get(int index) {
            return ids.get(index);
        }

        @Override public int size() {
            return ids.size();
        }
    }

    private long orderVersion;
    private long metadataVersion;
    private long copiedAt = -1;
    private List<Long> snapshot;

    void orderChanged() {
        orderVersion++;
    }

    void metadataChanged() {
        metadataVersion++;
    }

    long order() {
        return orderVersion;
    }

    long version() {
        return orderVersion + metadataVersion;
    }

    List<Long> snapshot(List<Long> ids) {
        if (orderVersion != copiedAt) {
            snapshot = new Snapshot(ids);
            copiedAt = orderVersion;
        }
        return snapshot;
    }
}
