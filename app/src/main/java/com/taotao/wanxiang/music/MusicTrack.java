package com.taotao.wanxiang.music;

public class MusicTrack {

    public static final int KIND_LOCAL = 0;
    public static final int KIND_ONLINE = 1;

    public long id;
    public int kind = KIND_LOCAL;
    public String sourceKey = "";
    public String sourceId = "";
    public String trackId = "";
    public String uri = "";
    public String title = "";
    public String artist = "";
    public String album = "";
    public long durationMs;
    public String coverUrl = "";
    public long likedAt;
    public long lastPlayedAt;
    public long addTime;
    public boolean available = true;

    public boolean isOnline() {
        return kind == KIND_ONLINE;
    }

    public String displayArtist() {
        return artist == null || artist.trim().isEmpty() ? "未知歌手" : artist;
    }

    public String displayTitle() {
        return title == null || title.trim().isEmpty() ? "未知歌曲" : title;
    }

    public MusicTrack copy() {
        MusicTrack t = new MusicTrack();
        t.id = id;
        t.kind = kind;
        t.sourceKey = sourceKey;
        t.sourceId = sourceId;
        t.trackId = trackId;
        t.uri = uri;
        t.title = title;
        t.artist = artist;
        t.album = album;
        t.durationMs = durationMs;
        t.coverUrl = coverUrl;
        t.likedAt = likedAt;
        t.lastPlayedAt = lastPlayedAt;
        t.addTime = addTime;
        t.available = available;
        return t;
    }
}
