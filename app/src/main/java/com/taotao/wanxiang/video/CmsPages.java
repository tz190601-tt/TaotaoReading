package com.taotao.wanxiang.video;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

public final class CmsPages {
    private static final int LIMIT = 3;
    private static final Map<String, Entry> cache = new LinkedHashMap<>(32, 0.75f, true);
    private static long revision;

    private static final class Entry {
        final long expires = System.nanoTime() + 300_000_000_000L;
        final List<CmsCategory> categories;

        Entry(List<CmsCategory> categories) {
            this.categories = copy(categories);
        }
    }

    interface Request {
        CmsResult fetch(int page) throws VideoException;
    }

    private CmsPages() {}

    public static synchronized void invalidate() {
        cache.clear();
        revision++;
    }

    static synchronized long revision() {
        return revision;
    }

    static String key(VideoSite site) {
        return BuiltinRemovalLogic.siteSignature(Collections.singletonList(site));
    }

    private static List<CmsCategory> copy(List<CmsCategory> source) {
        List<CmsCategory> list = new ArrayList<>(source.size());
        for (CmsCategory c : source) {
            if (c != null) list.add(new CmsCategory(c.id, c.pid, c.name));
        }
        return list;
    }

    static synchronized void remember(VideoSite site, List<CmsCategory> categories, long expected) {
        if (expected != revision) return;
        cache.put(key(site), new Entry(categories));
        if (cache.size() > 32) cache.remove(cache.keySet().iterator().next());
    }

    static synchronized List<CmsCategory> cached(VideoSite site) {
        Entry entry = cache.get(key(site));
        return entry == null || System.nanoTime() - entry.expires >= 0 ? null : copy(entry.categories);
    }

    private static void index(List<CmsCategory> categories, Map<String, List<String>> children,
                              Set<String> blocked) {
        for (CmsCategory c : categories) {
            if (c == null || c.id == null || c.id.isEmpty()) continue;
            if (CmsCategory.isBlockedName(c.name)) blocked.add(c.id);
            if (c.pid != null && !c.pid.isEmpty() && !"0".equals(c.pid)) {
                children.computeIfAbsent(c.pid, k -> new ArrayList<>()).add(c.id);
            }
        }
    }

    static List<VodItem> visible(List<CmsCategory> home, CmsResult result) {
        Map<String, List<String>> children = new HashMap<>();
        Set<String> blocked = new HashSet<>();
        index(home, children, blocked);
        index(result.categories, children, blocked);
        ArrayDeque<String> pending = new ArrayDeque<>(blocked);
        while (!pending.isEmpty()) {
            List<String> ids = children.get(pending.removeFirst());
            if (ids == null) continue;
            for (String id : ids) {
                if (blocked.add(id)) pending.addLast(id);
            }
        }
        return CmsCategory.filterBlockedItems(result.items, blocked);
    }

    static CmsResult read(int start, List<CmsCategory> home, Request request,
                          BooleanSupplier active) throws VideoException {
        int page = Math.max(1, start);
        for (int i = 0; i < LIMIT; i++) {
            if (!active.getAsBoolean()) return null;
            CmsResult raw = request.fetch(page);
            if (!active.getAsBoolean()) return null;
            CmsResult result = new CmsResult();
            result.page = page;
            result.pageCount = raw.page != page ? page : Math.max(page, raw.pageCount);
            result.total = raw.total;
            if (raw.page == page || page == 1) result.items.addAll(visible(home, raw));
            if (!result.items.isEmpty() || !result.hasMore() || i + 1 == LIMIT) return result;
            page++;
        }
        return null;
    }

    public static CmsResult load(CmsClient client, VideoSite site, String keyword, String leaf,
                                 int page, BooleanSupplier active) throws VideoException {
        long version = revision();
        List<CmsCategory> home = cached(site);
        if (!active.getAsBoolean()) return null;
        if (home == null) {
            try {
                home = client.home(site).categories;
                remember(site, home, version);
            } catch (VideoException unavailable) {
                home = Collections.emptyList();
            }
        }
        return read(page, home, p -> keyword == null
                ? client.listByCategory(site, leaf, p) : client.search(site, keyword, p), active);
    }
}
