package com.taotao.wanxiang.data;

import com.taotao.wanxiang.reader.ReaderView;
import com.taotao.wanxiang.util.Json;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class BookmarkV2359Test {

    private static int failures = 0;

    private BookmarkV2359Test() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static String read(String path) {
        String[] prefixes = {"", "app/", "../", "../../"};
        for (String prefix : prefixes) {
            File f = new File(prefix + path);
            if (f.isFile()) {
                try {
                    return new String(Files.readAllBytes(f.toPath()),
                            StandardCharsets.UTF_8);
                } catch (Exception ignored) {
                }
            }
        }
        return "";
    }

    private static Bookmark mark(int kind, int chapter, int offset,
                                 String title, String excerpt, String note) {
        Bookmark b = new Bookmark();
        b.kind = kind;
        b.chapterIndex = chapter;
        b.charOffset = offset;
        b.endOffset = offset + excerpt.length();
        b.chapterTitle = title;
        b.excerpt = excerpt;
        b.note = note;
        b.createTime = 1700000000000L;
        b.updateTime = 1700000000000L;
        return b;
    }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> row = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            row.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return row;
    }

    public static void main(String[] args) {
        String text = "第一段文字，写得真好。\n\n第二段  继续。\n第三段收尾";
        check("excerpt from offset",
                BookmarkLogic.excerptOf(text, 0).equals("第一段文字，写得真好。"));
        check("excerpt skips blanks",
                BookmarkLogic.excerptOf(text, 11).startsWith("第二段"));
        check("excerpt empty safe", BookmarkLogic.excerptOf("", 5).isEmpty()
                && BookmarkLogic.excerptOf(null, 0).isEmpty()
                && BookmarkLogic.excerptOf(text, 9999).isEmpty());
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 300; i++) longText.append('字');
        check("excerpt capped",
                BookmarkLogic.excerptOf(longText.toString(), 0).length()
                        == BookmarkLogic.EXCERPT_MAX);

        List<BookmarkLogic.Segment> segs =
                BookmarkLogic.paragraphsOf(text, 0, text.length());
        check("paragraphs split", segs.size() == 3
                && segs.get(0).start == 0
                && text.substring(segs.get(1).start, segs.get(1).end)
                        .equals(segs.get(1).text)
                && segs.get(2).text.equals("第三段收尾"));
        List<BookmarkLogic.Segment> page =
                BookmarkLogic.paragraphsOf(text, segs.get(1).start,
                        segs.get(1).end);
        check("paragraphs page range", page.size() == 1
                && page.get(0).start == segs.get(1).start);
        check("paragraphs empty safe",
                BookmarkLogic.paragraphsOf("", 0, 0).isEmpty()
                        && BookmarkLogic.paragraphsOf(null, 0, 10).isEmpty());

        List<Bookmark> items = Arrays.asList(
                mark(1, 2, 50, "第二章", "划线一句 *重要*", "我的备注"),
                mark(0, 0, 10, "第一章", "开头一句", ""),
                mark(1, 2, 5, "第二章", "更早的划线", ""));
        List<Bookmark> sorted = BookmarkLogic.sorted(items);
        check("sorted by chapter offset", sorted.get(0).chapterIndex == 0
                && sorted.get(1).charOffset == 5
                && sorted.get(2).charOffset == 50);
        String txt = BookmarkLogic.exportTxt("活着", items);
        check("export txt", txt.startsWith("活着")
                && txt.contains("第一章")
                && txt.contains("[书签] 开头一句")
                && txt.contains("[划线] 划线一句")
                && txt.contains("备注：我的备注")
                && txt.indexOf("开头一句") < txt.indexOf("更早的划线"));
        String md = BookmarkLogic.exportMarkdown("活着 #1", items);
        check("export markdown", md.startsWith("# 活着 \\#1")
                && md.contains("## 第一章")
                && md.contains("- 书签：开头一句")
                && md.contains("> 划线一句 \\*重要\\*")
                && md.contains("我的备注"));
        check("export empty", BookmarkLogic.exportTxt("书", null).contains("书")
                && BookmarkLogic.exportMarkdown("书", new ArrayList<Bookmark>())
                        .contains("# 书"));
        check("export filename",
                BookmarkLogic.exportFileName("活着/余华", true)
                        .equals("活着_余华-书签笔记.md")
                && BookmarkLogic.exportFileName("", false)
                        .equals("书籍-书签笔记.txt"));
        check("list line", BookmarkLogic.listLine(items.get(0))
                .contains("划线 · 第二章")
                && BookmarkLogic.listLine(items.get(0)).contains("我的备注"));
        check("clean caps", BookmarkLogic.clean("  abc  ", 2).equals("ab")
                && BookmarkLogic.clean(null, 5).isEmpty());
        check("long press move slop", !ReaderView.isLongPressMove(3, 4, 10)
                && ReaderView.isLongPressMove(11, 0, 10)
                && ReaderView.isLongPressMove(0, -11, 10));

        check("db version 14", DbHelper.DB_VERSION == 14);
        check("migration 13 to 14 only bookmarks",
                DbHelper.migrationSteps(13).equals(Arrays.asList(
                        "table:bookmarks", "index:idx_bookmarks_book")));
        check("migration 14 no steps", DbHelper.migrationSteps(14).isEmpty());
        List<String> fromOne = DbHelper.migrationSteps(1);
        check("migration order bookmarks last",
                fromOne.get(fromOne.size() - 2).equals("table:bookmarks")
                        && fromOne.get(fromOne.size() - 1)
                                .equals("index:idx_bookmarks_book")
                        && fromOne.indexOf("table:replace_rules")
                                < fromOne.indexOf("table:bookmarks"));
        String db = read("src/main/java/com/taotao/wanxiang/data/DbHelper.java");
        check("bookmarks table additive", db.contains("CREATE TABLE IF NOT EXISTS bookmarks")
                && db.contains("idx_bookmarks_book")
                && !db.contains("DROP TABLE"));

        Map<String, Object> book = row("_id", 7L, "name", "活着", "author", "余华",
                "type", 1L, "source_url", "https://src.example",
                "book_url", "https://src.example/book/1", "toc_url", "",
                "total_chapters", 10L, "last_chapter_index", 3L,
                "last_read_offset", 120L, "last_read_anchor", "",
                "last_read_time", 2000L, "add_time", 1000L, "cover_url", "",
                "intro", "", "local_path", "", "charset", "",
                "last_chapter_title", "第三章", "local_kind", 0L);
        String bookId = BackupLogic.bookIdentity(book);
        Map<String, Object> bm = row("_id", 3L, "_book", bookId,
                "chapter_index", 2L, "char_offset", 50L, "end_offset", 80L,
                "kind", 1L, "chapter_title", "第二章", "excerpt", "划线一句",
                "note", "备注甲", "anchor", "划线一句后文",
                "create_time", 1000L, "update_time", 1000L);
        Map<String, List<Map<String, Object>>> tables =
                new LinkedHashMap<String, List<Map<String, Object>>>();
        tables.put("books", Arrays.asList(book));
        tables.put("bookmarks", Arrays.asList(bm));
        Map<String, Object> doc = BackupLogic.buildDocument(tables, null, null,
                "", 123L, "2.3.59", 14);
        String json = Json.stringify(doc);
        check("backup includes bookmarks", json.contains("bookmarks")
                && json.contains("备注甲"));
        Map<String, Object> parsed = BackupLogic.validate(Json.parse(json));
        Map<String, List<Map<String, Object>>> empty =
                new LinkedHashMap<String, List<Map<String, Object>>>();
        BackupLogic.Plan fresh = BackupLogic.plan(empty, parsed);
        check("backup bookmark insert", fresh.of("bookmarks").insert == 1
                && fresh.of("books").insert == 1);
        check("backup summary label",
                BackupLogic.summaryLine(fresh, parsed).contains("书签笔记"));

        Map<String, List<Map<String, Object>>> same =
                new LinkedHashMap<String, List<Map<String, Object>>>();
        same.put("books", Arrays.asList(book));
        same.put("bookmarks", Arrays.asList(bm));
        BackupLogic.Plan again = BackupLogic.plan(same, parsed);
        check("backup bookmark reimport skip",
                again.of("bookmarks").skip == 1
                        && again.of("bookmarks").update == 0);

        Map<String, Object> newerNote = row("_id", 3L, "_book", bookId,
                "chapter_index", 2L, "char_offset", 50L, "end_offset", 80L,
                "kind", 1L, "chapter_title", "第二章", "excerpt", "划线一句",
                "note", "备注乙", "anchor", "划线一句后文",
                "create_time", 1000L, "update_time", 9000L);
        Map<String, List<Map<String, Object>>> newerTables =
                new LinkedHashMap<String, List<Map<String, Object>>>();
        newerTables.put("books", Arrays.asList(book));
        newerTables.put("bookmarks", Arrays.asList(newerNote));
        Map<String, Object> newerDoc = BackupLogic.buildDocument(newerTables,
                null, null, "", 456L, "2.3.59", 14);
        BackupLogic.Plan updated = BackupLogic.plan(same,
                BackupLogic.validate(Json.parse(Json.stringify(newerDoc))));
        check("backup newer note updates",
                updated.of("bookmarks").update == 1);
        BackupLogic.Plan kept = BackupLogic.plan(newerTables, parsed);
        check("old backup keeps newer note",
                kept.of("bookmarks").update == 0
                        && kept.of("bookmarks").skip == 1);

        Map<String, List<Map<String, Object>>> oldTables =
                new LinkedHashMap<String, List<Map<String, Object>>>();
        oldTables.put("books", Arrays.asList(book));
        Map<String, Object> oldDoc = BackupLogic.buildDocument(oldTables,
                null, null, "", 99L, "2.3.58", 13);
        @SuppressWarnings("unchecked")
        Map<String, Object> oldTablesOut =
                (Map<String, Object>) oldDoc.get("tables");
        oldTablesOut.remove("bookmarks");
        Map<String, Object> oldParsed = BackupLogic.validate(
                Json.parse(Json.stringify(oldDoc)));
        BackupLogic.Plan oldPlan = BackupLogic.plan(same, oldParsed);
        check("old backup without bookmarks compatible",
                oldPlan.of("bookmarks").insert == 0
                        && oldPlan.of("bookmarks").update == 0
                        && oldPlan.of("books").skip == 1);
        check("bookmark identity needs book",
                !BackupLogic.identityUsable("bookmarks",
                        row("chapter_index", 0L, "char_offset", 0L,
                                "excerpt", "x")));

        String reader = read("src/main/java/com/taotao/wanxiang/reader/"
                + "ReaderActivity.java");
        check("reader bookmark wired", reader.contains("btn(\"书签\")")
                && reader.contains("showBookmarkMenu")
                && reader.contains("addBookmarkHere")
                && reader.contains("showHighlightPicker")
                && reader.contains("jumpToBookmark")
                && reader.contains("deleteBookmark")
                && reader.contains("ACTION_CREATE_DOCUMENT")
                && reader.contains("REQUEST_EXPORT_MD"));
        String view = read("src/main/java/com/taotao/wanxiang/reader/"
                + "ReaderView.java");
        String gl = read("src/main/java/com/taotao/wanxiang/reader/"
                + "GlCurlView.java");
        check("long press both paths", view.contains("onLongPress")
                && view.contains("LONG_PRESS_MS")
                && gl.contains("onLongPress")
                && gl.contains("ReaderView.LONG_PRESS_MS"));
        String store = read("src/main/java/com/taotao/wanxiang/data/"
                + "BackupStore.java");
        check("backup store remaps bookmark book",
                store.contains("\"bookmarks\".equals(t.name)"));
        String gradle = read("app/build.gradle");
        check("versionCode 121", gradle.contains("versionCode = 121"));
        check("versionName 2.3.65",
                gradle.contains("versionName = \"2.3.65\""));
        String manifest = read("src/main/AndroidManifest.xml");
        check("manifest 121 2.3.65",
                manifest.contains("android:versionCode=\"121\"")
                        && manifest.contains("android:versionName=\"2.3.65\""));

        System.out.println("BookmarkV2359Test failures=" + failures);
        if (failures > 0) System.exit(1);
    }
}
