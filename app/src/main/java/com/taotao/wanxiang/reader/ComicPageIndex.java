package com.taotao.wanxiang.reader;

final class ComicPageIndex {
    private final long[] tree;

    ComicPageIndex(int count) {
        tree = new long[count + 1];
    }

    void changeHeight(int page, int delta) {
        if (page < 0 || page >= tree.length - 1) throw new IndexOutOfBoundsException();
        for (int i = page + 1; i < tree.length; i += i & -i) tree[i] += delta;
    }

    int top(int page) {
        long height = 0;
        for (int i = page; i > 0; i -= i & -i) height += tree[i];
        return (int) Math.min(Integer.MAX_VALUE, height);
    }

    int pageAt(long pixel) {
        int pos = 0;
        for (int step = Integer.highestOneBit(tree.length - 1); step > 0; step >>= 1) {
            int next = pos + step;
            if (next < tree.length && tree[next] <= pixel) {
                pos = next;
                pixel -= tree[next];
            }
        }
        return Math.max(0, Math.min(pos, tree.length - 2));
    }
}
