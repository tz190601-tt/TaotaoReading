package com.taotao.wanxiang.music;

import com.taotao.wanxiang.util.GuardedFetch;

import java.nio.charset.StandardCharsets;
import java.util.List;

public final class MusicProvider {

    private static final int MAX_SEARCH_BYTES = 2 * 1024 * 1024;
    private static final int MAX_PLAY_BYTES = 256 * 1024;

    private MusicProvider() {}

    public static MusicSourceParser.SearchResult search(MusicSource source, String query,
                                                          int page) throws Exception {
        String url = MusicLogic.buildSearchUrl(source, query, page);
        if (!MusicLogic.hostAllowed(url, source.baseUrl, null)) {
            throw new IllegalArgumentException("搜索地址不在源域名内");
        }
        byte[] bytes = GuardedFetch.fetch(url, null, true, false,
                MAX_SEARCH_BYTES, 6000, 8000,
                u -> MusicLogic.hostAllowed(u, source.baseUrl, null));
        if (bytes == null) throw new IllegalStateException("搜索请求失败");
        return MusicSourceParser.parseSearch(
                new String(bytes, StandardCharsets.UTF_8), source);
    }

    public static MusicSourceParser.PlayResult resolve(MusicSource source,
                                                         String trackId) throws Exception {
        String url = MusicLogic.buildPlayUrl(source, trackId);
        if (!MusicLogic.hostAllowed(url, source.baseUrl, null)) {
            throw new IllegalArgumentException("播放地址不在源域名内");
        }
        byte[] bytes = GuardedFetch.fetch(url, null, true, false,
                MAX_PLAY_BYTES, 6000, 8000,
                u -> MusicLogic.hostAllowed(u, source.baseUrl, null));
        if (bytes == null) throw new IllegalStateException("播放解析失败");
        MusicSourceParser.PlayResult result = MusicSourceParser.parsePlay(
                new String(bytes, StandardCharsets.UTF_8), source);
        if (result.url.isEmpty()) {
            throw new IllegalStateException("源未返回可播地址或域名未声明");
        }
        return result;
    }

    public static String fetchConfig(String url) throws Exception {
        if (!MusicLogic.isHttps(url)) {
            throw new IllegalArgumentException("配置链接必须是 HTTPS");
        }
        byte[] bytes = GuardedFetch.fetch(url, null, true, false,
                MusicSourceParser.MAX_CONFIG_BYTES, 8000, 10000,
                u -> MusicLogic.hostAllowed(u, url, null));
        if (bytes == null) throw new IllegalStateException("配置拉取失败");
        return new String(bytes, StandardCharsets.UTF_8);
    }

    public static String fetchText(String url, MusicSource source) throws Exception {
        if (!MusicLogic.hostAllowed(url, source.baseUrl, source.mediaHosts)) {
            throw new IllegalArgumentException("地址域名未声明");
        }
        byte[] bytes = GuardedFetch.fetch(url, null, true, false,
                512 * 1024, 6000, 8000,
                u -> MusicLogic.hostAllowed(u, source.baseUrl, source.mediaHosts));
        if (bytes == null) throw new IllegalStateException("请求失败");
        return new String(bytes, StandardCharsets.UTF_8);
    }

    public static int checkSource(MusicSource source) {
        if (!source.enabled) return 1;
        MusicSourceParser.SearchResult result;
        try {
            result = search(source, "a", 1);
        } catch (Exception e) {
            return 0;
        }
        if (result.tracks.isEmpty()) return 1;
        try {
            resolve(source, result.tracks.get(0).trackId);
            return 3;
        } catch (Exception e) {
            return 2;
        }
    }

    public static String healthLabel(int status) {
        switch (status) {
            case 3:
                return "可播";
            case 2:
                return "可搜";
            case 1:
                return "已配置";
            default:
                return "未检测";
        }
    }

    public static boolean anyEnabled(List<MusicSource> sources) {
        for (MusicSource s : sources) {
            if (s.enabled) return true;
        }
        return false;
    }
}
