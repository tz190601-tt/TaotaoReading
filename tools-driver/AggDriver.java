import com.taotao.reading.source.BookSource;
import com.taotao.reading.source.ExploreAggregate;
import com.taotao.reading.source.ExploreCategories;
import com.taotao.reading.source.SearchBook;
import com.taotao.reading.source.SourceEngine;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * v2.3.17 分类聚合离线验证驱动（不进 APK）：
 * 1) 对书源包全部启用源预解析 exploreKinds（静态/本地JS 并发 4，
 *    含网络 JS 串行），统计覆盖率与统一分类覆盖；
 * 2) 实测一个统一分类的聚合抓取合并（参数指定，默认漫画「热血」）。
 * 用法: AggDriver <sources.json> [分类名] [comic|text]
 */
public final class AggDriver {
    public static void main(String[] args) throws Exception {
        String json = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8);
        String wantCat = args.length > 1 ? args[1] : "热血";
        boolean wantComic = args.length <= 2 || !"text".equals(args[2]);
        List<BookSource> all = BookSource.parseArray(json);
        List<BookSource> withExplore = new ArrayList<>();
        for (BookSource s : all) {
            if (s.exploreUrl != null && !s.exploreUrl.trim().isEmpty()) withExplore.add(s);
        }
        System.out.println("SOURCES total=" + all.size() + " withExplore=" + withExplore.size());

        List<BookSource> fast = new ArrayList<>();
        List<BookSource> netJs = new ArrayList<>();
        for (BookSource s : withExplore) {
            (ExploreCategories.kindsJsMayUseNetwork(s) ? netJs : fast).add(s);
        }
        System.out.println("PHASE fast=" + fast.size() + " netJs=" + netJs.size());
        for (BookSource s : netJs) System.out.println("  NETJS " + s.bookSourceName);

        long t0 = System.currentTimeMillis();
        Map<String, List<SourceEngine.ExploreKind>> kindsByUrl = new TreeMap<>();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Future<?>> futs = new ArrayList<>();
        for (BookSource s : fast) {
            futs.add(pool.submit((Callable<Void>) () -> {
                long a = System.currentTimeMillis();
                List<SourceEngine.ExploreKind> kinds;
                try {
                    kinds = SourceEngine.exploreKinds(s);
                } catch (Throwable t) {
                    kinds = new ArrayList<>();
                    System.out.println("  KINDS_ERR " + s.bookSourceName + " " + t);
                }
                synchronized (kindsByUrl) {
                    kindsByUrl.put(s.bookSourceUrl, kinds);
                }
                long ms = System.currentTimeMillis() - a;
                if (ms > 1000) System.out.println("  SLOW " + s.bookSourceName + " " + ms + "ms kinds=" + kinds.size());
                return null;
            }));
        }
        for (Future<?> f : futs) {
            try { f.get(60, TimeUnit.SECONDS); } catch (Exception e) { System.out.println("  FUTURE_ERR " + e); }
        }
        pool.shutdownNow();
        long phase1Ms = System.currentTimeMillis() - t0;
        int phase1Ok = 0;
        for (BookSource s : fast) {
            List<SourceEngine.ExploreKind> k = kindsByUrl.get(s.bookSourceUrl);
            if (k != null && !k.isEmpty()) phase1Ok++;
        }
        System.out.println("PHASE1 done ms=" + phase1Ms + " ok=" + phase1Ok + "/" + fast.size());

        long t1 = System.currentTimeMillis();
        int netOk = 0;
        for (BookSource s : netJs) {
            long a = System.currentTimeMillis();
            List<SourceEngine.ExploreKind> kinds;
            try {
                kinds = SourceEngine.exploreKinds(s);
            } catch (Throwable t) {
                kinds = new ArrayList<>();
                System.out.println("  NETJS_ERR " + s.bookSourceName + " " + t);
            }
            kindsByUrl.put(s.bookSourceUrl, kinds);
            if (!kinds.isEmpty()) netOk++;
            System.out.println("  NETJS_DONE " + s.bookSourceName + " kinds=" + kinds.size()
                    + " ms=" + (System.currentTimeMillis() - a));
        }
        System.out.println("PHASE2 done ms=" + (System.currentTimeMillis() - t1) + " ok=" + netOk + "/" + netJs.size());

        List<ExploreCategories.SourceKinds> sks = new ArrayList<>();
        int parsed = 0, empty = 0;
        for (BookSource s : withExplore) {
            List<SourceEngine.ExploreKind> k = kindsByUrl.get(s.bookSourceUrl);
            if (k == null) k = new ArrayList<>();
            if (k.isEmpty()) { empty++; System.out.println("  EMPTY_KINDS " + s.bookSourceName); }
            else parsed++;
            sks.add(new ExploreCategories.SourceKinds(s, k));
        }
        for (BookSource s2 : withExplore) { List<SourceEngine.ExploreKind> k2 = kindsByUrl.get(s2.bookSourceUrl); System.out.println("  KINDS_COUNT " + s2.bookSourceName + " " + (k2==null?0:k2.size())); }
        System.out.println("COVERAGE parsed=" + parsed + "/" + withExplore.size() + " empty=" + empty);

        // 未映射标题清单（归「其他」的原始叫法）
        Map<String, Integer> unmapped = new TreeMap<>();
        for (ExploreCategories.SourceKinds sk : sks) {
            for (SourceEngine.ExploreKind k : sk.kinds) {
                if (ExploreCategories.mapTitle(k.title, sk.source.isComic()).isEmpty()) {
                    unmapped.merge(k.title, 1, Integer::sum);
                }
            }
        }
        System.out.println("UNMAPPED titles=" + unmapped.size());
        unmapped.entrySet().stream()
                .sorted((a, b) -> b.getValue() - a.getValue())
                .limit(40)
                .forEach(e -> System.out.println("  UNMAPPED " + e.getKey() + " x" + e.getValue()));

        List<ExploreCategories.Category> cats = ExploreCategories.build(sks);
        ExploreCategories.Category target = null;
        for (ExploreCategories.Category c : cats) {
            System.out.println("CAT " + (c.sort ? "排序" : (c.comic ? "漫画" : "文字"))
                    + " " + c.displayName() + " sources=" + c.sourceCount());
            if (c.name.equals(wantCat) && c.comic == wantComic && !c.sort) target = c;
        }
        if (target == null) {
            System.out.println("TARGET_NOT_FOUND " + wantCat);
            return;
        }
        // 聚合抓取实测：目标分类全部源第 1 页并发 6，合并去重
        System.out.println("AGG_FETCH " + target.displayName() + " entries=" + target.entries.size());
        ExploreAggregate.Pager pager = new ExploreAggregate.Pager(target.entries);
        List<SearchBook> results = new ArrayList<>();
        Map<String, Integer> index = ExploreAggregate.newIndex();
        ExecutorService fetchPool = Executors.newFixedThreadPool(6);
        List<Future<Object[]>> ff = new ArrayList<>();
        long ft0 = System.currentTimeMillis();
        for (int idx : pager.roundIndices()) {
            ExploreCategories.Entry e = pager.entryAt(idx);
            ff.add(fetchPool.submit((Callable<Object[]>) () -> {
                long a = System.currentTimeMillis();
                try {
                    List<SearchBook> books = SourceEngine.explore(e.source, e.kind, 1);
                    return new Object[]{idx, books, null, System.currentTimeMillis() - a};
                } catch (Throwable t) {
                    return new Object[]{idx, null, String.valueOf(t), System.currentTimeMillis() - a};
                }
            }));
        }
        int rawTotal = 0;
        for (Future<Object[]> f : ff) {
            Object[] r;
            try {
                r = f.get(45, TimeUnit.SECONDS);
            } catch (Exception e) {
                System.out.println("  FETCH_TIMEOUT " + e);
                continue;
            }
            int idx = (Integer) r[0];
            @SuppressWarnings("unchecked")
            List<SearchBook> books = (List<SearchBook>) r[1];
            String err = (String) r[2];
            ExploreCategories.Entry e = pager.entryAt(idx);
            if (err != null) {
                pager.mark(idx, 0, true);
                System.out.println("  FETCH_ERR " + e.source.bookSourceName + " kind=" + e.kind.title
                        + " ms=" + r[3] + " " + (err.length() > 160 ? err.substring(0, 160) : err));
            } else {
                rawTotal += books.size();
                int added = ExploreAggregate.merge(results, index, books, null);
                pager.mark(idx, books.size(), false);
                System.out.println("  FETCH_OK " + e.source.bookSourceName + " kind=" + e.kind.title
                        + " books=" + books.size() + " added=" + added + " ms=" + r[3]);
            }
        }
        fetchPool.shutdownNow();
        System.out.println("AGG_RESULT raw=" + rawTotal + " merged=" + results.size()
                + " failed=" + pager.failedCount() + " emptied=" + pager.emptiedCount()
                + " active=" + pager.activeCount() + "/" + pager.total()
                + " ms=" + (System.currentTimeMillis() - ft0));
        for (int i = 0; i < Math.min(10, results.size()); i++) {
            SearchBook b = results.get(i);
            System.out.println("  BOOK " + b.name + " / " + b.author + " <" + b.sourceName + ">");
        }
    }
}
