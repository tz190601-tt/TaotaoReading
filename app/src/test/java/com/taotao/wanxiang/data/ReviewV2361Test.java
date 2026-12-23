package com.taotao.wanxiang.data;

import com.taotao.wanxiang.music.LyricOffset;
import com.taotao.wanxiang.music.MusicLogic;
import com.taotao.wanxiang.util.FriendlyError;
import com.taotao.wanxiang.util.Json;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ReviewV2361Test {

    private static int failures = 0;

    private ReviewV2361Test() {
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

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            out.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> docWith(
            Map<String, List<Map<String, Object>>> tables) {
        Map<String, List<Map<String, Object>>> all =
                new LinkedHashMap<String, List<Map<String, Object>>>();
        for (BackupLogic.Table t : BackupLogic.TABLES) {
            all.put(t.name, tables.containsKey(t.name)
                    ? tables.get(t.name)
                    : new ArrayList<Map<String, Object>>());
        }
        Map<String, Object> doc = BackupLogic.buildDocument(all, null, null,
                "", 1L, "2.3.61", 14);
        return (Map<String, Object>) Json.parse(Json.stringify(doc));
    }

    public static void main(String[] args) {
        Map<String, Object> bookLocal = row("_id", 7L, "name", "活着",
                "author", "余华", "book_url", "https://a.example/book/1",
                "source_url", "https://a.example", "type", 1L,
                "last_read_time", 100L, "add_time", 10L);
        String bookId = BackupLogic.bookIdentity(bookLocal);
        Map<String, Object> bookIncoming = row("name", "活着",
                "author", "余华", "book_url", "https://a.example/book/1",
                "source_url", "https://b.example", "type", 1L,
                "last_read_time", 200L, "add_time", 10L);
        Map<String, Object> chapterLocal = row("_book", bookId, "idx", 0L,
                "title", "第一章", "url", "https://a.example/c1");
        Map<String, Object> chapterIncoming = row("_book", bookId,
                "idx", 0L, "title", "第一章",
                "url", "https://b.example/c1");
        Map<String, List<Map<String, Object>>> existing =
                new LinkedHashMap<String, List<Map<String, Object>>>();
        existing.put("books", Arrays.asList(bookLocal));
        existing.put("chapters", Arrays.asList(chapterLocal));
        Map<String, List<Map<String, Object>>> incoming =
                new LinkedHashMap<String, List<Map<String, Object>>>();
        incoming.put("books", Arrays.asList(bookIncoming));
        incoming.put("chapters", Arrays.asList(chapterIncoming));
        BackupLogic.Plan plan = BackupLogic.plan(existing,
                docWith(incoming));
        boolean chapterFresh = false;
        for (BackupLogic.Action a : plan.actions) {
            if ("chapters".equals(a.table) && a.freshParent
                    && a.existing == null
                    && "https://b.example/c1".equals(
                            BackupLogic.str(a.row, "url"))) {
                chapterFresh = true;
            }
        }
        check("book update refreshes chapters", chapterFresh);
        check("chapter counted insert",
                plan.of("chapters").insert == 1
                        && plan.of("chapters").skip == 0);

        Map<String, Object> dupOld = row("name", "活着", "author", "余华",
                "book_url", "https://a.example/book/1", "type", 1L,
                "last_read_time", 50L);
        Map<String, Object> dupNew = row("name", "活着", "author", "余华",
                "book_url", "https://a.example/book/1", "type", 1L,
                "last_read_time", 300L);
        Map<String, List<Map<String, Object>>> dupIncoming =
                new LinkedHashMap<String, List<Map<String, Object>>>();
        dupIncoming.put("books", Arrays.asList(dupOld, dupNew));
        BackupLogic.Plan dupPlan = BackupLogic.plan(existing,
                docWith(dupIncoming));
        boolean dupNewWins = false;
        for (BackupLogic.Action a : dupPlan.actions) {
            if ("books".equals(a.table)
                    && BackupLogic.num(a.row, "last_read_time") == 300L) {
                dupNewWins = true;
            }
        }
        check("duplicate incoming keeps newer", dupNewWins);
        check("duplicate counted skip", dupPlan.of("books").skip == 1);

        check("identity reading_time empty key rejected",
                !BackupLogic.identityUsable("reading_time",
                        row("book_key", "", "type", 0L, "day", 20261223L)));
        check("identity favorite empty vod rejected",
                !BackupLogic.identityUsable("video_favorites",
                        row("site_key", "s1", "vod_id", "")));
        check("identity chapter negative rejected",
                !BackupLogic.identityUsable("chapters",
                        row("_book", bookId, "idx", -1L)));
        check("identity bookmark bad kind rejected",
                !BackupLogic.identityUsable("bookmarks",
                        row("_book", bookId, "kind", 9L,
                                "chapter_index", 0L, "char_offset", 0L,
                                "end_offset", 0L)));
        check("identity bookmark reversed rejected",
                !BackupLogic.identityUsable("bookmarks",
                        row("_book", bookId, "kind", 1L,
                                "chapter_index", 0L, "char_offset", 10L,
                                "end_offset", 5L)));
        check("identity track empty key rejected",
                !BackupLogic.identityUsable("music_tracks",
                        row("source_key", "  ")));

        Object stripped = BackupLogic.stripCredentials(
                row("header", "Cookie: session=abc", "name", "源"));
        check("credential string value stripped",
                "".equals(BackupLogic.str(
                        (Map<String, Object>) stripped, "header")));
        check("strip url signed params",
                "https://cdn.example/a.mp3?id=3".equals(
                        BackupLogic.stripUrlCredentials(
                                "https://cdn.example/a.mp3?token=x&id=3"
                                        + "&sign=y")));
        check("strip url keeps normal params",
                "https://cdn.example/c.jpg?w=200&h=300".equals(
                        BackupLogic.stripUrlCredentials(
                                "https://cdn.example/c.jpg?w=200&h=300")));
        Map<String, Object> trackRow = BackupLogic.sanitizeRow(
                "music_tracks", row("source_key", "k1",
                        "uri", "https://cdn.example/a.mp3?token=x",
                        "note", "x"));
        check("sanitize track uri stripped",
                "https://cdn.example/a.mp3".equals(
                        BackupLogic.str(trackRow, "uri")));
        StringBuilder longNote = new StringBuilder();
        for (int i = 0; i < 900; i++) longNote.append('字');
        Map<String, Object> bmRow = BackupLogic.sanitizeRow("bookmarks",
                row("_book", bookId, "kind", 1L, "chapter_index", 0L,
                        "char_offset", 0L, "end_offset", 1L,
                        "note", longNote.toString()));
        check("field cap note", BackupLogic.str(bmRow, "note").length()
                == 500);
        Map<String, Object> prefs = new LinkedHashMap<String, Object>();
        for (int i = 0; i < 600; i++) prefs.put("key_" + i, "v");
        prefs.put("bad", "token=abc");
        check("prefs cap", BackupLogic.sanitizePrefs(prefs).size()
                <= BackupLogic.MAX_PREFS);
        check("prefs credential value dropped",
                !BackupLogic.sanitizePrefs(prefs).containsKey("bad"));

        check("paragraphs empty range",
                BookmarkLogic.paragraphsOf("第一段\n第二段", 3, 3).isEmpty());
        check("paragraphs normal range",
                BookmarkLogic.paragraphsOf("第一段\n第二段", 0, 3).size()
                        == 1);
        List<Bookmark> withNull = new ArrayList<Bookmark>();
        withNull.add(null);
        Bookmark bm = new Bookmark();
        bm.chapterIndex = 1;
        withNull.add(bm);
        check("sorted skips null", BookmarkLogic.sorted(withNull).size()
                == 1);
        String emoji = "a\uD83D\uDE00b";
        check("clean surrogate safe",
                BookmarkLogic.clean(emoji, 2).length() == 1);

        MusicLogic.QueueState queue = new MusicLogic.QueueState();
        queue.setQueue(null, Arrays.asList(1L, 2L, 3L, 4L), 0);
        queue.setMode(MusicLogic.MODE_SHUFFLE, new java.util.Random(7));
        List<Integer> beforeOrder =
                new ArrayList<Integer>(queue.shuffleOrder);
        int at = queue.insertNext(9L);
        check("insertNext position", at == 1);
        check("insertNext keeps shuffle size",
                queue.shuffleOrder.size() == 5);
        check("insertNext next in shuffle",
                queue.nextIndex(false) == 1);
        boolean orderKept = true;
        List<Integer> afterOrder =
                new ArrayList<Integer>(queue.shuffleOrder);
        afterOrder.remove(Integer.valueOf(1));
        for (int i = 0; i < beforeOrder.size(); i++) {
            int expected = beforeOrder.get(i) >= 1
                    ? beforeOrder.get(i) + 1 : beforeOrder.get(i);
            if (afterOrder.get(i) != expected) orderKept = false;
        }
        check("insertNext preserves shuffle order", orderKept);
        queue.append(10L);
        check("append keeps shuffle size",
                queue.shuffleOrder.size() == 6
                        && queue.shuffleOrder.get(5) == 5);
        check("move overflow guarded",
                !queue.move(0, Integer.MAX_VALUE));

        check("lyric offset clamp overflow",
                LyricOffset.clampMs(Integer.MAX_VALUE)
                        == LyricOffset.MAX_MS);
        check("friendly error credential junk",
                !FriendlyError.of(new RuntimeException(
                        "failed token=abc123")).contains("abc123"));
        check("friendly error cookie junk",
                !FriendlyError.of(new RuntimeException(
                        "Cookie: session=abc")).contains("abc"));

        String reader = read(
                "src/main/java/com/taotao/wanxiang/reader/ReaderActivity.java");
        check("highlight dedup wired",
                reader.contains("此处已有划线"));
        String downloader = read(
                "src/main/java/com/taotao/wanxiang/data/BookDownloader.java");
        check("downloader detach queued",
                downloader.contains("q.listener == l"));
        check("downloader cancel notifies queued",
                downloader.contains("dropped.add(q)"));
        String undo = read(
                "src/main/java/com/taotao/wanxiang/ui/UndoBar.java");
        check("undo detach expires",
                undo.contains("onViewDetachedFromWindow"));
        check("undo pending identity",
                undo.contains("pendingExpire == expireRef[0]"));
        String service = read("src/main/java/com/taotao/wanxiang/music/"
                + "MusicPlaybackService.java");
        check("queue edit finishes fade",
                service.contains("if (crossfade.isFading()) finishFade();"));
        String backupStore = read(
                "src/main/java/com/taotao/wanxiang/data/BackupStore.java");
        check("backup apply clears chapters on book update",
                backupStore.contains("d.delete(\"chapters\""));
        check("backup apply clears sites on config update",
                backupStore.contains("d.delete(\"video_sites\""));

        String gradle = read("app/build.gradle");
        check("versionCode 124", gradle.contains("versionCode = 124"));
        check("versionName 2.3.68",
                gradle.contains("versionName = \"2.3.68\""));
        String manifest = read("src/main/AndroidManifest.xml");
        check("manifest 124 2.3.68",
                manifest.contains("android:versionCode=\"124\"")
                        && manifest.contains(
                                "android:versionName=\"2.3.68\""));
        String readme = read("../README.md");
        check("readme version",
                readme.contains("`2.3.68`（versionCode 124）"));
        String changelog = read("../CHANGELOG.md");
        check("changelog head",
                changelog.contains("## v2.3.67（versionCode 123）"));

        System.out.println("ReviewV2361Test failures=" + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }
}
