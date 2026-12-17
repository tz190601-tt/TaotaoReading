package com.taotao.wanxiang.source;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class SearchRanker {

    public static final int RANK_NAME_EXACT = 0;
    public static final int RANK_NAME_CONTAINS = 1;
    public static final int RANK_AUTHOR_MATCH = 2;
    public static final int RANK_OTHER = 3;

    public static final int TIER_FREE = 0;
    public static final int TIER_LOGIN = 1;

    public interface LoginTierLookup {
        int tierOf(String sourceUrl);
    }

    private static final LoginTierLookup ALL_FREE = url -> TIER_FREE;

    private SearchRanker() {}

    public static int rankOf(SearchBook book, String keyword) {
        String k = SourceChanger.normalize(keyword);
        if (book == null || k.isEmpty()) {
            return RANK_OTHER;
        }
        String name = SourceChanger.normalize(book.name);
        if (name.equals(k)) {
            return RANK_NAME_EXACT;
        }
        if (name.contains(k)) {
            return RANK_NAME_CONTAINS;
        }
        String author = SourceChanger.normalize(book.author);
        if (!author.isEmpty() && (author.equals(k) || author.contains(k) || k.contains(author))) {
            return RANK_AUTHOR_MATCH;
        }
        return RANK_OTHER;
    }

    public static void sortByRelevance(List<SearchBook> list, String keyword) {
        sortForSearch(list, keyword, ALL_FREE);
    }

    public static void sortForSearch(List<SearchBook> list, String keyword,
                                     LoginTierLookup tierLookup) {
        if (list == null || list.size() < 2) {
            return;
        }
        if (SourceChanger.normalize(keyword).isEmpty()) {
            return;
        }
        final LoginTierLookup lookup = tierLookup != null ? tierLookup : ALL_FREE;

        final String k = SourceChanger.normalize(keyword);
        final Map<String, Integer> freq = new HashMap<>();
        final java.util.List<Keyed> keyed = new java.util.ArrayList<>(list.size());
        for (SearchBook b : list) {
            Keyed kd = new Keyed();
            kd.book = b;
            kd.rank = rankOfNormalized(b, k);
            kd.tier = lookup.tierOf(b == null ? null : b.sourceUrl);
            kd.freqKey = freqKey(b);
            kd.nameLen = SourceChanger.normalize(b == null ? null : b.name).length();
            keyed.add(kd);
            Integer c = freq.get(kd.freqKey);
            freq.put(kd.freqKey, c == null ? 1 : c + 1);
        }
        for (Keyed kd : keyed) {
            kd.freq = freq.getOrDefault(kd.freqKey, 0);
        }
        keyed.sort((a, b) -> {
            if (a.rank != b.rank) return Integer.compare(a.rank, b.rank);
            if (a.tier != b.tier) return Integer.compare(a.tier, b.tier);
            if (a.rank == RANK_NAME_EXACT) {
                if (a.freq != b.freq) return Integer.compare(b.freq, a.freq);
            } else if (a.rank == RANK_NAME_CONTAINS) {
                if (a.nameLen != b.nameLen) return Integer.compare(a.nameLen, b.nameLen);
            }
            return 0;
        });
        for (int i = 0; i < list.size(); i++) {
            list.set(i, keyed.get(i).book);
        }
    }

    private static final class Keyed {
        SearchBook book;
        int rank;
        int tier;
        int freq;
        int nameLen;
        String freqKey;
    }

    private static int rankOfNormalized(SearchBook book, String k) {
        if (book == null || k.isEmpty()) {
            return RANK_OTHER;
        }
        String name = SourceChanger.normalize(book.name);
        if (name.equals(k)) {
            return RANK_NAME_EXACT;
        }
        if (name.contains(k)) {
            return RANK_NAME_CONTAINS;
        }
        String author = SourceChanger.normalize(book.author);
        if (!author.isEmpty() && (author.equals(k) || author.contains(k) || k.contains(author))) {
            return RANK_AUTHOR_MATCH;
        }
        return RANK_OTHER;
    }

    private static String freqKey(SearchBook b) {
        if (b == null) return "";
        return SourceChanger.normalize(b.name) + "\n" + SourceChanger.normalize(b.author);
    }
}
