package com.taotao.reading.source;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 发现页分类聚合的纯逻辑（v2.3.17）：把各书源五花八门的发现分类名
 * （「玄幻小说 / 玄幻奇幻 / 东方玄幻」「都市小说 / 现代都市」……）
 * 归并到一套统一分类，供发现页按「题材」而不是按「源站」展示。
 *
 * <p>口径：</p>
 * <ul>
 *   <li>一个源分类可归属多个统一分类：复合名拆开算（「历史军事」
 *       → 历史 + 军事；「完本-青春校园」→ 完结（排序）+ 校园；
 *       「玄幻奇幻」→ 玄幻 + 奇幻）。同一源在同一统一分类下只保留
 *       一条入口（优先标题与分类名完全一致的那条），避免聚合抓取
 *       时同源重复请求。</li>
 *   <li>排序型分类（热门 / 最新 / 完结 / 推荐 / 连载 / 全部）与题材
 *       分类分开归并，发现页单独成行；文字与漫画各自聚合，绝不混排。</li>
 *   <li>映射不上的分类名（地区、男频/女频、源站独有叫法等）不丢弃，
 *       归入同类型的「其他」聚合；精确入口仍在「按源浏览」里。</li>
 *   <li>只有一个源支撑的题材分类不单独出 chip，其入口并入「其他」，
 *       避免发现页被一排单源冷门分类占满；排序型入口不受此限。</li>
 * </ul>
 *
 * 本类零 Android 依赖，可 JVM 自测；抓取与渲染在 ui.DiscoverPage。
 */
public final class ExploreCategories {

    private ExploreCategories() {
    }

    /** 统一分类的展示顺序（文字题材）。未列出的按覆盖源数降序排在其后。 */
    static final String[] TEXT_ORDER = {
            "玄幻", "仙侠", "都市", "言情", "历史", "军事", "科幻", "游戏",
            "悬疑", "灵异", "武侠", "奇幻", "校园", "现实", "同人", "二次元",
            "体育", "短篇", "穿越", "重生", "末世", "系统", "其他"
    };

    /** 统一分类的展示顺序（漫画题材）。 */
    static final String[] COMIC_ORDER = {
            "热血", "恋爱", "悬疑", "搞笑", "冒险", "动作", "恐怖", "古风",
            "校园", "玄幻", "武侠", "科幻", "都市", "历史", "战争", "竞技",
            "修真", "奇幻", "穿越", "霸总", "后宫", "耽美", "百合", "机战",
            "神魔", "运动", "生活", "异能", "游戏", "真人", "重生", "末世", "系统", "其他"
    };

    /** 排序型入口的展示顺序。 */
    static final String[] SORT_ORDER = {"热门", "最新", "完结", "推荐", "连载", "全部"};

    public static final String OTHER = "其他";

    /** 一个源的一条分类入口（聚合抓取的最小单位）。 */
    public static final class Entry {
        public final BookSource source;
        public final SourceEngine.ExploreKind kind;

        public Entry(BookSource source, SourceEngine.ExploreKind kind) {
            this.source = source;
            this.kind = kind;
        }
    }

    /** 某个源的全部发现分类（预解析产物，喂给 {@link #build}）。 */
    public static final class SourceKinds {
        public final BookSource source;
        public final List<SourceEngine.ExploreKind> kinds;

        public SourceKinds(BookSource source, List<SourceEngine.ExploreKind> kinds) {
            this.source = source;
            this.kinds = kinds == null
                    ? new ArrayList<SourceEngine.ExploreKind>() : kinds;
        }
    }

    /** 一个统一分类：名称 + 类型（文字/漫画）+ 是否排序型 + 支撑它的源入口。 */
    public static final class Category {
        public final String name;
        public final boolean comic;
        public final boolean sort;
        public final List<Entry> entries = new ArrayList<>();

        Category(String name, boolean comic, boolean sort) {
            this.name = name;
            this.comic = comic;
            this.sort = sort;
        }

        /** chip / 状态文案用的展示名：排序型带类型后缀（热门小说 / 完结漫画）。 */
        public String displayName() {
            return sort ? name + (comic ? "漫画" : "小说") : name;
        }

        /** 支撑源数（entries 已按源去重，即条数）。 */
        public int sourceCount() {
            return entries.size();
        }
    }

    // ------------------------------------------------------------------
    // 分类名映射
    // ------------------------------------------------------------------

    /**
     * 标题归一化：只保留汉字/字母/数字（剥 emoji、装饰符号、空白），
     * 去掉引擎同名消歧的「（2）」尾巴与「小说/漫画/分类」等无信息后缀。
     * 「完本-青春校园」→「完本青春校园」，后续靠关键词包含匹配拆解。
     */
    public static String normalizeTitle(String title) {
        if (title == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(title.length());
        for (int i = 0; i < title.length(); i++) {
            char c = title.charAt(i);
            if ((c >= '一' && c <= '鿿') || (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) {
                sb.append(Character.toLowerCase(c));
            }
        }
        String s = sb.toString();
        // 同名消歧尾巴：「玄幻（2）」归一化后是「玄幻2」，剥尾随数字
        int end = s.length();
        while (end > 0 && s.charAt(end - 1) >= '0' && s.charAt(end - 1) <= '9') {
            end--;
        }
        // 纯数字标题（如年份榜）不剥，留给未映射处理
        if (end > 0) {
            s = s.substring(0, end);
        }
        String[] suffixes = {"小说", "漫画", "分类", "专区", "频道", "书库", "类"};
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String suf : suffixes) {
                if (s.length() > suf.length() && s.endsWith(suf)) {
                    s = s.substring(0, s.length() - suf.length());
                    changed = true;
                }
            }
        }
        return s;
    }

    /** 排序型关键词 → 统一排序名。命中任一即归属（可与题材同时命中）。 */
    private static final String[][] SORT_KEYWORDS = {
            {"热门", "热门"}, {"人气", "热门"}, {"排行", "热门"}, {"榜单", "热门"},
            {"点击", "热门"}, {"畅销", "热门"}, {"月票", "热门"}, {"热销", "热门"},
            {"最热", "热门"}, {"火爆", "热门"}, {"收藏榜", "热门"}, {"订阅榜", "热门"},
            {"最新", "最新"}, {"更新", "最新"}, {"新书", "最新"}, {"最近", "最新"},
            {"完结", "完结"}, {"完本", "完结"},
            {"推荐", "推荐"}, {"精选", "推荐"},
            {"连载", "连载"},
            {"全部", "全部"}, {"所有", "全部"},
    };

    /**
     * 题材关键词 → 统一题材名（文字）。顺序即优先级：长词在前，
     * 避免「都市言情」先被「都市」吃掉言情——实际上多归属允许两者
     * 都命中，顺序只影响结果集合的迭代次序，不影响归属本身。
     */
    private static final String[][] TEXT_KEYWORDS = {
            {"玄幻", "玄幻"}, {"仙侠", "仙侠"}, {"修真", "仙侠"}, {"修仙", "仙侠"},
            {"都市", "都市"}, {"言情", "言情"}, {"历史", "历史"}, {"军事", "军事"},
            {"科幻", "科幻"}, {"游戏", "游戏"}, {"网游", "游戏"},
            {"悬疑", "悬疑"}, {"推理", "悬疑"}, {"灵异", "灵异"}, {"惊悚", "灵异"},
            {"恐怖", "灵异"}, {"武侠", "武侠"}, {"奇幻", "奇幻"}, {"魔法", "奇幻"},
            {"校园", "校园"}, {"青春", "校园"}, {"现实", "现实"}, {"同人", "同人"},
            {"二次元", "二次元"}, {"体育", "体育"}, {"竞技", "体育"},
            {"短篇", "短篇"}, {"穿越", "穿越"}, {"重生", "重生"}, {"末世", "末世"},
            {"系统", "系统"}, {"异能", "都市"}, {"超能", "都市"},
    };

    /** 题材关键词 → 统一题材名（漫画）。 */
    private static final String[][] COMIC_KEYWORDS = {
            {"热血", "热血"}, {"恋爱", "恋爱"}, {"爱情", "恋爱"}, {"言情", "恋爱"},
            {"悬疑", "悬疑"}, {"推理", "悬疑"}, {"搞笑", "搞笑"}, {"喜剧", "搞笑"},
            {"幽默", "搞笑"}, {"冒险", "冒险"}, {"动作", "动作"}, {"格斗", "动作"},
            {"恐怖", "恐怖"}, {"惊悚", "恐怖"}, {"古风", "古风"}, {"古装", "古风"},
            {"校园", "校园"}, {"青春", "校园"}, {"玄幻", "玄幻"}, {"武侠", "武侠"},
            {"科幻", "科幻"}, {"都市", "都市"}, {"历史", "历史"}, {"战争", "战争"},
            {"竞技", "竞技"}, {"修真", "修真"}, {"修仙", "修真"}, {"奇幻", "奇幻"},
            {"魔法", "奇幻"}, {"穿越", "穿越"}, {"霸总", "霸总"}, {"总裁", "霸总"},
            {"后宫", "后宫"}, {"耽美", "耽美"}, {"耿美", "耽美"}, {"百合", "百合"},
            {"机战", "机战"}, {"机甲", "机战"}, {"神魔", "神魔"}, {"魔幻", "神魔"},
            {"运动", "运动"}, {"体育", "运动"}, {"生活", "生活"}, {"日常", "生活"},
            {"异能", "异能"}, {"超能", "异能"}, {"重生", "重生"}, {"末世", "末世"},
            {"系统", "系统"}, {"忍者", "动作"}, {"游戏", "游戏"},
            {"灵异", "恐怖"}, {"真人", "真人"}, {"纯爱", "耽美"}, {"爆笑", "搞笑"},
    };

    /** 映射结果：一组统一分类键（name + sort 标记），空集表示未映射。 */
    public static final class Mapped {
        public final Set<String> genres = new LinkedHashSet<>();
        public final Set<String> sorts = new LinkedHashSet<>();

        public boolean isEmpty() {
            return genres.isEmpty() && sorts.isEmpty();
        }
    }

    /**
     * 把一个源分类标题映射到统一分类集合（纯函数）。
     * 复合名多归属；排序与题材可同时命中；都不命中返回空集，
     * 由调用方归入「其他」。
     */
    public static Mapped mapTitle(String title, boolean comic) {
        Mapped out = new Mapped();
        String s = normalizeTitle(title);
        if (s.isEmpty()) {
            return out;
        }
        for (String[] pair : SORT_KEYWORDS) {
            if (s.contains(pair[0])) {
                out.sorts.add(pair[1]);
            }
        }
        // 「全部」是兜底全量入口：若同时带题材（如「全部玄幻」），
        // 题材归属已足够，不再额外进「全部」排序聚合，避免全量列表
        // 被题材子集污染；纯「全部」才保留。
        String[][] table = comic ? COMIC_KEYWORDS : TEXT_KEYWORDS;
        for (String[] pair : table) {
            if (s.contains(pair[0])) {
                out.genres.add(pair[1]);
            }
        }
        if (!out.genres.isEmpty()) {
            out.sorts.remove("全部");
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 聚合构建
    // ------------------------------------------------------------------

    /**
     * 由全部源的预解析分类构建统一分类列表。
     * 返回顺序：文字题材（策展序）→ 漫画题材（策展序）→ 排序型
     * （文字在前、漫画在后，各按策展序）。UI 按 sort/comic 分区渲染。
     */
    public static List<Category> build(List<SourceKinds> all) {
        // key = comic|sort|name；同源同分类只留一条（exact 优先）
        Map<String, Category> byKey = new LinkedHashMap<>();
        Map<String, Map<String, Entry>> bestByCatSource = new LinkedHashMap<>();
        Map<String, Map<String, Integer>> bestScore = new LinkedHashMap<>();
        if (all != null) {
            for (SourceKinds sk : all) {
                if (sk == null || sk.source == null) {
                    continue;
                }
                boolean comic = sk.source.isComic();
                for (SourceEngine.ExploreKind kind : sk.kinds) {
                    if (kind == null || kind.url == null || kind.url.trim().isEmpty()) {
                        continue;
                    }
                    Mapped m = mapTitle(kind.title, comic);
                    if (m.isEmpty()) {
                        m.genres.add(OTHER);
                    }
                    String norm = normalizeTitle(kind.title);
                    for (String g : m.genres) {
                        offer(byKey, bestByCatSource, bestScore, g, comic, false,
                                sk.source, kind, norm.equals(g) ? 2 : 1);
                    }
                    for (String so : m.sorts) {
                        offer(byKey, bestByCatSource, bestScore, so, comic, true,
                                sk.source, kind, norm.equals(so) ? 2 : 1);
                    }
                }
            }
        }
        // 单源题材并入「其他」（排序型不并）；先收集再合并，避免边改边遍历
        List<Category> singles = new ArrayList<>();
        for (Category c : byKey.values()) {
            if (!c.sort && c.entries.size() == 1 && !OTHER.equals(c.name)) {
                singles.add(c);
            }
        }
        for (Category single : singles) {
            byKey.remove(key(single.name, single.comic, false));
            Category other = byKey.get(key(OTHER, single.comic, false));
            if (other == null) {
                other = new Category(OTHER, single.comic, false);
                byKey.put(key(OTHER, single.comic, false), other);
            }
            Entry e = single.entries.get(0);
            boolean exists = false;
            for (Entry oe : other.entries) {
                if (oe.source == e.source) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                other.entries.add(e);
            }
        }
        List<Category> out = new ArrayList<>(byKey.values());
        out.sort((a, b) -> {
            int ga = groupRank(a);
            int gb = groupRank(b);
            if (ga != gb) {
                return Integer.compare(ga, gb);
            }
            int oa = orderRank(a);
            int ob = orderRank(b);
            if (oa != ob) {
                return Integer.compare(oa, ob);
            }
            // 策展表外：覆盖源多的在前；同覆盖按名称稳定序
            if (a.entries.size() != b.entries.size()) {
                return Integer.compare(b.entries.size(), a.entries.size());
            }
            return a.name.compareTo(b.name);
        });
        return out;
    }

    private static String key(String name, boolean comic, boolean sort) {
        return (comic ? "c" : "t") + (sort ? "s" : "g") + "|" + name;
    }

    private static void offer(Map<String, Category> byKey,
                              Map<String, Map<String, Entry>> bestByCatSource,
                              Map<String, Map<String, Integer>> bestScore,
                              String name, boolean comic, boolean sort,
                              BookSource source, SourceEngine.ExploreKind kind,
                              int score) {
        String k = key(name, comic, sort);
        Category cat = byKey.get(k);
        if (cat == null) {
            cat = new Category(name, comic, sort);
            byKey.put(k, cat);
            bestByCatSource.put(k, new LinkedHashMap<String, Entry>());
            bestScore.put(k, new LinkedHashMap<String, Integer>());
        }
        String srcKey = source.bookSourceUrl == null ? "" : source.bookSourceUrl;
        Integer prev = bestScore.get(k).get(srcKey);
        if (prev == null) {
            Entry e = new Entry(source, kind);
            bestByCatSource.get(k).put(srcKey, e);
            bestScore.get(k).put(srcKey, score);
            cat.entries.add(e);
        } else if (score > prev) {
            // 同源同分类出现更贴切的入口（如先「东方玄幻」后「玄幻」）：换掉
            Entry old = bestByCatSource.get(k).get(srcKey);
            int idx = cat.entries.indexOf(old);
            Entry e = new Entry(source, kind);
            if (idx >= 0) {
                cat.entries.set(idx, e);
            } else {
                cat.entries.add(e);
            }
            bestByCatSource.get(k).put(srcKey, e);
            bestScore.get(k).put(srcKey, score);
        }
    }

    /** 分区序：文字题材 0、漫画题材 1、排序型 2。 */
    private static int groupRank(Category c) {
        if (c.sort) {
            return 2;
        }
        return c.comic ? 1 : 0;
    }

    private static int orderRank(Category c) {
        String[] order = c.sort ? SORT_ORDER : (c.comic ? COMIC_ORDER : TEXT_ORDER);
        // 排序型同名时文字在前：用 comic 标记做次序偏移
        int base = c.sort && c.comic ? 100 : 0;
        for (int i = 0; i < order.length; i++) {
            if (order[i].equals(c.name)) {
                return base + i;
            }
        }
        return base + order.length;
    }

    /**
     * 分类 JS 是否可能发网络请求（预解析限流判定）：exploreUrl 是 JS
     * 且代码里出现 java.ajax/connect/get/post/webView 调用。静态分类
     * 与纯本地 JS 不受影响。含网络的源延迟串行解析，避免进发现页时
     * 对几十个源发起请求风暴（v12 包实测 2 条此类源）。
     */
    public static boolean kindsJsMayUseNetwork(BookSource src) {
        if (src == null) {
            return false;
        }
        // exploreKinds 字段优先于 exploreUrl，且为静态 JSON/文本，不跑 JS
        if (src.exploreKinds != null && !src.exploreKinds.trim().isEmpty()) {
            return false;
        }
        String raw = src.exploreUrl == null ? "" : src.exploreUrl;
        String lower = raw.toLowerCase(java.util.Locale.ROOT);
        boolean isJs = lower.trim().startsWith("@js:") || lower.contains("<js>");
        if (!isJs) {
            return false;
        }
        return lower.contains("java.ajax") || lower.contains("java.connect")
                || lower.contains("java.get(") || lower.contains("java.post(")
                || lower.contains("java.webview");
    }
}
