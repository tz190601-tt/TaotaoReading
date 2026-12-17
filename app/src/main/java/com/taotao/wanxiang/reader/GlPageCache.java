package com.taotao.wanxiang.reader;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class GlPageCache<V> {

    public static final class Key {
        public final int chapterIndex;
        public final int pageIndex;
        public final int pageCount;
        public final long layoutStamp;
        public final int width;
        public final int height;

        public Key(int chapterIndex, int pageIndex, int pageCount,
                   long layoutStamp, int width, int height) {
            this.chapterIndex = chapterIndex;
            this.pageIndex = pageIndex;
            this.pageCount = pageCount;
            this.layoutStamp = layoutStamp;
            this.width = width;
            this.height = height;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Key)) return false;
            Key k = (Key) o;
            return chapterIndex == k.chapterIndex
                    && pageIndex == k.pageIndex
                    && pageCount == k.pageCount
                    && layoutStamp == k.layoutStamp
                    && width == k.width
                    && height == k.height;
        }

        @Override
        public int hashCode() {
            return Objects.hash(chapterIndex, pageIndex, pageCount,
                    layoutStamp, width, height);
        }
    }

    private static final class Entry<V> {
        Key key;
        Object owner;
        V value;
        long lastUsed;
    }

    private final int capacity;
    private final List<Entry<V>> entries = new ArrayList<>();
    private long seq;

    public GlPageCache(int capacity) {
        this.capacity = Math.max(1, capacity);
    }

    public synchronized V get(Key key, Object owner) {
        if (key == null) return null;
        for (Entry<V> e : entries) {
            if (e.key.equals(key) && (e.owner == null || e.owner == owner)) {
                e.owner = owner;
                e.lastUsed = ++seq;
                return e.value;
            }
        }
        return null;
    }

    public synchronized void put(Key key, Object owner, V value) {
        if (key == null || value == null) return;
        for (Entry<V> e : entries) {
            if (e.key.equals(key) && e.owner == owner) {
                e.value = value;
                e.lastUsed = ++seq;
                return;
            }
        }
        Entry<V> e = new Entry<>();
        e.key = key;
        e.owner = owner;
        e.value = value;
        e.lastUsed = ++seq;
        entries.add(e);
        while (entries.size() > capacity) {
            Entry<V> lru = null;
            for (Entry<V> c : entries) {
                if (c != e && (lru == null || c.lastUsed < lru.lastUsed)) {
                    lru = c;
                }
            }
            if (lru == null) break;
            entries.remove(lru);
        }
    }

    public synchronized void invalidateAll() {
        entries.clear();
    }

    public synchronized int size() {
        return entries.size();
    }

    public static long layoutStamp(float fontSizeSp, float lineSpacing, int marginDp,
                                   boolean paragraphSpacing, int theme, int fontFamily,
                                   boolean eyeCare, int bgColor, int topInsetPx,
                                   String chapterTitle) {
        long h = 1125899906842597L;
        h = h * 31 + Float.floatToIntBits(fontSizeSp);
        h = h * 31 + Float.floatToIntBits(lineSpacing);
        h = h * 31 + marginDp;
        h = h * 31 + (paragraphSpacing ? 1 : 0);
        h = h * 31 + theme;
        h = h * 31 + fontFamily;
        h = h * 31 + (eyeCare ? 1 : 0);
        h = h * 31 + bgColor;
        h = h * 31 + topInsetPx;
        h = h * 31 + (chapterTitle == null ? 0 : chapterTitle.hashCode());
        return h;
    }
}
