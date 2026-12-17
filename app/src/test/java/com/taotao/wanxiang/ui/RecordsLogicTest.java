package com.taotao.wanxiang.ui;

import com.taotao.wanxiang.data.Book;

import java.util.ArrayList;
import java.util.List;

public class RecordsLogicTest {

    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    private static Book book(String name, long lastReadTime, int idx, int total) {
        Book b = new Book();
        b.name = name;
        b.lastReadTime = lastReadTime;
        b.lastChapterIndex = idx;
        b.totalChapters = total;
        return b;
    }

    public static void main(String[] args) {
        long now = 1765944000000L;
        List<Book> all = new ArrayList<>();
        all.add(book("未读", 0, 0, 10));
        all.add(book("旧", now - 3L * 24 * 3600 * 1000, 1, 10));
        all.add(book("新", now - 3600_000L, 4, 10));
        List<Book> records = RecordsLogic.readRecords(all);
        check("filter unread", records.size() == 2);
        check("sort desc", records.get(0).name.equals("新") && records.get(1).name.equals("旧"));
        check("null safe", RecordsLogic.readRecords(null).isEmpty());

        check("today label", RecordsLogic.relativeDay(now - 1000, now).equals("今天"));
        check("yesterday label",
                RecordsLogic.relativeDay(now - 24L * 3600 * 1000, now).equals("昨天"));
        check("read status", RecordsLogic.readStatusLine(false, 4, 10, now - 1000, now)
                .contains("今天"));
        check("read status comic", RecordsLogic.readStatusLine(true, 2, 10, now - 1000, now)
                .contains("第 3 话"));
        check("watch status", RecordsLogic.watchStatusLine("第5集", 42, now - 1000, now)
                .equals("第5集 · 已看 42% · 今天"));
        check("watch status empty ep", RecordsLogic.watchStatusLine("", 0, now - 1000, now)
                .equals("今天"));

        System.out.println("RecordsLogicTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
