package com.taotao.wanxiang.ui;

import com.taotao.wanxiang.data.Book;

import java.nio.charset.StandardCharsets;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class ShelfLogic {

    public static final int FILTER_ALL = 0;
    public static final int FILTER_NOVEL = 1;
    public static final int FILTER_COMIC = 2;
    public static final int FILTER_LOCAL = 3;
    public static final int FILTER_UNFINISHED = 4;

    public static final int SORT_RECENT_READ = 0;
    public static final int SORT_RECENT_UPDATE = 1;
    public static final int SORT_TITLE = 2;

    public static final int MAX_GROUP_NAME = 20;
    public static final int MAX_GROUPS = 50;

    private ShelfLogic() {
    }

    public static final class Groups {
        private final List<String> names = new ArrayList<String>();
        private final Map<Long, String> byBook = new LinkedHashMap<Long, String>();

        public List<String> names() {
            return Collections.unmodifiableList(names);
        }

        public String groupOf(long bookId) {
            return byBook.get(bookId);
        }

        public boolean contains(String name) {
            return indexOf(name) >= 0;
        }

        private int indexOf(String name) {
            if (name == null) return -1;
            String n = name.trim();
            for (int i = 0; i < names.size(); i++) {
                if (names.get(i).equalsIgnoreCase(n)) return i;
            }
            return -1;
        }

        public static String normalizeName(String raw) {
            if (raw == null) return null;
            String n = raw.trim().replaceAll("\\s+", " ");
            if (n.isEmpty() || n.length() > MAX_GROUP_NAME) return null;
            return n;
        }

        public boolean create(String raw) {
            String n = normalizeName(raw);
            if (n == null || names.size() >= MAX_GROUPS || contains(n)) return false;
            names.add(n);
            return true;
        }

        public boolean rename(String oldName, String rawNew) {
            int idx = indexOf(oldName);
            String n = normalizeName(rawNew);
            if (idx < 0 || n == null) return false;
            int dup = indexOf(n);
            if (dup >= 0 && dup != idx) return false;
            String old = names.get(idx);
            names.set(idx, n);
            for (Map.Entry<Long, String> e : byBook.entrySet()) {
                if (old.equals(e.getValue())) e.setValue(n);
            }
            return true;
        }

        public boolean delete(String name) {
            int idx = indexOf(name);
            if (idx < 0) return false;
            String old = names.remove(idx);
            byBook.values().removeAll(Collections.singleton(old));
            return true;
        }

        public boolean assign(long bookId, String group) {
            if (bookId <= 0) return false;
            if (group == null || group.trim().isEmpty()) {
                byBook.remove(bookId);
                return true;
            }
            int idx = indexOf(group);
            if (idx < 0) return false;
            byBook.put(bookId, names.get(idx));
            return true;
        }

        public void removeBook(long bookId) {
            byBook.remove(bookId);
        }

        public boolean pruneMissing(Set<Long> existingIds) {
            if (existingIds == null) return false;
            int before = byBook.size();
            byBook.keySet().retainAll(existingIds);
            return byBook.size() != before;
        }

        public String encode() {
            StringBuilder sb = new StringBuilder();
            for (String n : names) {
                sb.append("g\t").append(enc(n)).append('\n');
            }
            for (Map.Entry<Long, String> e : byBook.entrySet()) {
                sb.append("b\t").append(e.getKey()).append('\t')
                        .append(enc(e.getValue())).append('\n');
            }
            return sb.toString();
        }

        public static Groups decode(String raw) {
            Groups g = new Groups();
            if (raw == null || raw.isEmpty()) return g;
            int linesSeen = 0;
            for (String line : raw.split("\n")) {
                if (++linesSeen > 10050) break;
                String[] parts = line.split("\t", -1);
                if (parts.length == 2 && "g".equals(parts[0])) {
                    String n = dec(parts[1]);
                    if (n != null) g.create(n);
                } else if (parts.length == 3 && "b".equals(parts[0])) {
                    try {
                        long id = Long.parseLong(parts[1]);
                        String n = dec(parts[2]);
                        if (n != null && g.contains(n)) g.assign(id, n);
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            return g;
        }

        private static String enc(String s) {
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(s.getBytes(StandardCharsets.UTF_8));
        }

        private static String dec(String s) {
            try {
                return new String(Base64.getUrlDecoder().decode(s),
                        StandardCharsets.UTF_8);
            } catch (Exception e) {
                return null;
            }
        }
    }

    public static boolean isUnfinished(Book b) {
        if (b == null) return false;
        if (b.totalChapters <= 0) return true;
        return b.lastChapterIndex < b.totalChapters - 1;
    }

    public static boolean matches(Book b, boolean comic, int filter) {
        if (b == null) return false;
        switch (filter) {
            case FILTER_NOVEL:
                return !comic;
            case FILTER_COMIC:
                return comic;
            case FILTER_LOCAL:
                return b.type == 0;
            case FILTER_UNFINISHED:
                return isUnfinished(b);
            case FILTER_ALL:
            default:
                return true;
        }
    }

    public static List<Book> apply(List<Book> books, Set<Long> comicIds,
                                   int filter, String group, Groups groups,
                                   int sort) {
        List<Book> out = new ArrayList<Book>();
        if (books != null) {
            for (Book b : books) {
                if (b == null) continue;
                boolean comic = comicIds != null && comicIds.contains(b.id);
                if (!matches(b, comic, filter)) continue;
                if (group != null && !group.isEmpty()) {
                    if (groups == null || !group.equals(groups.groupOf(b.id))) {
                        continue;
                    }
                }
                out.add(b);
            }
        }
        sortInPlace(out, sort);
        return out;
    }

    public static void sortInPlace(List<Book> list, final int sort) {
        final Collator collator = Collator.getInstance(Locale.CHINA);
        Collections.sort(list, new Comparator<Book>() {
            @Override
            public int compare(Book a, Book b) {
                int c;
                if (sort == SORT_TITLE) {
                    c = collator.compare(nameOf(a), nameOf(b));
                    if (c != 0) return c;
                    c = Long.compare(b.lastReadTime, a.lastReadTime);
                    if (c != 0) return c;
                } else if (sort == SORT_RECENT_UPDATE) {
                    c = Long.compare(b.addTime, a.addTime);
                    if (c != 0) return c;
                    c = Long.compare(b.lastReadTime, a.lastReadTime);
                    if (c != 0) return c;
                    c = collator.compare(nameOf(a), nameOf(b));
                    if (c != 0) return c;
                } else {
                    c = Long.compare(b.lastReadTime, a.lastReadTime);
                    if (c != 0) return c;
                    c = Long.compare(b.addTime, a.addTime);
                    if (c != 0) return c;
                    c = collator.compare(nameOf(a), nameOf(b));
                    if (c != 0) return c;
                }
                return Long.compare(a.id, b.id);
            }
        });
    }

    private static String nameOf(Book b) {
        return b == null || b.name == null ? "" : b.name;
    }
}
