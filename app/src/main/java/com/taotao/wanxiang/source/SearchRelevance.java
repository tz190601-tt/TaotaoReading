package com.taotao.wanxiang.source;

import java.util.ArrayList;
import java.util.List;

public final class SearchRelevance {

    public static final int RANK_NAME_EXACT = 0;

    public static final int RANK_NAME_STARTS_WITH = 1;

    public static final int RANK_NAME_CONTAINS = 2;

    public static final int RANK_AUTHOR_CONTAINS = 3;

    public static final int RANK_OTHER = 4;

    private SearchRelevance() {
    }

    public static boolean isComic(SearchBook book) {
        return book != null && book.sourceType == 2;
    }

    public static int rankOf(SearchBook book, String keyword) {
        String k = SourceChanger.normalize(keyword);
        if (book == null || k.isEmpty()) return RANK_OTHER;
        String name = SourceChanger.normalize(book.name);
        if (name.equals(k)) return RANK_NAME_EXACT;
        if (name.startsWith(k)) return RANK_NAME_STARTS_WITH;
        if (name.contains(k)) return RANK_NAME_CONTAINS;
        String author = SourceChanger.normalize(book.author);
        if (!author.isEmpty() && author.contains(k)) return RANK_AUTHOR_CONTAINS;
        return RANK_OTHER;
    }

    public static void sortGroup(List<SearchBook> group, String keyword) {
        if (group == null || group.size() < 2) return;
        String k = SourceChanger.normalize(keyword);
        if (k.isEmpty()) return;

        final java.util.Map<SearchBook, Integer> ranks =
                new java.util.IdentityHashMap<>();
        for (SearchBook b : group) {
            ranks.put(b, rankOfNormalized(b, k));
        }
        group.sort((a, b) -> Integer.compare(ranks.get(a), ranks.get(b)));
    }

    private static int rankOfNormalized(SearchBook book, String k) {
        if (book == null || k.isEmpty()) return RANK_OTHER;
        String name = SourceChanger.normalize(book.name);
        if (name.equals(k)) return RANK_NAME_EXACT;
        if (name.startsWith(k)) return RANK_NAME_STARTS_WITH;
        if (name.contains(k)) return RANK_NAME_CONTAINS;
        String author = SourceChanger.normalize(book.author);
        if (!author.isEmpty() && author.contains(k)) return RANK_AUTHOR_CONTAINS;
        return RANK_OTHER;
    }

    public static final class Group {
        public final boolean comic;
        public final List<SearchBook> items;

        Group(boolean comic, List<SearchBook> items) {
            this.comic = comic;
            this.items = items;
        }
    }

    public static List<Group> groupByType(List<SearchBook> results, String keyword) {
        List<SearchBook> texts = new ArrayList<>();
        List<SearchBook> comics = new ArrayList<>();
        if (results != null) {
            for (SearchBook b : results) {
                if (b == null) continue;
                (isComic(b) ? comics : texts).add(b);
            }
        }
        sortGroup(texts, keyword);
        sortGroup(comics, keyword);
        List<Group> out = new ArrayList<>(2);
        if (!texts.isEmpty()) out.add(new Group(false, texts));
        if (!comics.isEmpty()) out.add(new Group(true, comics));
        return out;
    }
}
