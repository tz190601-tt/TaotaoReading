package com.taotao.wanxiang.ui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class HomeLogic {

    public static final int TYPE_BOOK = 0;
    public static final int TYPE_VIDEO = 1;
    public static final int TYPE_MUSIC = 2;

    public static final String SECTION_CONTINUE = "continue";
    public static final String SECTION_FAVORITES = "favorites";
    public static final String[] DEFAULT_SECTIONS = {SECTION_CONTINUE, SECTION_FAVORITES};

    private HomeLogic() {}

    public static final class Item {
        public int type;
        public String key = "";
        public String title = "";
        public String subtitle = "";
        public String coverUrl = "";
        public long time;
        public long bookId;
        public String siteKey = "";
        public String vodId = "";
        public long trackId;
    }

    public static List<Item> dedupeContinue(List<Item> items, int cap) {
        Map<String, Item> best = new HashMap<>();
        for (Item item : items) {
            if (item == null || item.key == null || item.key.isEmpty()) continue;
            Item existing = best.get(item.key);
            if (existing == null || item.time > existing.time) {
                best.put(item.key, item);
            }
        }
        List<Item> out = new ArrayList<>(best.values());
        Collections.sort(out, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                return Long.compare(b.time, a.time);
            }
        });
        if (cap > 0 && out.size() > cap) {
            return new ArrayList<>(out.subList(0, cap));
        }
        return out;
    }

    public static List<Item> sortByTimeDesc(List<Item> items) {
        List<Item> out = new ArrayList<>(items);
        Collections.sort(out, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                return Long.compare(b.time, a.time);
            }
        });
        return out;
    }

    public static int searchRank(Item item, String query) {
        if (query == null || query.trim().isEmpty()) return 0;
        String q = query.trim().toLowerCase(Locale.ROOT);
        String title = item.title == null ? "" : item.title.toLowerCase(Locale.ROOT);
        String sub = item.subtitle == null ? "" : item.subtitle.toLowerCase(Locale.ROOT);
        if (title.equals(q)) return 0;
        if (title.startsWith(q)) return 1;
        if (title.contains(q)) return 2;
        if (sub.contains(q)) return 3;
        return -1;
    }

    public static List<Item> filterSearch(List<Item> items, String query, int typeFilter) {
        List<Item> out = new ArrayList<>();
        for (Item item : items) {
            if (typeFilter >= 0 && item.type != typeFilter) continue;
            if (searchRank(item, query) >= 0) out.add(item);
        }
        Collections.sort(out, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                int ra = searchRank(a, query);
                int rb = searchRank(b, query);
                if (ra != rb) return Integer.compare(ra, rb);
                return Long.compare(b.time, a.time);
            }
        });
        return out;
    }

    public static List<String> visibleSections(String orderCsv, String hiddenCsv) {
        List<String> order = parseCsv(orderCsv);
        for (String section : DEFAULT_SECTIONS) {
            if (!order.contains(section)) order.add(section);
        }
        Set<String> hidden = new HashSet<>(parseCsv(hiddenCsv));
        List<String> out = new ArrayList<>();
        for (String section : order) {
            if (isSection(section) && !hidden.contains(section)
                    && !out.contains(section)) {
                out.add(section);
            }
        }
        return out;
    }

    public static List<String> allSectionsInOrder(String orderCsv) {
        List<String> order = parseCsv(orderCsv);
        List<String> out = new ArrayList<>();
        for (String section : order) {
            if (isSection(section) && !out.contains(section)) out.add(section);
        }
        for (String section : DEFAULT_SECTIONS) {
            if (!out.contains(section)) out.add(section);
        }
        return out;
    }

    public static boolean isSection(String section) {
        return SECTION_CONTINUE.equals(section) || SECTION_FAVORITES.equals(section);
    }

    public static String sectionTitle(String section) {
        if (SECTION_CONTINUE.equals(section)) return "继续";
        if (SECTION_FAVORITES.equals(section)) return "我的收藏";
        return section;
    }

    public static List<String> parseCsv(String csv) {
        List<String> out = new ArrayList<>();
        if (csv == null) return out;
        for (String part : csv.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) out.add(trimmed);
        }
        return out;
    }

    public static String joinCsv(List<String> values) {
        StringBuilder sb = new StringBuilder();
        for (String value : values) {
            if (sb.length() > 0) sb.append(',');
            sb.append(value);
        }
        return sb.toString();
    }

    public static List<String> move(List<String> order, int index, int delta) {
        List<String> out = new ArrayList<>(order);
        int target = index + delta;
        if (index < 0 || index >= out.size() || target < 0 || target >= out.size()) {
            return out;
        }
        String value = out.remove(index);
        out.add(target, value);
        return out;
    }
}
