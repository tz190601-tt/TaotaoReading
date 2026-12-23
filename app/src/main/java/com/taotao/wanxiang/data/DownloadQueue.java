package com.taotao.wanxiang.data;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public final class DownloadQueue<T> {

    public static final int MAX_QUEUED = 20;

    public enum Enqueue { QUEUED, DUPLICATE, FULL }

    private final Deque<Long> ids = new ArrayDeque<Long>();
    private final Deque<T> items = new ArrayDeque<T>();

    public Enqueue enqueue(long id, T item) {
        if (item == null || ids.contains(id)) {
            return Enqueue.DUPLICATE;
        }
        if (ids.size() >= MAX_QUEUED) {
            return Enqueue.FULL;
        }
        ids.addLast(id);
        items.addLast(item);
        return Enqueue.QUEUED;
    }

    public T poll() {
        if (ids.isEmpty()) {
            return null;
        }
        ids.pollFirst();
        return items.pollFirst();
    }

    public boolean remove(long id) {
        if (!ids.contains(id)) {
            return false;
        }
        List<Long> keptIds = new ArrayList<Long>();
        List<T> keptItems = new ArrayList<T>();
        while (!ids.isEmpty()) {
            long cur = ids.pollFirst();
            T item = items.pollFirst();
            if (cur != id) {
                keptIds.add(cur);
                keptItems.add(item);
            }
        }
        ids.addAll(keptIds);
        items.addAll(keptItems);
        return true;
    }

    public int positionOf(long id) {
        int pos = 1;
        for (Long cur : ids) {
            if (cur == id) {
                return pos;
            }
            pos++;
        }
        return -1;
    }

    public boolean contains(long id) {
        return ids.contains(id);
    }

    public int size() {
        return ids.size();
    }

    public boolean isEmpty() {
        return ids.isEmpty();
    }

    public void clear() {
        ids.clear();
        items.clear();
    }
}
