package com.taotao.wanxiang.video;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public final class CmsPagesTest {
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    private static CmsResult page(int n, int last, String id, String name) {
        CmsResult r = new CmsResult();
        r.page = n;
        r.pageCount = last;
        VodItem item = new VodItem();
        item.typeId = id;
        item.typeName = name;
        r.items.add(item);
        return r;
    }

    public static void main(String[] args) throws Exception {
        CmsCategory parent = new CmsCategory("10", "0", "成人");
        List<CmsCategory> home = Collections.singletonList(parent);
        AtomicInteger requests = new AtomicInteger();
        CmsResult hit = CmsPages.read(1, home, n -> {
            requests.incrementAndGet();
            return page(n, 5, n == 1 ? "10" : "20", "");
        }, () -> true);
        check(hit.page == 2 && hit.hasMore() && hit.items.size() == 1 && requests.get() == 2, "filtered first page");
        requests.set(0);
        CmsPages.Request empty = n -> {
            requests.incrementAndGet();
            return page(n, 5, "20", "成人");
        };
        CmsResult first = CmsPages.read(1, home, empty, () -> true);
        check(first.page == 3 && first.hasMore() && first.items.isEmpty() && requests.get() == 3, "budget");
        CmsResult end = CmsPages.read(first.page + 1, home, empty, () -> true);
        check(end.page == 5 && !end.hasMore() && end.items.isEmpty() && requests.get() == 5, "empty last");
        CmsResult repeat = CmsPages.read(2, home, n -> page(1, 99, "20", ""), () -> true);
        check(!repeat.hasMore() && repeat.items.isEmpty(), "repeated page");
        check(CmsPages.read(1, home, empty, () -> false) == null && requests.get() == 5, "stale before fetch");
        check(CmsPages.read(1, home, empty, () -> requests.get() == 5) == null && requests.get() == 6, "stale response");
        CmsResult child = page(1, 1, "12", "");
        child.categories.add(new CmsCategory("12", "11", "子类"));
        child.categories.add(new CmsCategory("11", "10", "分类"));
        check(CmsPages.visible(home, child).isEmpty() && parent.children.isEmpty(), "split category tree");
        check(CmsPages.visible(Collections.emptyList(), child).size() == 1, "no cross-site state");
        VideoSite a = new VideoSite();
        VideoSite b = new VideoSite();
        a.key = b.key = "shared";
        b.configId = 2;
        a.header.put("Accept", "json");
        a.header.put("User-Agent", "test");
        CmsPages.remember(a, home, CmsPages.revision());
        a.header.clear();
        a.header.put("User-Agent", "test");
        a.header.put("Accept", "json");
        check(CmsPages.cached(a) != null, "equivalent header order");
        a.searchable = false;
        check(CmsPages.cached(a) == null, "search configuration change");
        a.searchable = true;
        a.filterable = false;
        check(CmsPages.cached(a) == null, "filter configuration change");
        a.filterable = true;
        a.timeoutMs++;
        check(CmsPages.cached(a) == null, "timeout change");
        a.timeoutMs--;
        a.categories = Collections.singletonList("films");
        check(CmsPages.cached(a) == null, "categories change");
        a.categories = null;
        check(CmsPages.cached(b) == null, "config isolation");
        CmsPages.cached(a).clear();
        check(CmsPages.visible(CmsPages.cached(a), child).isEmpty(), "immutable category snapshot");
        long previous = CmsPages.revision();
        CmsPages.invalidate();
        CmsPages.remember(a, home, previous);
        check(CmsPages.cached(a) == null, "late category response");
        System.out.println("ok - shared CMS filtering, cancellation and pagination");
    }
}
