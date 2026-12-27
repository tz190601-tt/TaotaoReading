package com.taotao.wanxiang.data;

import com.taotao.wanxiang.util.Json;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class BackupIntegrityTest {
    private static Map<String, Object> doc(Map<String, List<Map<String, Object>>> rows) {
        return BackupLogic.validate(Json.parse(Json.stringify(
                BackupLogic.buildDocument(rows, null, null, "", 1, "test", 15))));
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static Map<String, Object> config(long id, String name) {
        return Map.of("_id", id, "source", "https://example.org/" + name, "name", name,
                "add_time", 5L);
    }

    private static Map<String, Object> site(String name) {
        return Map.of("_config", "https://example.org/" + name + "|" + name, "key", "demo:hd");
    }

    private static Map<String, Object> history(String key, long time) {
        return Map.of("site_key", key, "vod_id", "42", "episode_name", "第一集",
                "line_name", "A", "update_time", time);
    }

    private static void videos() {
        Map<String, List<Map<String, Object>>> existing = new LinkedHashMap<>();
        existing.put("video_configs", List.of(config(7, "other"), config(2, "main")));
        existing.put("video_sites", List.of(site("other"), site("main")));
        Map<String, List<Map<String, Object>>> backup = new LinkedHashMap<>();
        backup.put("video_configs", List.of(config(7, "main")));
        backup.put("video_sites", List.of(site("main")));
        for (String table : List.of("watch_history", "episode_progress", "video_favorites")) {
            existing.put(table, List.of(history("7:demo:hd", 99), history("2:demo:hd", 30)));
            backup.put(table, List.of(history("7:demo:hd", 40)));
        }
        BackupLogic.Plan plan = BackupLogic.plan(existing, doc(backup));
        check(plan.of("watch_history").update == 1 && plan.of("episode_progress").update == 1,
                "compare progress only after remapping config IDs");
        check(plan.of("video_favorites").skip == 1, "same favorite after remap");
        for (BackupLogic.Action a : plan.actions) {
            check(a.existing != null && "2:demo:hd".equals(a.existing.get("site_key")),
                    "must not update unrelated config with reused id");
        }
        existing.put("watch_history", List.of(history("2:demo:hd", 60)));
        check(BackupLogic.plan(existing, doc(backup)).of("watch_history").skip == 1,
                "newer local history wins");
        backup.put("watch_history", List.of(history("98:demo:hd", 40)));
        BackupLogic.Plan missing = BackupLogic.plan(existing, doc(backup));
        check(missing.of("watch_history").skip == 1 && missing.of("watch_history").insert == 0,
                "orphan must not guess a local config");
        backup.put("video_configs", List.of(config(7, "main"), config(8, "other")));
        backup.put("video_sites", List.of(site("main"), site("other")));
        backup.put("watch_history", List.of(history("demo:hd", 40)));
        check(BackupLogic.plan(existing, doc(backup)).of("watch_history").skip == 1,
                "ambiguous legacy key");
    }

    private static void privacy() {
        String url = "https://example.org/path?id=17&token=private-a&%73ign=private-b#part";
        String clean = "https://example.org/path?id=17#part";
        Map<String, Object> book = Map.of("_id", 5L, "book_url", url, "source_url", url,
                "toc_url", url, "name", "Book");
        Map<String, List<Map<String, Object>>> rows = new LinkedHashMap<>();
        rows.put("books", List.of(book));
        rows.put("chapters", List.of(Map.of("_book", "0|url:" + url, "idx", 0, "url", url)));
        rows.put("sources", List.of(Map.of("source_url", url, "raw_json",
                Json.stringify(Map.of("bookSourceUrl", url, "header", "{\"api_key\":\"private-c\"}")))));
        rows.put("video_configs", List.of(Map.of("source", url, "name", "config", "_id", 3)));
        rows.put("video_sites", List.of(Map.of("_config", url + "|config", "key", "a",
                "api", url, "ext", "{\"auth\":\"private-d\"}")));
        rows.put("music_sources", List.of(Map.of("id", "m", "base_url", url,
                "config_url", url, "search", "/q?api_key=private-e&lang=zh")));
        Map<String, Object> doc = doc(rows);
        check(!Json.stringify(doc).contains("private-"), "no URL secrets or nested credentials");
        check(clean.equals(BackupLogic.rowsOf(doc, "books").get(0).get("book_url")),
                "keep non-secret query and fragment");
        check(("0|url:" + clean).equals(BackupLogic.rowsOf(doc, "chapters").get(0).get("_book")),
                "chapter reference matches cleaned parent");
        check((clean + "|config").equals(BackupLogic.rowsOf(doc, "video_sites").get(0).get("_config")),
                "site reference matches cleaned parent");
        check(("https://example.org/path?id=17").equals(BackupLogic.stripUrlCredentials(
                "https://private-user:private-pass@example.org/path?id=17#access_token=private-f")),
                "remove URL userinfo and secret fragments");
        Map<String, Object> source = new LinkedHashMap<>(rows.get("sources").get(0));
        source.put("add_time", 12L);
        BackupLogic.Plan plan = BackupLogic.plan(rows, doc(Map.of("sources", List.of(source))));
        check(plan.of("sources").insert == 0 && plan.of("sources").update == 1,
                "match a source after redaction");
        Map<String, Object> restored = plan.actions.get(0).row;
        check(url.equals(restored.get("source_url")) && source.get("raw_json").equals(restored.get("raw_json")),
                "preserve working local addresses and headers");
        try {
            doc(Map.of("sources", List.of(source, Map.of("source_url", clean))));
            throw new AssertionError("addresses collapse silently");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("脱敏") && !expected.getMessage().contains("private-"),
                    "address collision is explicit without exposing the credentials");
        }
    }

    private static void chapters() {
        Map<String, Object> book = Map.of("name", "A", "last_read_time", 1, "total_chapters", 2);
        String ref = BackupLogic.bookIdentity(book);
        Map<String, Object> first = Map.of("_book", ref, "idx", 0, "url", "old");
        Map<String, Object> second = Map.of("_book", ref, "idx", 1, "url", "old2");
        Map<String, List<Map<String, Object>>> existing =
                Map.of("books", List.of(book), "chapters", List.of(first, second));
        Map<String, List<Map<String, Object>>> backup = new LinkedHashMap<>();
        backup.put("books", List.of(Map.of("name", "A", "last_read_time", 2, "total_chapters", 2)));
        Map<String, Object> replacement = Map.of("_book", ref, "idx", 0, "url", "new");
        for (List<Map<String, Object>> rows : List.of(Collections.<Map<String, Object>>emptyList(),
                List.of(replacement), List.of(replacement, replacement))) {
            backup.put("chapters", rows);
            BackupLogic.Plan partial = BackupLogic.plan(existing, doc(backup));
            check(partial.preservedParents == 1 && partial.of("chapters").update == 0,
                    "partial or duplicate data protects the local directory");
        }
        backup.put("chapters", List.of(replacement, second));
        BackupLogic.Plan full = BackupLogic.plan(existing, doc(backup));
        check(full.preservedParents == 0 && full.of("chapters").update == 2
                && full.of("chapters").insert == 0, "complete directory updates in place");
    }

    private static void sizeLimit() {
        BackupLogic.Table books = BackupLogic.table("books");
        BackupLogic.checkRowCount(books, books.cap - 1);
        BackupLogic.checkRowCount(books, books.cap);
        check(BackupLogic.encodeExport("汉字").length == 6, "count UTF-8 bytes");
        List<Map<String, Object>> tooMany = Collections.nCopies(
                BackupLogic.table("books").cap + 1, Map.of("name", "test"));
        try {
            doc(Map.of("books", tooMany));
            throw new AssertionError("oversize export silently truncated");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("书架"), "identify oversized table");
        }
    }

    public static void main(String[] args) {
        videos();
        chapters();
        privacy();
        sizeLimit();
        System.out.println("BackupIntegrityTest passed");
    }
}
