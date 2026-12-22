package com.taotao.wanxiang.data;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class DbV9InvariantTest {
    private static int failed;
    private static void check(String name, boolean ok) {
        if (!ok) { failed++; System.out.println("FAIL " + name); }
    }
    private static String read(String rel) {
        String[] prefixes = {"", "app/", "../", "../../"};
        for (String prefix : prefixes) {
            File f = new File(prefix + rel);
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
    public static void main(String[] args) {
        String db = read("src/main/java/com/taotao/wanxiang/data/DbHelper.java");
        check("db readable", !db.isEmpty());
        check("version 9", db.contains("DB_VERSION = 9"));
        String[] tables = {"music_tracks", "music_playlists",
                "music_playlist_items", "music_queue",
                "music_playback_state", "music_sources"};
        for (String table : tables) {
            check("table " + table, db.contains(table));
        }
        check("upgrade additive", db.contains("oldVersion < 9"));
        String manifest = read("src/main/AndroidManifest.xml");
        check("manifest music", manifest.contains("MusicPlaybackService")
                && manifest.contains("MusicSourcesActivity")
                && manifest.contains("MusicPlayerActivity")
                && manifest.contains("FOREGROUND_SERVICE_MEDIA_PLAYBACK"));
        System.out.println("DbV9InvariantTest failed=" + failed);
        if (failed > 0) System.exit(1);
    }
}
