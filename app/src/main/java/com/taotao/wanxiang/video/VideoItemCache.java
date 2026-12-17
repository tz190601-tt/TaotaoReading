package com.taotao.wanxiang.video;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

public final class VideoItemCache {

    private static final int MAX = 64;
    private static final long MAX_BYTES = 4L * 1024 * 1024;
    private static final Map<String, VodItem> CACHE =
            new LinkedHashMap<String, VodItem>(MAX, 0.75f, true);
    private static long totalBytes;

    private VideoItemCache() {
    }

    public static synchronized void put(String siteKey, VodItem item) {
        if (siteKey == null || item == null || item.id == null || item.id.isEmpty()) {
            return;
        }
        String cacheKey = siteKey + "\u0001" + item.id;
        VodItem old = CACHE.remove(cacheKey);
        if (old != null) {
            totalBytes -= sizeOf(old);
        }
        CACHE.put(cacheKey, item);
        totalBytes += sizeOf(item);
        Iterator<Map.Entry<String, VodItem>> it = CACHE.entrySet().iterator();
        while ((CACHE.size() > MAX || totalBytes > MAX_BYTES)
                && CACHE.size() > 1 && it.hasNext()) {
            Map.Entry<String, VodItem> eldest = it.next();
            totalBytes -= sizeOf(eldest.getValue());
            it.remove();
        }
    }

    public static synchronized VodItem get(String siteKey, String vodId) {
        if (siteKey == null || vodId == null) {
            return null;
        }
        return CACHE.get(siteKey + "\u0001" + vodId);
    }

    public static synchronized void clear() {
        CACHE.clear();
        totalBytes = 0;
    }

    private static long sizeOf(VodItem item) {
        long chars = len(item.id) + len(item.name) + len(item.pic) + len(item.remarks)
                + len(item.year) + len(item.area) + len(item.lang) + len(item.actor)
                + len(item.director) + len(item.content) + len(item.typeId)
                + len(item.typeName) + len(item.playFrom) + len(item.playUrl);
        if (item.rawLines != null) {
            for (VodItem.RawLine line : item.rawLines) {
                if (line != null) {
                    chars += len(line.name) + len(line.episodes);
                }
            }
        }
        return chars * 2 + 512;
    }

    private static long len(String s) {
        return s == null ? 0 : s.length();
    }
}
