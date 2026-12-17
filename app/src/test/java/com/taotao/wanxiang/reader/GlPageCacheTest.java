package com.taotao.wanxiang.reader;

public class GlPageCacheTest {

    private static int checks = 0;

    private static void eq(Object expected, Object actual, String msg) {
        checks++;
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(msg + " expected=" + expected + " actual=" + actual);
        }
    }

    private static GlPageCache.Key key(int chapter, int page, long stamp) {
        return new GlPageCache.Key(chapter, page, 10, stamp, 1080, 2400);
    }

    public static void main(String[] args) {
        Object pageA = new Object();
        Object pageB = new Object();
        long stamp = GlPageCache.layoutStamp(18f, 1.8f, 20, true, 0, 0, false,
                0xFFFFFFFF, 0, "第一章");

        GlPageCache<String> cache = new GlPageCache<>(2);
        eq(null, cache.get(key(0, 0, stamp), pageA), "miss empty");
        cache.put(key(0, 0, stamp), pageA, "bmp0");
        eq("bmp0", cache.get(key(0, 0, stamp), pageA), "hit same owner");
        eq(null, cache.get(key(0, 0, stamp), pageB), "no share across owners");
        eq(null, cache.get(key(0, 1, stamp), pageA), "miss other page");
        eq(null, cache.get(key(1, 0, stamp), pageA), "miss other chapter");

        long stamp2 = GlPageCache.layoutStamp(20f, 1.8f, 20, true, 0, 0, false,
                0xFFFFFFFF, 0, "第一章");
        eq(true, stamp != stamp2, "font size changes stamp");
        eq(null, cache.get(key(0, 0, stamp2), pageA), "layout change misses");

        long stampTheme = GlPageCache.layoutStamp(18f, 1.8f, 20, true, 4, 0, false,
                0xFF121212, 0, "第一章");
        eq(true, stamp != stampTheme, "theme changes stamp");
        long stampTitle = GlPageCache.layoutStamp(18f, 1.8f, 20, true, 0, 0, false,
                0xFFFFFFFF, 0, "第二章");
        eq(true, stamp != stampTitle, "title changes stamp");
        eq(stamp, GlPageCache.layoutStamp(18f, 1.8f, 20, true, 0, 0, false,
                0xFFFFFFFF, 0, "第一章"), "stamp deterministic");

        cache.put(key(0, 1, stamp), pageA, "bmp1");
        eq(2, cache.size(), "two slots full");
        eq("bmp0", cache.get(key(0, 0, stamp), pageA), "touch bmp0");
        cache.put(key(0, 2, stamp), pageB, "bmp2");
        eq(2, cache.size(), "capacity held");
        eq(null, cache.get(key(0, 1, stamp), pageA), "lru evicted");
        eq("bmp0", cache.get(key(0, 0, stamp), pageA), "recent kept");
        eq("bmp2", cache.get(key(0, 2, stamp), pageB), "new kept");

        cache.put(key(0, 2, stamp), pageB, "bmp2b");
        eq(2, cache.size(), "same key owner replaces");
        eq("bmp2b", cache.get(key(0, 2, stamp), pageB), "replaced value");

        cache.invalidateAll();
        eq(0, cache.size(), "invalidate clears");
        eq(null, cache.get(key(0, 0, stamp), pageA), "miss after invalidate");

        GlPageCache.Key sized = new GlPageCache.Key(0, 0, 10, stamp, 720, 1280);
        eq(false, sized.equals(key(0, 0, stamp)), "size in key");
        GlPageCache.Key counted = new GlPageCache.Key(0, 0, 11, stamp, 1080, 2400);
        eq(false, counted.equals(key(0, 0, stamp)), "page count in key");

        System.out.println("GlPageCacheTest ALL OK (" + checks + " checks)");
    }
}
