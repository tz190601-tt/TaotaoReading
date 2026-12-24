package com.taotao.wanxiang.music;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import com.taotao.wanxiang.data.DbHelper;

import java.util.ArrayList;
import java.util.List;

public class MusicDao {

    private final DbHelper helper;
    private final Context context;
    private QueueSnapshot savedQueue;

    public MusicDao(Context context) {
        this.context = context.getApplicationContext();
        helper = DbHelper.shared(context);
    }

    private SQLiteDatabase db() {
        return helper.getWritableDatabase();
    }

    public static final class Playlist {
        public long id;
        public String name = "";
        public long updateTime;
    }

    public static final class QueueSnapshot {
        public final List<Long> entryIds = new ArrayList<>();
        public final List<Long> trackIds = new ArrayList<>();
        public long currentEntryId = -1;
        public long positionMs;
        public int mode;
        public long generation;
    }

    public long upsertTrack(MusicTrack t) {
        SQLiteDatabase db = db();
        long existing = -1;
        Cursor c = db.rawQuery("SELECT id, liked_at, last_played_at, add_time, lyrics_uri"
                + " FROM music_tracks WHERE source_key=?", new String[]{t.sourceKey});
        try {
            if (c.moveToFirst()) {
                existing = c.getLong(0);
                if (t.likedAt == 0) t.likedAt = c.getLong(1);
                if (t.lastPlayedAt == 0) t.lastPlayedAt = c.getLong(2);
                if (t.addTime == 0) t.addTime = c.getLong(3);
                if ((t.lyricsUri == null || t.lyricsUri.isEmpty())
                        && c.getString(4) != null) t.lyricsUri = c.getString(4);
            }
        } finally {
            c.close();
        }
        if (t.addTime == 0) t.addTime = System.currentTimeMillis();
        ContentValues v = trackValues(t);
        if (existing > 0) {
            db.update("music_tracks", v, "id=?", new String[]{String.valueOf(existing)});
            t.id = existing;
            rememberKind(t);
            return existing;
        }
        long id = db.insert("music_tracks", null, v);
        t.id = id;
        rememberKind(t);
        return id;
    }

    public int upsertTracks(List<MusicTrack> tracks) {
        SQLiteDatabase db = db();
        int count = 0;
        db.beginTransaction();
        try {
            for (MusicTrack t : tracks) {
                if (upsertTrackInTx(db, t) > 0) count++;
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return count;
    }

    private long upsertTrackInTx(SQLiteDatabase db, MusicTrack t) {
        long existing = -1;
        Cursor c = db.rawQuery("SELECT id, liked_at, last_played_at, add_time, lyrics_uri"
                + " FROM music_tracks WHERE source_key=?", new String[]{t.sourceKey});
        try {
            if (c.moveToFirst()) {
                existing = c.getLong(0);
                if (t.likedAt == 0) t.likedAt = c.getLong(1);
                if (t.lastPlayedAt == 0) t.lastPlayedAt = c.getLong(2);
                if (t.addTime == 0) t.addTime = c.getLong(3);
                if ((t.lyricsUri == null || t.lyricsUri.isEmpty())
                        && c.getString(4) != null) t.lyricsUri = c.getString(4);
            }
        } finally {
            c.close();
        }
        if (t.addTime == 0) t.addTime = System.currentTimeMillis();
        ContentValues v = trackValues(t);
        if (existing > 0) {
            db.update("music_tracks", v, "id=?", new String[]{String.valueOf(existing)});
            t.id = existing;
            rememberKind(t);
            return existing;
        }
        long id = db.insert("music_tracks", null, v);
        t.id = id;
        rememberKind(t);
        return id;
    }

    private static ContentValues trackValues(MusicTrack t) {
        ContentValues v = new ContentValues();
        v.put("kind", t.kind);
        v.put("source_key", t.sourceKey);
        v.put("source_id", t.sourceId);
        v.put("track_id", t.trackId);
        v.put("uri", t.uri);
        v.put("title", t.title);
        v.put("artist", t.artist);
        v.put("album", t.album);
        v.put("duration_ms", t.durationMs);
        v.put("cover_url", t.coverUrl);
        v.put("play_url", t.playUrl);
        v.put("lyrics_url", t.lyricsUrl);
        v.put("lyrics_uri", t.lyricsUri);
        v.put("liked_at", t.likedAt);
        v.put("last_played_at", t.lastPlayedAt);
        v.put("add_time", t.addTime);
        v.put("available", t.available ? 1 : 0);
        v.put("rg_present", t.rgPresent ? 1 : 0);
        v.put("rg_gain_db", t.rgGainDb);
        v.put("rg_peak", t.rgPeak);
        return v;
    }

    void rememberKind(MusicTrack track) {
        if (!track.isOnline() || track.id <= 0) return;
        android.content.SharedPreferences prefs = context.getSharedPreferences("music_availability", 0);
        String key = track.id + ":" + track.sourceKey.hashCode();
        if (track.playKind.isEmpty()) prefs.edit().remove(key).apply();
        else prefs.edit().putString(key, track.playKind).apply();
    }

    private MusicTrack readTrack(Cursor c) {
        MusicTrack t = new MusicTrack();
        t.id = c.getLong(c.getColumnIndexOrThrow("id"));
        t.kind = c.getInt(c.getColumnIndexOrThrow("kind"));
        t.sourceKey = str(c, "source_key");
        if (t.isOnline()) {
            t.playKind = context.getSharedPreferences("music_availability", 0)
                    .getString(t.id + ":" + t.sourceKey.hashCode(), "");
        }
        t.sourceId = str(c, "source_id");
        t.trackId = str(c, "track_id");
        t.uri = str(c, "uri");
        t.title = str(c, "title");
        t.artist = str(c, "artist");
        t.album = str(c, "album");
        t.durationMs = c.getLong(c.getColumnIndexOrThrow("duration_ms"));
        t.coverUrl = str(c, "cover_url");
        t.playUrl = str(c, "play_url");
        t.lyricsUrl = str(c, "lyrics_url");
        t.lyricsUri = str(c, "lyrics_uri");
        t.likedAt = c.getLong(c.getColumnIndexOrThrow("liked_at"));
        t.lastPlayedAt = c.getLong(c.getColumnIndexOrThrow("last_played_at"));
        t.addTime = c.getLong(c.getColumnIndexOrThrow("add_time"));
        t.available = c.getInt(c.getColumnIndexOrThrow("available")) != 0;
        int rgIdx = c.getColumnIndex("rg_present");
        if (rgIdx >= 0) {
            t.rgPresent = c.getInt(rgIdx) != 0;
            t.rgGainDb = c.getDouble(c.getColumnIndexOrThrow("rg_gain_db"));
            t.rgPeak = c.getDouble(c.getColumnIndexOrThrow("rg_peak"));
        }
        int countIdx = c.getColumnIndex("play_count");
        if (countIdx >= 0) {
            t.playCount = c.getInt(countIdx);
        }
        int offsetIdx = c.getColumnIndex("lyric_offset_ms");
        if (offsetIdx >= 0) {
            t.lyricOffsetMs = LyricOffset.clampMs(c.getInt(offsetIdx));
        }
        return t;
    }

    private static String str(Cursor c, String column) {
        String s = c.getString(c.getColumnIndexOrThrow(column));
        return s == null ? "" : s;
    }

    public List<MusicTrack> listTracks() {
        List<MusicTrack> out = new ArrayList<>();
        Cursor c = db().rawQuery("SELECT * FROM music_tracks"
                + " ORDER BY title COLLATE NOCASE, artist COLLATE NOCASE", null);
        try {
            while (c.moveToNext()) out.add(readTrack(c));
        } finally {
            c.close();
        }
        return out;
    }

    public List<MusicTrack> listLiked() {
        List<MusicTrack> out = new ArrayList<>();
        Cursor c = db().rawQuery("SELECT * FROM music_tracks WHERE liked_at>0"
                + " ORDER BY liked_at DESC", null);
        try {
            while (c.moveToNext()) out.add(readTrack(c));
        } finally {
            c.close();
        }
        return out;
    }

    public List<MusicTrack> listRecentPlayed(int limit) {
        List<MusicTrack> out = new ArrayList<>();
        Cursor c = db().rawQuery("SELECT * FROM music_tracks WHERE last_played_at>0"
                + " ORDER BY last_played_at DESC LIMIT ?",
                new String[]{String.valueOf(limit)});
        try {
            while (c.moveToNext()) out.add(readTrack(c));
        } finally {
            c.close();
        }
        return out;
    }

    public int clearRecentPlayed() {
        ContentValues v = new ContentValues();
        v.put("last_played_at", 0);
        return db().update("music_tracks", v, "last_played_at>0", null);
    }

    public MusicTrack trackById(long id) {
        Cursor c = db().rawQuery("SELECT * FROM music_tracks WHERE id=?",
                new String[]{String.valueOf(id)});
        try {
            return c.moveToFirst() ? readTrack(c) : null;
        } finally {
            c.close();
        }
    }

    public List<MusicTrack> tracksByIds(List<Long> ids) {
        List<MusicTrack> out = new ArrayList<>();
        for (Long id : ids) {
            MusicTrack t = trackById(id);
            if (t != null) out.add(t);
        }
        return out;
    }

    public void setLiked(long trackId, boolean liked) {
        ContentValues v = new ContentValues();
        v.put("liked_at", liked ? System.currentTimeMillis() : 0);
        db().update("music_tracks", v, "id=?", new String[]{String.valueOf(trackId)});
    }

    public void markPlayed(long trackId) {
        db().execSQL("UPDATE music_tracks SET last_played_at=?,"
                        + " play_count=COALESCE(play_count,0)+1 WHERE id=?",
                new Object[]{System.currentTimeMillis(), trackId});
    }

    public List<MusicTrack> listMostPlayed(int limit) {
        List<MusicTrack> out = new ArrayList<>();
        Cursor c = db().rawQuery("SELECT * FROM music_tracks"
                        + " WHERE play_count>0"
                        + " ORDER BY play_count DESC, last_played_at DESC"
                        + " LIMIT ?",
                new String[]{String.valueOf(limit)});
        try {
            while (c.moveToNext()) out.add(readTrack(c));
        } finally {
            c.close();
        }
        return out;
    }

    public int clearPlayCounts() {
        ContentValues v = new ContentValues();
        v.put("play_count", 0);
        return db().update("music_tracks", v, "play_count>0", null);
    }

    public void setLyricOffset(long trackId, int offsetMs) {
        ContentValues v = new ContentValues();
        v.put("lyric_offset_ms", LyricOffset.clampMs(offsetMs));
        db().update("music_tracks", v, "id=?",
                new String[]{String.valueOf(trackId)});
    }

    public void setAvailable(long trackId, boolean available) {
        ContentValues v = new ContentValues();
        v.put("available", available ? 1 : 0);
        db().update("music_tracks", v, "id=?", new String[]{String.valueOf(trackId)});
    }

    public boolean removeTrack(long trackId) {
        SQLiteDatabase db = db();
        db.beginTransaction();
        try {
            db.delete("music_playlist_items", "track_id=?",
                    new String[]{String.valueOf(trackId)});
            db.delete("music_queue", "track_id=?",
                    new String[]{String.valueOf(trackId)});
            int n = db.delete("music_tracks", "id=?",
                    new String[]{String.valueOf(trackId)});
            db.setTransactionSuccessful();
            return n > 0;
        } finally {
            db.endTransaction();
        }
    }

    public List<Playlist> listPlaylists() {
        List<Playlist> out = new ArrayList<>();
        Cursor c = db().rawQuery("SELECT * FROM music_playlists ORDER BY update_time DESC", null);
        try {
            while (c.moveToNext()) {
                Playlist p = new Playlist();
                p.id = c.getLong(c.getColumnIndexOrThrow("id"));
                p.name = str(c, "name");
                p.updateTime = c.getLong(c.getColumnIndexOrThrow("update_time"));
                out.add(p);
            }
        } finally {
            c.close();
        }
        return out;
    }

    public long createPlaylist(String name) {
        ContentValues v = new ContentValues();
        long now = System.currentTimeMillis();
        v.put("name", name);
        v.put("add_time", now);
        v.put("update_time", now);
        return db().insert("music_playlists", null, v);
    }

    public void renamePlaylist(long id, String name) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("update_time", System.currentTimeMillis());
        db().update("music_playlists", v, "id=?", new String[]{String.valueOf(id)});
    }

    public void deletePlaylist(long id) {
        SQLiteDatabase db = db();
        db.beginTransaction();
        try {
            db.delete("music_playlist_items", "playlist_id=?",
                    new String[]{String.valueOf(id)});
            db.delete("music_playlists", "id=?", new String[]{String.valueOf(id)});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public List<MusicTrack> playlistTracks(long playlistId) {
        List<MusicTrack> out = new ArrayList<>();
        Cursor c = db().rawQuery("SELECT t.* FROM music_playlist_items i"
                + " JOIN music_tracks t ON t.id=i.track_id"
                + " WHERE i.playlist_id=? ORDER BY i.sort_order, i.track_id",
                new String[]{String.valueOf(playlistId)});
        try {
            while (c.moveToNext()) out.add(readTrack(c));
        } finally {
            c.close();
        }
        return out;
    }

    public List<MusicTrack> playlistCoverTracks(long playlistId, int limit) {
        List<MusicTrack> out = new ArrayList<>();
        Cursor c = db().rawQuery("SELECT t.* FROM music_playlist_items i"
                + " JOIN music_tracks t ON t.id=i.track_id"
                + " WHERE i.playlist_id=? ORDER BY i.sort_order, i.track_id"
                + " LIMIT ?",
                new String[]{String.valueOf(playlistId),
                        String.valueOf(Math.max(1, Math.min(24, limit)))});
        try {
            while (c.moveToNext()) out.add(readTrack(c));
        } finally {
            c.close();
        }
        return out;
    }

    public java.util.Map<Long, List<MusicTrack>> playlistCoverTracksAll(
            int limitPer) {
        List<Long> playlistIds = new ArrayList<>();
        List<MusicTrack> tracks = new ArrayList<>();
        int limit = Math.max(1, Math.min(24, limitPer));
        Cursor c = db().rawQuery("SELECT i.playlist_id, t.*"
                + " FROM music_playlist_items i"
                + " JOIN music_tracks t ON t.id=i.track_id"
                + " WHERE (SELECT COUNT(*) FROM music_playlist_items i2"
                + " WHERE i2.playlist_id=i.playlist_id"
                + " AND (i2.sort_order<i.sort_order"
                + " OR (i2.sort_order=i.sort_order"
                + " AND i2.track_id<i.track_id))) < " + limit
                + " ORDER BY i.playlist_id, i.sort_order, i.track_id", null);
        try {
            int pidIndex = c.getColumnIndex("playlist_id");
            while (c.moveToNext()) {
                playlistIds.add(pidIndex >= 0 ? c.getLong(pidIndex) : 0L);
                tracks.add(readTrack(c));
            }
        } finally {
            c.close();
        }
        return MusicLogic.groupPlaylistCovers(playlistIds, tracks, limitPer);
    }

    public void addToPlaylist(long playlistId, long trackId) {
        SQLiteDatabase db = db();
        int next = 0;
        Cursor c = db.rawQuery("SELECT COALESCE(MAX(sort_order),-1)+1"
                + " FROM music_playlist_items WHERE playlist_id=?",
                new String[]{String.valueOf(playlistId)});
        try {
            if (c.moveToFirst()) next = c.getInt(0);
        } finally {
            c.close();
        }
        ContentValues v = new ContentValues();
        v.put("playlist_id", playlistId);
        v.put("track_id", trackId);
        v.put("sort_order", next);
        db.insertWithOnConflict("music_playlist_items", null, v,
                SQLiteDatabase.CONFLICT_IGNORE);
        touchPlaylist(db, playlistId);
    }

    public void removeFromPlaylist(long playlistId, long trackId) {
        db().delete("music_playlist_items", "playlist_id=? AND track_id=?",
                new String[]{String.valueOf(playlistId), String.valueOf(trackId)});
        touchPlaylist(db(), playlistId);
    }

    public void reorderPlaylist(long playlistId, List<Long> trackIdsInOrder) {
        SQLiteDatabase db = db();
        db.beginTransaction();
        try {
            for (int i = 0; i < trackIdsInOrder.size(); i++) {
                ContentValues v = new ContentValues();
                v.put("sort_order", i);
                db.update("music_playlist_items", v, "playlist_id=? AND track_id=?",
                        new String[]{String.valueOf(playlistId),
                                String.valueOf(trackIdsInOrder.get(i))});
            }
            touchPlaylist(db, playlistId);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public int addTracksToPlaylist(long playlistId, List<Long> trackIds) {
        SQLiteDatabase db = db();
        int added = 0;
        db.beginTransaction();
        try {
            int next = 0;
            Cursor c = db.rawQuery("SELECT COALESCE(MAX(sort_order),-1)+1"
                    + " FROM music_playlist_items WHERE playlist_id=?",
                    new String[]{String.valueOf(playlistId)});
            try {
                if (c.moveToFirst()) next = c.getInt(0);
            } finally {
                c.close();
            }
            for (Long trackId : trackIds) {
                ContentValues v = new ContentValues();
                v.put("playlist_id", playlistId);
                v.put("track_id", trackId);
                v.put("sort_order", next);
                long row = db.insertWithOnConflict("music_playlist_items", null, v,
                        SQLiteDatabase.CONFLICT_IGNORE);
                if (row >= 0) {
                    added++;
                    next++;
                }
            }
            touchPlaylist(db, playlistId);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return added;
    }

    public long createPlaylistWithTracks(String name, List<Long> trackIds) {
        SQLiteDatabase db = db();
        db.beginTransaction();
        try {
            long now = System.currentTimeMillis();
            ContentValues v = new ContentValues();
            v.put("name", name);
            v.put("add_time", now);
            v.put("update_time", now);
            long playlistId = db.insert("music_playlists", null, v);
            if (playlistId < 0) return -1;
            for (int i = 0; i < trackIds.size(); i++) {
                ContentValues item = new ContentValues();
                item.put("playlist_id", playlistId);
                item.put("track_id", trackIds.get(i));
                item.put("sort_order", i);
                db.insertWithOnConflict("music_playlist_items", null, item,
                        SQLiteDatabase.CONFLICT_IGNORE);
            }
            db.setTransactionSuccessful();
            return playlistId;
        } finally {
            db.endTransaction();
        }
    }

    private static void touchPlaylist(SQLiteDatabase db, long playlistId) {
        ContentValues v = new ContentValues();
        v.put("update_time", System.currentTimeMillis());
        db.update("music_playlists", v, "id=?", new String[]{String.valueOf(playlistId)});
    }

    synchronized void saveQueue(List<Long> trackIds, int currentIndex,
                                long positionMs, int mode) {
        SQLiteDatabase db = db();
        QueueSnapshot order = savedQueue;
        long generation;
        db.beginTransaction();
        try {
            generation = DatabaseUtils.longForQuery(db,
                    "SELECT COALESCE((SELECT generation FROM music_playback_state WHERE id=1),0)",
                    null);
            if (order == null || generation != order.generation
                    || !order.trackIds.equals(trackIds)) {
                order = new QueueSnapshot();
                db.delete("music_queue", null, null);
                for (int i = 0; i < trackIds.size(); i++) {
                    ContentValues v = new ContentValues();
                    v.put("track_id", trackIds.get(i));
                    v.put("sort_order", i);
                    order.entryIds.add(db.insertOrThrow("music_queue", null, v));
                    order.trackIds.add(trackIds.get(i));
                }
            }
            long currentEntryId = currentIndex >= 0 && currentIndex < order.entryIds.size()
                    ? order.entryIds.get(currentIndex) : -1;
            ContentValues state = new ContentValues();
            state.put("current_entry_id", currentEntryId);
            state.put("position_ms", positionMs);
            state.put("mode", mode);
            state.put("generation", generation + 1);
            state.put("update_time", System.currentTimeMillis());
            if (db.update("music_playback_state", state, "id=1", null) == 0) {
                state.put("id", 1);
                db.insertOrThrow("music_playback_state", null, state);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        order.generation = generation + 1;
        savedQueue = order;
    }

    public synchronized QueueSnapshot loadQueue() {
        QueueSnapshot snap = new QueueSnapshot();
        SQLiteDatabase db = db();
        db.beginTransaction();
        try {
            Cursor c = db.rawQuery("SELECT entry_id, track_id FROM music_queue"
                    + " ORDER BY sort_order, entry_id", null);
            try {
                while (c.moveToNext()) {
                    snap.entryIds.add(c.getLong(0));
                    snap.trackIds.add(c.getLong(1));
                }
            } finally {
                c.close();
            }
            Cursor s = db.rawQuery("SELECT current_entry_id, position_ms, mode, generation"
                    + " FROM music_playback_state WHERE id=1", null);
            try {
                if (s.moveToFirst()) {
                    snap.currentEntryId = s.getLong(0);
                    snap.positionMs = s.getLong(1);
                    snap.mode = s.getInt(2);
                    snap.generation = s.getLong(3);
                }
            } finally {
                s.close();
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        savedQueue = new QueueSnapshot();
        savedQueue.generation = snap.generation;
        savedQueue.trackIds.addAll(snap.trackIds);
        savedQueue.entryIds.addAll(snap.entryIds);
        return snap;
    }

    void clearQueue() {
        saveQueue(new ArrayList<Long>(), -1, 0, MusicLogic.MODE_SEQUENCE);
    }

    public List<MusicSource> listSources() {
        List<MusicSource> out = new ArrayList<>();
        Cursor c = db().rawQuery("SELECT * FROM music_sources"
                + " ORDER BY sort_order, add_time", null);
        try {
            while (c.moveToNext()) out.add(readSource(c));
        } finally {
            c.close();
        }
        return out;
    }

    public MusicSource sourceById(String id) {
        Cursor c = db().rawQuery("SELECT * FROM music_sources WHERE id=?",
                new String[]{id});
        try {
            return c.moveToFirst() ? readSource(c) : null;
        } finally {
            c.close();
        }
    }

    private static MusicSource readSource(Cursor c) {
        MusicSource s = new MusicSource();
        s.id = str(c, "id");
        s.name = str(c, "name");
        s.baseUrl = str(c, "base_url");
        s.search = str(c, "search");
        s.play = str(c, "play");
        String hosts = str(c, "media_hosts");
        if (!hosts.isEmpty()) {
            for (String h : hosts.split(",")) {
                if (!h.trim().isEmpty()) s.mediaHosts.add(h.trim());
            }
        }
        s.protocolVersion = c.getInt(c.getColumnIndexOrThrow("protocol_version"));
        if (s.protocolVersion < 1) s.protocolVersion = 1;
        s.mapping = MusicMapping.fromJson(str(c, "mapping_json"));
        int operationsIndex = c.getColumnIndex("operations_json");
        s.operationsJson = operationsIndex >= 0
                ? str(c, "operations_json") : "";
        s.enabled = c.getInt(c.getColumnIndexOrThrow("enabled")) != 0;
        s.sortOrder = c.getInt(c.getColumnIndexOrThrow("sort_order"));
        s.configUrl = str(c, "config_url");
        s.addTime = c.getLong(c.getColumnIndexOrThrow("add_time"));
        s.healthStatus = c.getInt(c.getColumnIndexOrThrow("health_status"));
        s.healthTime = c.getLong(c.getColumnIndexOrThrow("health_time"));
        return s;
    }

    public static final class ImportOutcome {
        public int added;
        public int updated;
        public final List<String> conflicts = new ArrayList<>();
    }

    public ImportOutcome importSources(List<MusicSource> incoming, String configUrl) {
        ImportOutcome outcome = new ImportOutcome();
        SQLiteDatabase db = db();
        db.beginTransaction();
        try {
            int maxSort = -1;
            Cursor mc = db.rawQuery("SELECT COALESCE(MAX(sort_order),-1) FROM music_sources", null);
            try {
                if (mc.moveToFirst()) maxSort = mc.getInt(0);
            } finally {
                mc.close();
            }
            for (MusicSource s : incoming) {
                MusicSource existing = null;
                Cursor c = db.rawQuery("SELECT * FROM music_sources WHERE id=?",
                        new String[]{s.id});
                try {
                    if (c.moveToFirst()) existing = readSource(c);
                } finally {
                    c.close();
                }
                if (existing != null && !existing.host().equals(s.host())) {
                    outcome.conflicts.add(s.name + "（" + s.id + "）域名不同，未覆盖");
                    continue;
                }
                ContentValues v = new ContentValues();
                v.put("id", s.id);
                v.put("name", s.name);
                v.put("base_url", s.baseUrl);
                v.put("search", s.search);
                v.put("play", s.play);
                v.put("media_hosts", joinHosts(s.mediaHosts));
                v.put("protocol_version", s.protocolVersion);
                v.put("mapping_json", s.mapping == null ? "" : s.mapping.toJson());
                v.put("operations_json",
                        s.operationsJson == null ? "" : s.operationsJson);
                v.put("config_url", configUrl != null && !configUrl.isEmpty()
                        ? configUrl
                        : (existing == null ? "" : existing.configUrl));
                if (existing == null) {
                    v.put("enabled", 1);
                    v.put("sort_order", ++maxSort);
                    v.put("add_time", System.currentTimeMillis());
                    db.insert("music_sources", null, v);
                    outcome.added++;
                } else {
                    db.update("music_sources", v, "id=?", new String[]{s.id});
                    outcome.updated++;
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return outcome;
    }

    private static String joinHosts(List<String> hosts) {
        StringBuilder sb = new StringBuilder();
        for (String h : hosts) {
            if (sb.length() > 0) sb.append(',');
            sb.append(h);
        }
        return sb.toString();
    }

    public void setSourceEnabled(String id, boolean enabled) {
        ContentValues v = new ContentValues();
        v.put("enabled", enabled ? 1 : 0);
        db().update("music_sources", v, "id=?", new String[]{id});
    }

    public void deleteSource(String id) {
        db().delete("music_sources", "id=?", new String[]{id});
    }

    public void moveSource(String id, int delta) {
        List<MusicSource> all = listSources();
        int index = -1;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id.equals(id)) index = i;
        }
        int target = index + delta;
        if (index < 0 || target < 0 || target >= all.size()) return;
        MusicSource moved = all.remove(index);
        all.add(target, moved);
        SQLiteDatabase db = db();
        db.beginTransaction();
        try {
            for (int i = 0; i < all.size(); i++) {
                ContentValues v = new ContentValues();
                v.put("sort_order", i);
                db.update("music_sources", v, "id=?", new String[]{all.get(i).id});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public void updateSourceHealth(String id, int status) {
        ContentValues v = new ContentValues();
        v.put("health_status", status);
        v.put("health_time", System.currentTimeMillis());
        db().update("music_sources", v, "id=?", new String[]{id});
    }

    public void updateSourceConfig(MusicSource s) {
        ContentValues v = new ContentValues();
        v.put("name", s.name);
        v.put("base_url", s.baseUrl);
        v.put("search", s.search);
        v.put("play", s.play);
        v.put("media_hosts", joinHosts(s.mediaHosts));
        v.put("protocol_version", s.protocolVersion);
        v.put("mapping_json", s.mapping == null ? "" : s.mapping.toJson());
        v.put("operations_json", s.operationsJson == null ? "" : s.operationsJson);
        db().update("music_sources", v, "id=?", new String[]{s.id});
    }
}
