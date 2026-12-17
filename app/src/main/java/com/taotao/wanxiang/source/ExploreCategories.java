package com.taotao.wanxiang.source;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ExploreCategories {

    private ExploreCategories() {
    }

    static final String[] TEXT_ORDER = {
            "玄幻", "仙侠", "都市", "言情", "历史", "军事", "科幻", "游戏",
            "悬疑", "灵异", "武侠", "奇幻", "校园", "现实", "同人", "二次元",
            "体育", "短篇", "穿越", "重生", "末世", "系统", "其他"
    };

    static final String[] COMIC_ORDER = {
            "热血", "恋爱", "悬疑", "搞笑", "冒险", "动作", "恐怖", "古风",
            "校园", "玄幻", "武侠", "科幻", "都市", "历史", "战争", "竞技",
            "修真", "奇幻", "穿越", "霸总", "后宫", "耽美", "百合", "机战",
            "神魔", "运动", "生活", "异能", "游戏", "真人", "重生", "末世", "系统", "其他"
    };

    static final String[] SORT_ORDER = {"热门", "最新", "完结", "推荐", "连载", "全部"};

    public static final String OTHER = "其他";

    public static final class Entry {
        public final BookSource source;
        public final SourceEngine.ExploreKind kind;

        public Entry(BookSource source, SourceEngine.ExploreKind kind) {
            this.source = source;
            this.kind = kind;
        }
    }

    public static final class SourceKinds {
        public final BookSource source;
        public final List<SourceEngine.ExploreKind> kinds;

        public SourceKinds(BookSource source, List<SourceEngine.ExploreKind> kinds) {
            this.source = source;
            this.kinds = kinds == null
                    ? new ArrayList<SourceEngine.ExploreKind>() : kinds;
        }
    }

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

        public String displayName() {
            return sort ? name + (comic ? "漫画" : "小说") : name;
        }

        public int sourceCount() {
            return entries.size();
        }
    }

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

        int end = s.length();
        while (end > 0 && s.charAt(end - 1) >= '0' && s.charAt(end - 1) <= '9') {
            end--;
        }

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

    public static final class Mapped {
        public final Set<String> genres = new LinkedHashSet<>();
        public final Set<String> sorts = new LinkedHashSet<>();

        public boolean isEmpty() {
            return genres.isEmpty() && sorts.isEmpty();
        }
    }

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

    public static List<Category> build(List<SourceKinds> all) {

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

    private static int groupRank(Category c) {
        if (c.sort) {
            return 2;
        }
        return c.comic ? 1 : 0;
    }

    private static int orderRank(Category c) {
        String[] order = c.sort ? SORT_ORDER : (c.comic ? COMIC_ORDER : TEXT_ORDER);

        int base = c.sort && c.comic ? 100 : 0;
        for (int i = 0; i < order.length; i++) {
            if (order[i].equals(c.name)) {
                return base + i;
            }
        }
        return base + order.length;
    }

    public static boolean kindsJsMayUseNetwork(BookSource src) {
        if (src == null) {
            return false;
        }

        if (src.exploreKinds != null && !src.exploreKinds.trim().isEmpty()) {
            return false;
        }
        String raw = src.exploreUrl == null ? "" : src.exploreUrl;
        String lower = raw.toLowerCase(java.util.Locale.ROOT);
        boolean isJs = lower.trim().startsWith("@js:") || lower.contains("<js>");
        if (!isJs) {
            return false;
        }

        String lib = src.jsLib == null ? "" : src.jsLib;
        return jsMayUseNetwork(raw) || jsMayUseNetwork(lib);
    }

    static boolean jsMayUseNetwork(String code) {
        if (code == null || code.isEmpty()) {
            return false;
        }
        String lower = code.toLowerCase(java.util.Locale.ROOT);

        if (java.util.regex.Pattern.compile(
                "java\\s*\\[\\s*['\"](ajax|connect|get|post|cachefile|webview[a-z]*)['\"]\\s*\\]")
                .matcher(lower).find()) {
            return true;
        }
        String stripped = stripJsStringsAndComments(lower);
        return java.util.regex.Pattern.compile(
                "java\\s*\\.\\s*(ajax|connect|post|cachefile|webview[a-z]*)\\s*\\(")
                .matcher(stripped).find()

                || java.util.regex.Pattern.compile("java\\s*\\.\\s*get\\s*\\([^)]*,")
                .matcher(stripped).find();
    }

    private static String stripJsStringsAndComments(String code) {
        StringBuilder sb = new StringBuilder(code.length());
        int i = 0;
        while (i < code.length()) {
            char c = code.charAt(i);
            if (c == '\'' || c == '"' || c == '`') {
                i++;
                while (i < code.length() && code.charAt(i) != c) {
                    if (code.charAt(i) == '\\') {
                        i++;
                    }
                    i++;
                }
                i++;
                sb.append("''");
            } else if (c == '/' && i + 1 < code.length() && code.charAt(i + 1) == '/') {
                while (i < code.length() && code.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < code.length() && code.charAt(i + 1) == '*') {
                int end = code.indexOf("*/", i + 2);
                i = end < 0 ? code.length() : end + 2;
            } else {
                sb.append(c);
                i++;
            }
        }
        return sb.toString();
    }
}
