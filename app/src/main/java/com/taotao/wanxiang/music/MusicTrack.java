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
    public String version = "";
    public long durationMs;
    public String coverUrl = "";
    public String playUrl = "";
    public String playKind = "";
    public String lyricsUrl = "";
    public String lyricsUri = "";
    public long likedAt;
    public long lastPlayedAt;
    public long addTime;
    public boolean available = true;
    public boolean rgPresent;
    public double rgGainDb;
    public double rgPeak;
    public int playCount;
    public int lyricOffsetMs;

    public boolean isOnline() {
        return kind == KIND_ONLINE;
    }

    public String availability() {
        if (!isOnline()) return "本地";
        if (MusicV3.isPreview(playKind)) return "试听";
        if ("full".equalsIgnoreCase(playKind) || "完整".equals(playKind)
                || "整曲".equals(playKind)) return "整曲";
        return "待确认";
    }

    public String playbackArtist() {
        return isOnline() ? availability() + " · " + displayArtist() : displayArtist();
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
        t.version = version;
        t.durationMs = durationMs;
        t.coverUrl = coverUrl;
        t.playUrl = playUrl;
        t.playKind = playKind;
        t.lyricsUrl = lyricsUrl;
        t.lyricsUri = lyricsUri;
        t.likedAt = likedAt;
        t.lastPlayedAt = lastPlayedAt;
        t.addTime = addTime;
        t.available = available;
        t.rgPresent = rgPresent;
        t.rgGainDb = rgGainDb;
        t.rgPeak = rgPeak;
        t.playCount = playCount;
        t.lyricOffsetMs = lyricOffsetMs;
        return t;
    }
}
