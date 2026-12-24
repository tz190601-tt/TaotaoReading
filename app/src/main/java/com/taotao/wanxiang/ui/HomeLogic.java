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

import com.taotao.wanxiang.util.SearchText;

public final class HomeLogic {

    public static final int TYPE_BOOK = 0;
    public static final int TYPE_VIDEO = 1;
    public static final int TYPE_MUSIC = 2;
    public static final int TYPE_PLAYLIST = 3;

    public static final String SECTION_CONTINUE = "continue";
    public static final String SECTION_RECENT = "recent";
    public static final String SECTION_FAVORITES = "favorites";
    public static final String SECTION_READING = "reading";
    public static final String SECTION_SHOWS = "shows";
    public static final String SECTION_TODAY = "today";
    public static final String[] DEFAULT_SECTIONS =
            {SECTION_CONTINUE, SECTION_READING, SECTION_SHOWS, SECTION_RECENT, SECTION_FAVORITES, SECTION_TODAY};
    public static final int MAX_SEARCH_HISTORY = 10;
    public static final int MAX_SEARCH_QUERY_LEN = 60;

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
        public long playlistId;
        public boolean finished;
        public int progress = -1;
        public String progressLabel = "";
        public Runnable openResult;
        public String sourceKey = "";
        public String uri = "";
        public int kind;
        public java.util.List<com.taotao.wanxiang.music.MusicTrack> coverTracks;
    }

    public static boolean isBookFinished(int total, int chapter, boolean reachedEnd) {
        return total > 0 && chapter == total - 1 && reachedEnd;
    }

    public static int bookProgress(int total, int chapter, int page, int pages, boolean end) {
        if (total <= 0 || chapter < 0 || chapter >= total) return -1;
        if (isBookFinished(total, chapter, end)) return 100;
        double fraction = pages > 0 && page >= 0 && page < pages
                ? (page + 1d) / pages : 0;
        return Math.min(99, (int) Math.floor(100 * (chapter + fraction) / total));
    }

    public static boolean isVideoFinished(long positionMs, long durationMs) {
        return durationMs > 60000L && positionMs >= durationMs - 30000L
                && positionMs >= durationMs - durationMs / 20L;
    }

    public static final int MAX_HIDDEN_ITEMS = 200;

    public static Map<String, Long> parseHiddenItems(String csv) {
        Map<String, Long> out = new HashMap<>();
        for (String part : parseCsv(csv)) {
            if (out.size() >= MAX_HIDDEN_ITEMS) break;
            int at = part.lastIndexOf('|');
            String key = part;
            long hiddenAt = Long.MAX_VALUE;
            if (at > 0) {
                try {
                    key = part.substring(0, at);
                    hiddenAt = Long.parseLong(part.substring(at + 1));
                } catch (NumberFormatException ignored) {
                    key = part;
                    hiddenAt = Long.MAX_VALUE;
                }
            }
            if (key.startsWith("b64:")) {
                try {
                    key = new String(java.util.Base64.getUrlDecoder()
                            .decode(key.substring(4)),
                            java.nio.charset.StandardCharsets.UTF_8);
                } catch (Exception ignored) {
                    continue;
                }
            }
            out.put(key, hiddenAt);
        }
        return out;
    }

    public static String joinHiddenItems(Map<String, Long> hidden) {
        List<Map.Entry<String, Long>> entries =
                new ArrayList<>(hidden.entrySet());
        Collections.sort(entries, new Comparator<Map.Entry<String, Long>>() {
            @Override
            public int compare(Map.Entry<String, Long> a,
                               Map.Entry<String, Long> b) {
                long av = a.getValue() == null ? Long.MAX_VALUE : a.getValue();
                long bv = b.getValue() == null ? Long.MAX_VALUE : b.getValue();
                return Long.compare(bv, av);
            }
        });
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, Long> e : entries) {
            if (parts.size() >= MAX_HIDDEN_ITEMS) break;
            String encoded = "b64:" + java.util.Base64.getUrlEncoder()
                    .withoutPadding().encodeToString(e.getKey()
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            if (e.getValue() != null && e.getValue() != Long.MAX_VALUE) {
                parts.add(encoded + "|" + e.getValue());
            } else {
                parts.add(encoded);
            }
        }
        Collections.sort(parts);
        return joinCsv(parts);
    }

    public static boolean isHidden(Item item, Map<String, Long> hidden) {
        if (item == null || hidden == null) return false;
        Long hiddenAt = hidden.get(item.key);
        return hiddenAt != null && item.time <= hiddenAt;
    }

    public static List<Item> continueVisible(List<Item> items,
                                             Map<String, Long> hidden, int cap) {
        List<Item> visible = new ArrayList<>();
        for (Item item : items) {
            if (item == null || item.finished || isHidden(item, hidden)) continue;
            visible.add(item);
        }
        return dedupeContinue(visible, cap);
    }

    public static int queueRestoreIndex(List<Long> queueTrackIds,
                                        int currentIndex, long trackId) {
        if (queueTrackIds == null || queueTrackIds.isEmpty() || trackId <= 0) {
            return -1;
        }
        if (currentIndex >= 0 && currentIndex < queueTrackIds.size()
                && queueTrackIds.get(currentIndex) != null
                && queueTrackIds.get(currentIndex) == trackId) {
            return currentIndex;
        }
        for (int i = 0; i < queueTrackIds.size(); i++) {
            Long id = queueTrackIds.get(i);
            if (id != null && id == trackId) return i;
        }
        return -1;
    }

    public static boolean typeMatches(int itemType, int typeFilter) {
        if (typeFilter < 0) return true;
        if (itemType == typeFilter) return true;
        return typeFilter == TYPE_MUSIC && itemType == TYPE_PLAYLIST;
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
        return rank(item, SearchText.normalize(query));
    }

    private static int rank(Item item, String q) {
        if (q.isEmpty()) return 0;
        String title = SearchText.normalize(item.title);
        if (title.equals(q)) return 0;
        if (title.startsWith(q)) return 1;
        if (title.contains(q)) return 2;
        if (SearchText.normalize(item.subtitle).contains(q)) return 3;
        return -1;
    }

    public static List<Item> filterSearch(List<Item> items, String query, int typeFilter) {
        String q = query == null ? "" : SearchText.normalize(query);
        List<List<Item>> buckets = new ArrayList<>();
        for (int i = 0; i < 4; i++) buckets.add(new ArrayList<>());
        for (Item item : items) {
            if (!typeMatches(item.type, typeFilter)) continue;
            int match = rank(item, q);
            if (match >= 0) buckets.get(match).add(item);
        }
        List<Item> out = new ArrayList<>();
        for (List<Item> bucket : buckets) {
            bucket.sort((a, b) -> Long.compare(b.time, a.time));
            out.addAll(bucket.subList(0, Math.min(100 - out.size(), bucket.size())));
            if (out.size() == 100) break;
        }
        return out;
    }

    public static List<String> visibleSections(String orderCsv, String hiddenCsv) {
        List<String> order = withMissingDefaults(parseCsv(orderCsv));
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
        return withMissingDefaults(parseCsv(orderCsv));
    }

    private static List<String> withMissingDefaults(List<String> order) {
        List<String> out = new ArrayList<>();
        for (String section : order) {
            if (isSection(section) && !out.contains(section)) out.add(section);
        }
        for (int i = 0; i < DEFAULT_SECTIONS.length; i++) {
            String section = DEFAULT_SECTIONS[i];
            if (out.contains(section)) continue;
            int insertAt = out.size();
            boolean placed = false;
            for (int j = i - 1; j >= 0; j--) {
                int at = out.indexOf(DEFAULT_SECTIONS[j]);
                if (at >= 0) {
                    insertAt = at + 1;
                    placed = true;
                    break;
                }
            }
            if (!placed) {
                for (int j = i + 1; j < DEFAULT_SECTIONS.length; j++) {
                    int at = out.indexOf(DEFAULT_SECTIONS[j]);
                    if (at >= 0) {
                        insertAt = at;
                        break;
                    }
                }
            }
            out.add(insertAt, section);
        }
        return out;
    }

    public static boolean canHideSection(List<String> visible, String section) {
        return visible != null && visible.size() > 1 && visible.contains(section);
    }

    public static boolean isSection(String section) {
        return SECTION_CONTINUE.equals(section) || SECTION_RECENT.equals(section)
                || SECTION_FAVORITES.equals(section) || SECTION_READING.equals(section)
                || SECTION_SHOWS.equals(section) || SECTION_TODAY.equals(section);
    }

    public static String sectionTitle(String section) {
        if (SECTION_CONTINUE.equals(section)) return "继续";
        if (SECTION_READING.equals(section)) return "最近阅读";
        if (SECTION_SHOWS.equals(section)) return "正在追看";
        if (SECTION_TODAY.equals(section)) return "今日足迹";
        if (SECTION_RECENT.equals(section)) return "最近播放";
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

    public static String cleanSearchQuery(String query) {
        if (query == null) return "";
        String cleaned = query.trim().replaceAll("\\s+", " ");
        if (cleaned.length() > MAX_SEARCH_QUERY_LEN) {
            cleaned = cleaned.substring(0, MAX_SEARCH_QUERY_LEN).trim();
        }
        return cleaned;
    }

    public static List<String> parseSearchHistory(String stored) {
        List<String> out = new ArrayList<>();
        if (stored == null) return out;
        for (String part : stored.split(",")) {
            String value = part.trim();
            if (value.startsWith("b64:")) {
                try {
                    value = new String(java.util.Base64.getUrlDecoder()
                            .decode(value.substring(4)),
                            java.nio.charset.StandardCharsets.UTF_8);
                } catch (Exception ignored) {
                    continue;
                }
            }
            value = cleanSearchQuery(value);
            if (value.isEmpty()) continue;
            boolean duplicate = false;
            for (String existing : out) {
                if (existing.equalsIgnoreCase(value)) duplicate = true;
            }
            if (!duplicate) out.add(value);
            if (out.size() >= MAX_SEARCH_HISTORY) break;
        }
        return out;
    }

    public static String joinSearchHistory(List<String> history) {
        List<String> parts = new ArrayList<>();
        if (history != null) {
            for (String value : history) {
                String cleaned = cleanSearchQuery(value);
                if (cleaned.isEmpty()) continue;
                parts.add("b64:" + java.util.Base64.getUrlEncoder()
                        .withoutPadding().encodeToString(cleaned
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                if (parts.size() >= MAX_SEARCH_HISTORY) break;
            }
        }
        return joinCsv(parts);
    }

    public static List<String> addSearchHistory(List<String> history, String query) {
        List<String> out = new ArrayList<>();
        String cleaned = cleanSearchQuery(query);
        if (!cleaned.isEmpty()) out.add(cleaned);
        if (history != null) {
            for (String value : history) {
                String item = cleanSearchQuery(value);
                if (item.isEmpty() || item.equalsIgnoreCase(cleaned)) continue;
                boolean duplicate = false;
                for (String existing : out) {
                    if (existing.equalsIgnoreCase(item)) duplicate = true;
                }
                if (!duplicate) out.add(item);
                if (out.size() >= MAX_SEARCH_HISTORY) break;
            }
        }
        return out;
    }

    public static List<String> removeSearchHistory(List<String> history,
                                                   String query) {
        List<String> out = new ArrayList<>();
        String cleaned = cleanSearchQuery(query);
        if (history != null) {
            for (String value : history) {
                String item = cleanSearchQuery(value);
                if (!item.isEmpty() && !item.equalsIgnoreCase(cleaned)) {
                    out.add(item);
                }
            }
        }
        return out;
    }

    public static List<Item> recentExcluding(List<Item> recent,
                                             List<Item> continueItems, int cap) {
        Set<Long> shown = new HashSet<>();
        Set<String> keys = new HashSet<>();
        if (continueItems != null) {
            for (Item item : continueItems) {
                if (item != null && item.key != null && !item.key.isEmpty()) keys.add(item.key);
                if (item != null && item.type == TYPE_MUSIC && item.trackId > 0) {
                    shown.add(item.trackId);
                }
            }
        }
        List<Item> out = new ArrayList<>();
        if (recent != null) {
            for (Item item : recent) {
                if (item == null || keys.contains(item.key) || shown.contains(item.trackId)) continue;
                out.add(item);
                if (cap > 0 && out.size() >= cap) break;
            }
        }
        return out;
    }

    public static int tabIndexAt(float x, float width, float pad, int count) {
        if (count <= 0 || width <= pad * 2 || x < pad || x >= width - pad) {
            return -1;
        }
        int index = (int) ((x - pad) / ((width - pad * 2) / count));
        return Math.max(0, Math.min(count - 1, index));
    }
}
