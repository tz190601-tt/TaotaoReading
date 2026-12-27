package com.taotao.wanxiang.reader;

import java.util.Random;

public final class ComicPageIndexTest {
    public static void main(String[] args) {
        if (new ComicPageIndex(0).pageAt(0) != 0) throw new AssertionError("empty");
        Random rng = new Random(245);
        int[] heights = new int[500];
        ComicPageIndex index = new ComicPageIndex(heights.length);
        int total = 0;
        for (int i = 0; i < heights.length; i++) {
            heights[i] = 1 + rng.nextInt(2000);
            index.changeHeight(i, heights[i]);
            total += heights[i];
        }
        for (int i = 0; i < 10000; i++) {
            int page = rng.nextInt(heights.length);
            int height = 1 + rng.nextInt(5000);
            index.changeHeight(page, height - heights[page]);
            total += height - heights[page];
            heights[page] = height;
            int pixel = rng.nextInt(total);
            int expected = 0;
            int y = 0;
            while (y + heights[expected] <= pixel) y += heights[expected++];
            if (index.pageAt(pixel) != expected || index.top(expected) != y
                    || index.pageAt(y) != expected || index.top(heights.length) != total) {
                throw new AssertionError("page at " + pixel);
            }
        }
        if (index.pageAt(total) != heights.length - 1 || index.pageAt(-1) != 0) throw new AssertionError("edge");
        System.out.println("ComicPageIndexTest OK");
    }
}
