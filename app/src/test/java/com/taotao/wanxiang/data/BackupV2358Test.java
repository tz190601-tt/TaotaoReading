package com.taotao.wanxiang.data;

import com.taotao.wanxiang.util.Json;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

public final class BackupV2358Test {

    private static int failures = 0;

    private BackupV2358Test() {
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
        Map<String, Object> row = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            row.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return row;
    }

    @SafeVarargs
    private static List<Map<String, Object>> rows(Map<String, Object>... items) {
        return new ArrayList<Map<String, Object>>(Arrays.asList(items));
    }

    private static Map<String, List<Map<String, Object>>> sampleTables() {
        Map<String, List<Map<String, Object>>> tables =
                new LinkedHashMap<String, List<Map<String, Object>>>();
        Map<String, Object> book = row("_id", 7L, "name", "活着", "author", "余华",
                "type", 1L, "source_url", "https://src.example",
                "book_url", "https://src.example/book/1", "toc_url", "",
                "total_chapters", 10L, "last_chapter_index", 3L,
                "last_read_offset", 120L, "last_read_anchor", "锚点文字",
                "last_read_time", 2000L, "add_time", 1000L, "cover_url", "",
                "intro", "简介", "local_path", "", "charset", "",
                "last_chapter_title", "第三章", "local_kind", 0L);
        tables.put("books", rows(book));
        tables.put("chapters", rows(row("_book", BackupLogic.bookIdentity(book),
                "idx", 0L, "title", "第一章", "url", "https://src.example/c1",
                "start_offset", 0L, "end_offset", 0L)));
        tables.put("sources", rows(row("source_url", "https://src.example",
                "name", "示例源", "group_name", "", "enabled", 1L, "add_time", 500L,
                "raw_json", "{\"bookSourceUrl\":\"https://src.example\","
                        + "\"header\":\"{\\\"Cookie\\\":\\\"session=abc\\\"}\","
                        + "\"loginUrl\":\"https://src.example/login\","
                        + "\"nested\":{\"Authorization\":\"Bearer xyz\","
                        + "\"keep\":\"yes\"}}")));
        tables.put("replace_rules", rows(row("name", "去广告", "pattern", "广告",
                "replacement", "", "enabled", 1L, "group_name", "净化")));
        tables.put("reading_time", rows(row("book_key", "活着", "book_name", "活着",
                "type", 0L, "day", 20261223L, "seconds", 600L)));
        tables.put("video_configs", rows(row("_id", 3L, "name", "影视仓",
                "source", "https://cfg.example/tv.json", "add_time", 500L,
                "raw_json", "{\"sites\":[]}", "parses_json", "[]")));
        tables.put("video_sites", rows(row("_config",
                "https://cfg.example/tv.json|影视仓", "key", "site1",
                "name", "站点一", "type", 1L, "api", "https://api.example",
                "searchable", 1L, "filterable", 1L, "timeout_ms", 12000L,
                "header_json", "{\"Cookie\":\"a=b\",\"User-Agent\":\"UA\"}",
                "categories_json", "[]", "ext", "", "enabled", 1L)));
        tables.put("video_favorites", rows(row("site_key", "site1",
                "vod_id", "42", "name", "某剧", "pic", "", "add_time", 700L)));
        tables.put("watch_history", rows(row("site_key", "site1", "vod_id", "42",
                "name", "某剧", "pic", "", "line_name", "线路一",
                "episode_name", "第2集", "position_ms", 30000L,
                "duration_ms", 60000L, "update_time", 3000L)));
        tables.put("episode_progress", rows(row("site_key", "site1",
                "vod_id", "42", "line_name", "线路一", "episode_name", "第2集",
                "position_ms", 30000L, "duration_ms", 60000L, "watched", 0L,
                "update_time", 3000L)));
        tables.put("music_tracks", rows(row("_id", 9L, "kind", 0L,
                "source_key", "local:/music/a.mp3", "source_id", "",
                "track_id", "", "uri", "content://media/1", "title", "歌",
                "artist", "歌手", "album", "专辑", "duration_ms", 200000L,
                "cover_url", "", "lyrics_url", "", "liked_at", 4000L,
                "last_played_at", 5000L, "add_time", 1000L, "available", 1L,
                "rg_present", 1L, "rg_gain_db", -3.5, "rg_peak", 0.9,
                "play_count", 5L, "lyric_offset_ms", 500L,
                "play_url", "https://signed.example/x?token=secret",
                "lyrics_uri", "content://lyrics/1")));
        tables.put("music_playlists", rows(row("_id", 4L, "name", "通勤",
                "add_time", 1000L, "update_time", 2000L)));
        tables.put("music_playlist_items", rows(row("_playlist", "通勤",
                "_track", "local:/music/a.mp3", "sort_order", 0L)));
        tables.put("music_sources", rows(row("id", "ms1", "name", "曲库",
                "base_url", "https://music.example", "search", "/search",
                "play", "/play", "media_hosts", "music.example",
                "protocol_version", 2L, "mapping_json", "{\"token\":\"abc\"}",
                "enabled", 1L, "sort_order", 0L, "config_url", "",
                "add_time", 500L)));
        return tables;
    }

    public static void main(String[] args) throws Exception {
        Map<String, Object> mainPrefs = new LinkedHashMap<String, Object>();
        mainPrefs.put("night_mode", 2);
        mainPrefs.put("app_theme", "sky");
        mainPrefs.put("music_cmd_token", "do-not-export");
        mainPrefs.put("db_corrupt_backup_path", "/data/x");
        mainPrefs.put("srcstats_v1_abc", "stats");
        mainPrefs.put("music_tree_uris", "content://tree/1");
        mainPrefs.put("home_hidden_items", "book:7");
        mainPrefs.put("shelf_groups", "should-not-pass-through");
        Map<String, Object> readerPrefs = new LinkedHashMap<String, Object>();
        readerPrefs.put("fontSizeSp", 18f);
        readerPrefs.put("mig_typo_v108", true);

        String groupsEncoded = "g\t"
                + java.util.Base64.getUrlEncoder().withoutPadding()
                        .encodeToString("在读".getBytes(StandardCharsets.UTF_8))
                + "\nb\t7\t"
                + java.util.Base64.getUrlEncoder().withoutPadding()
                        .encodeToString("在读".getBytes(StandardCharsets.UTF_8))
                + "\n";
        Map<String, Object> doc = BackupLogic.buildDocument(sampleTables(),
                mainPrefs, readerPrefs, groupsEncoded, 123456L, "2.3.59", 13);
        String json = Json.stringify(doc);
        check("export strips cmd token", !json.contains("do-not-export"));
        check("export strips cookie value", !json.contains("session=abc"));
        check("export strips authorization", !json.contains("Bearer xyz"));
        check("export strips header cookie", !json.contains("\"a=b\""));
        check("export strips signed play url", !json.contains("signed.example"));
        check("export strips mapping token", !json.contains("\"abc\""));
        check("export keeps source config", json.contains("bookSourceUrl"));
        check("export keeps user agent", json.contains("User-Agent"));
        check("export drops tree uris", !json.contains("content://tree/1"));
        check("export drops hidden items pref",
                !json.contains("should-not-pass-through"));

        Map<String, Object> parsed = BackupLogic.validate(Json.parse(json));
        check("validate ok", parsed != null);
        boolean rejected = false;
        try {
            BackupLogic.validate(Json.parse("{\"app\":\"other\",\"format\":1,"
                    + "\"tables\":{}}"));
        } catch (IllegalArgumentException e) {
            rejected = true;
        }
        check("validate rejects foreign file", rejected);
        rejected = false;
        try {
            BackupLogic.validate(Json.parse("{\"app\":\"taotao-wanxiang\","
                    + "\"format\":99,\"tables\":{}}"));
        } catch (IllegalArgumentException e) {
            rejected = true;
        }
        check("validate rejects future format", rejected);

        Map<String, List<Map<String, Object>>> empty =
                new LinkedHashMap<String, List<Map<String, Object>>>();
        BackupLogic.Plan fresh = BackupLogic.plan(empty, parsed);
        check("fresh import inserts all", fresh.totalInsert() == 14
                && fresh.totalUpdate() == 0 && fresh.totalSkip() == 0);
        check("fresh settings counted", fresh.settingsMain == 2
                && fresh.settingsReader == 1);
        check("summary mentions settings overwrite",
                BackupLogic.summaryLine(fresh, parsed).contains("将覆盖"));

        Map<String, List<Map<String, Object>>> same = sampleTables();
        BackupLogic.Plan again = BackupLogic.plan(same, parsed);
        check("reimport same data all skip", again.totalInsert() == 0
                && again.totalUpdate() == 0 && again.totalSkip() == 14);

        Map<String, List<Map<String, Object>>> newerLocal = sampleTables();
        newerLocal.get("books").get(0).put("last_read_time", 9000L);
        newerLocal.get("books").get(0).put("last_chapter_index", 8L);
        newerLocal.get("watch_history").get(0).put("update_time", 9000L);
        newerLocal.get("watch_history").get(0).put("position_ms", 55000L);
        BackupLogic.Plan keepNewer = BackupLogic.plan(newerLocal, parsed);
        check("old backup does not overwrite newer progress",
                keepNewer.totalUpdate() == 0);

        Map<String, List<Map<String, Object>>> olderLocal = sampleTables();
        olderLocal.get("books").get(0).put("last_read_time", 100L);
        olderLocal.get("books").get(0).put("last_chapter_index", 0L);
        olderLocal.get("reading_time").get(0).put("seconds", 60L);
        olderLocal.get("music_tracks").get(0).put("play_count", 1L);
        olderLocal.get("music_tracks").get(0).put("liked_at", 0L);
        olderLocal.get("music_tracks").get(0).put("title", "");
        BackupLogic.Plan takeNewer = BackupLogic.plan(olderLocal, parsed);
        check("newer backup updates progress", takeNewer.totalUpdate() == 3);
        Map<String, Object> mergedBook = null;
        Map<String, Object> mergedTrack = null;
        for (BackupLogic.Action a : takeNewer.actions) {
            if ("books".equals(a.table)) mergedBook = a.row;
            if ("music_tracks".equals(a.table)) mergedTrack = a.row;
        }
        check("merged book takes backup chapter",
                mergedBook != null
                        && BackupLogic.num(mergedBook, "last_chapter_index") == 3);
        check("merged track max play count and liked",
                mergedTrack != null
                        && BackupLogic.num(mergedTrack, "play_count") == 5
                        && BackupLogic.num(mergedTrack, "liked_at") == 4000
                        && "歌".equals(BackupLogic.str(mergedTrack, "title")));

        Map<String, Object> groups = Json.asObject(parsed.get("shelf_groups"));
        Map<String, Long> idByIdentity = new HashMap<String, Long>();
        String bookId = BackupLogic.bookIdentity(sampleTables().get("books").get(0));
        idByIdentity.put(bookId, 99L);
        String mergedGroups = BackupLogic.mergeShelfGroups("", groups, idByIdentity);
        check("shelf groups remap to new book id",
                mergedGroups.contains("b\t99\t"));
        String localGroups = "g\t"
                + java.util.Base64.getUrlEncoder().withoutPadding()
                        .encodeToString("本地组".getBytes(StandardCharsets.UTF_8))
                + "\nb\t99\t"
                + java.util.Base64.getUrlEncoder().withoutPadding()
                        .encodeToString("本地组".getBytes(StandardCharsets.UTF_8))
                + "\n";
        String keptLocal = BackupLogic.mergeShelfGroups(localGroups, groups,
                idByIdentity);
        check("shelf groups keep local assignment",
                keptLocal.contains("b\t99\t")
                        && keptLocal.indexOf("b\t99\t")
                                == keptLocal.lastIndexOf("b\t99\t"));

        check("pref denylist", !BackupLogic.prefKeyAllowed("music_cmd_token")
                && !BackupLogic.prefKeyAllowed("db_corrupt_notice_pending")
                && BackupLogic.prefKeyAllowed("night_mode"));
        check("strip credentials nested",
                BackupLogic.stripCredentialsJson(
                        "{\"a\":{\"cookie\":\"x\",\"b\":1}}")
                        .equals("{\"a\":{\"b\":1}}"));

        migrationChain();

        String mine = read("src/main/java/com/taotao/wanxiang/ui/MinePage.java");
        check("mine backup rows wired", mine.contains("导出备份")
                && mine.contains("导入备份")
                && mine.contains("REQ_BACKUP_EXPORT")
                && mine.contains("confirmBackupImport"));
        String main = read("src/main/java/com/taotao/wanxiang/MainActivity.java");
        check("main backup routing", main.contains("REQ_BACKUP_IMPORT = 1009")
                && main.contains("handleBackupImportResult"));
        String shelf = read("src/main/java/com/taotao/wanxiang/ui/BookshelfPage.java");
        check("shelf undo wired", shelf.contains("UndoBar.show")
                && shelf.contains("moveToTrash"));
        String music = read("src/main/java/com/taotao/wanxiang/music/MusicPage.java");
        check("music undo wired x3",
                music.split("UndoBar.show", -1).length - 1 == 3);
        String gradle = read("app/build.gradle");
        check("versionCode 127", gradle.contains("versionCode = 127"));
        check("versionName 2.3.71",
                gradle.contains("versionName = \"2.3.71\""));
        String manifest = read("src/main/AndroidManifest.xml");
        check("manifest 127 2.3.71",
                manifest.contains("android:versionCode=\"127\"")
                        && manifest.contains("android:versionName=\"2.3.71\""));

        if (failures > 0) {
            System.out.println("BackupV2358Test failures=" + failures);
            System.exit(1);
        }
        System.out.println("BackupV2358Test all ok");
    }

    private static Map<String, Set<String>> schemaFromSql() throws Exception {
        Map<String, Set<String>> schema = new LinkedHashMap<String, Set<String>>();
        for (Field f : DbHelper.class.getDeclaredFields()) {
            if (!f.getName().startsWith("SQL_")) continue;
            f.setAccessible(true);
            String sql = String.valueOf(f.get(null));
            int open = sql.indexOf('(');
            int close = sql.lastIndexOf(')');
            String head = sql.substring(0, open).trim();
            String table = head.substring(head.lastIndexOf(' ') + 1);
            Set<String> cols = new TreeSet<String>();
            for (String part : sql.substring(open + 1, close).split(",")) {
                String token = part.trim().split("\\s+")[0];
                if (token.isEmpty() || token.equalsIgnoreCase("PRIMARY")
                        || token.equalsIgnoreCase("UNIQUE")
                        || token.equalsIgnoreCase("CHECK")) {
                    continue;
                }
                cols.add(token);
            }
            schema.put(table, cols);
        }
        return schema;
    }

    private static void migrationChain() throws Exception {
        Map<String, Set<String>> v13 = schemaFromSql();
        check("v15 schema tables", v13.size() == 20);
        Set<String> musicTables = new HashSet<String>(Arrays.asList(
                "music_tracks", "music_playlists", "music_playlist_items",
                "music_queue", "music_playback_state", "music_sources"));
        Map<Integer, Set<String>> addedAt = new HashMap<Integer, Set<String>>();
        addedAt.put(2, new HashSet<String>(Arrays.asList("replace_rules")));
        addedAt.put(3, new HashSet<String>(Arrays.asList(
                "downloads", "downloaded_chapters")));
        addedAt.put(6, new HashSet<String>(Arrays.asList("reading_time")));
        addedAt.put(8, new HashSet<String>(Arrays.asList("video_configs",
                "video_sites", "video_favorites", "watch_history",
                "episode_progress")));
        addedAt.put(9, musicTables);
        addedAt.put(14, new HashSet<String>(Arrays.asList("bookmarks")));
        Map<String, Integer> columnAddedAt = new HashMap<String, Integer>();
        columnAddedAt.put("sources.health_status", 4);
        columnAddedAt.put("sources.health_ms", 4);
        columnAddedAt.put("sources.health_time", 4);
        columnAddedAt.put("replace_rules.group_name", 5);
        columnAddedAt.put("books.last_read_anchor", 7);
        columnAddedAt.put("books.local_kind", 7);
        columnAddedAt.put("music_tracks.play_url", 10);
        columnAddedAt.put("music_tracks.lyrics_url", 10);
        columnAddedAt.put("music_sources.protocol_version", 10);
        columnAddedAt.put("music_sources.mapping_json", 10);
        columnAddedAt.put("music_tracks.lyrics_uri", 11);
        columnAddedAt.put("music_tracks.rg_present", 12);
        columnAddedAt.put("music_tracks.rg_gain_db", 12);
        columnAddedAt.put("music_tracks.rg_peak", 12);
        columnAddedAt.put("music_tracks.play_count", 13);
        columnAddedAt.put("music_tracks.lyric_offset_ms", 13);
        columnAddedAt.put("music_sources.operations_json", 15);

        for (int old = 1; old <= 14; old++) {
            Map<String, Set<String>> schema =
                    new LinkedHashMap<String, Set<String>>();
            for (Map.Entry<String, Set<String>> e : v13.entrySet()) {
                boolean exists = true;
                for (Map.Entry<Integer, Set<String>> a : addedAt.entrySet()) {
                    if (a.getValue().contains(e.getKey()) && old < a.getKey()) {
                        exists = false;
                    }
                }
                if (!exists) continue;
                Set<String> cols = new TreeSet<String>();
                for (String col : e.getValue()) {
                    Integer at = columnAddedAt.get(e.getKey() + "." + col);
                    if (at == null || old >= at) cols.add(col);
                }
                schema.put(e.getKey(), cols);
            }
            List<String> steps = DbHelper.migrationSteps(old);
            for (int pass = 0; pass < 2; pass++) {
                for (String step : steps) {
                    if (step.startsWith("table:")) {
                        String table = step.substring(6);
                        if (!schema.containsKey(table)) {
                            schema.put(table, new TreeSet<String>(
                                    v13.get(table)));
                        }
                    } else if (step.equals("music_tables")) {
                        for (String table : musicTables) {
                            if (!schema.containsKey(table)) {
                                schema.put(table, new TreeSet<String>(
                                        v13.get(table)));
                            }
                        }
                    } else if (step.startsWith("column:")) {
                        String rest = step.substring(7);
                        int dot = rest.indexOf('.');
                        Set<String> cols = schema.get(rest.substring(0, dot));
                        check("v" + old + " column step table exists " + step,
                                cols != null);
                        if (cols != null) cols.add(rest.substring(dot + 1));
                    }
                }
            }
            boolean complete = schema.keySet().equals(v13.keySet());
            if (complete) {
                for (String table : v13.keySet()) {
                    if (!schema.get(table).containsAll(v13.get(table))) {
                        complete = false;
                    }
                }
            }
            check("migration v" + old + " -> v15 complete", complete);
        }
        check("migration v15 no steps", DbHelper.migrationSteps(15).isEmpty());
        check("db version 15", DbHelper.DB_VERSION == 15);
    }
}
