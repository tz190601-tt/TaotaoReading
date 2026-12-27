package com.taotao.wanxiang.music;

import com.taotao.wanxiang.util.GuardedFetch;
import com.taotao.wanxiang.util.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class MusicProvider {

    private static final int MAX_SEARCH_BYTES = 2 * 1024 * 1024;
    private static final int MAX_PLAY_BYTES = 256 * 1024;
    private static final int PROBE_BYTES = 64 * 1024;
    public static final String DEFAULT_TEST_WORD = "晴天";

    private static final Map<String, MusicSourceParser.PlayResult> RESOLVED =
            new ConcurrentHashMap<>();

    private MusicProvider() {}

    public static final class RateLimitedException extends Exception {
        public final long retryAfterSec;

        public RateLimitedException(long retryAfterSec) {
            super(retryAfterSec > 0
                    ? "请求太频繁，请 " + retryAfterSec + " 秒后重试"
                    : "请求太频繁，请稍后重试");
            this.retryAfterSec = retryAfterSec;
        }
    }

    public static final class CheckResult {
        public int status = 1;
        public String message = "";
        public long retryAfterSec = -1;
        public boolean countsAsHealth = true;
        public boolean previewOnly;
        public int sampled;
    }

    private static String execute(MusicSource source, MusicV3.Operation op,
                                  String query, int page, String id,
                                  int maxBytes) throws Exception {
        String url = MusicV3.buildOperationUrl(source, op, query, page, id);
        if (!MusicLogic.hostAllowed(url, source.baseUrl, null)) {
            throw new IllegalArgumentException("请求地址不在源域名内");
        }
        if ("POST".equals(op.method)) {
            Map<String, Object> bound = MusicV3.bindParams(op, query, page, id);
            GuardedFetch.Result result = GuardedFetch.postJson(url,
                    Json.stringify(bound), maxBytes, 6000, 8000,
                    u -> MusicLogic.hostAllowed(u, source.baseUrl, null));
            if (result.status == 429) {
                throw new RateLimitedException(result.retryAfterSec);
            }
            if (result.status / 100 != 2) {
                throw new IllegalStateException("请求失败（HTTP "
                        + result.status + "）");
            }
            if (result.body.length == 0) {
                throw new IllegalStateException("响应为空或超过上限");
            }
            return new String(result.body, StandardCharsets.UTF_8);
        }
        return getText(source, url, maxBytes, "请求失败");
    }

    private static String getText(MusicSource source, String url, int maxBytes,
                                  String failureMessage) throws Exception {
        GuardedFetch.Result result = GuardedFetch.fetchResult(url, null, true, maxBytes, 6000, 8000,
                u -> MusicLogic.hostAllowed(u, source.baseUrl, null));
        if (result.status == 429) {
            throw new RateLimitedException(result.retryAfterSec);
        }
        if (result.status / 100 != 2 || result.truncated) {
            throw new IllegalStateException(failureMessage);
        }
        return new String(result.body, StandardCharsets.UTF_8);
    }

    public static MusicSourceParser.SearchResult search(MusicSource source, String query,
                                                          int page) throws Exception {
        MusicV3.Operation op = MusicV3.operation(source, "search");
        if (op != null) {
            return filterPreview(MusicSourceParser.parseSearch(
                    execute(source, op, query, page, "", MAX_SEARCH_BYTES), source));
        }
        String url = MusicLogic.buildSearchUrl(source, query, page);
        if (!MusicLogic.hostAllowed(url, source.baseUrl, null)) {
            throw new IllegalArgumentException("搜索地址不在源域名内");
        }
        return filterPreview(MusicSourceParser.parseSearch(
                getText(source, url, MAX_SEARCH_BYTES, "搜索请求失败"), source));
    }

    static final class PreviewException extends IllegalStateException {
        PreviewException() {
            super("仅提供试听，请换个来源");
        }
    }

    static void requirePlayable(String kind) {
        if (MusicV3.isPreview(kind)) throw new PreviewException();
    }

    private static MusicSourceParser.SearchResult filterPreview(
            MusicSourceParser.SearchResult result) {
        result.tracks.removeIf(t -> MusicV3.isPreview(t.playKind));
        return result;
    }

    public static MusicSourceParser.PlayResult resolve(MusicSource source,
                                                         String trackId) throws Exception {
        MusicV3.Operation op = MusicV3.operation(source, "resolve");
        String text;
        if (op != null) {
            text = execute(source, op, "", 1, trackId, MAX_PLAY_BYTES);
        } else {
            if (source.play == null || source.play.trim().isEmpty()) {
                throw new IllegalStateException("源未提供播放端点");
            }
            String url = MusicLogic.buildPlayUrl(source, trackId);
            if (!MusicLogic.hostAllowed(url, source.baseUrl, null)) {
                throw new IllegalArgumentException("播放地址不在源域名内");
            }
            text = getText(source, url, MAX_PLAY_BYTES, "播放解析失败");
        }
        MusicSourceParser.PlayResult result = MusicSourceParser.parsePlay(text, source);
        requirePlayable(result.playKind);
        if (result.url.isEmpty()) {
            throw new IllegalStateException("源未返回可播地址或域名未声明");
        }
        return result;
    }

    public static MusicSourceParser.PlayResult resolve(MusicSource source,
                                                         MusicTrack track,
                                                         boolean preferEndpoint)
            throws Exception {
        return resolve(source, track, preferEndpoint, "");
    }

    public static MusicSourceParser.PlayResult resolve(MusicSource source,
                                                         MusicTrack track,
                                                         boolean preferEndpoint,
                                                         String knownBadUrl)
            throws Exception {
        if (track != null) requirePlayable(track.playKind);
        boolean hasEndpoint = MusicV3.hasResolve(source);
        MusicSourceParser.PlayResult cached = track == null ? null
                : RESOLVED.get(cacheKey(source, track));
        MusicSourceParser.PlayResult direct = directResult(source, track, cached);
        if (direct != null) requirePlayable(direct.playKind);
        boolean directBad = direct != null && knownBadUrl != null
                && !knownBadUrl.isEmpty() && knownBadUrl.equals(direct.url);
        boolean directExpired = direct != null && cached != null
                && direct.url.equals(cached.url)
                && MusicV3.expiredOrNear(cached.expiresAtMs,
                        System.currentTimeMillis());
        int decision = MusicV3.decideResolve(hasEndpoint, direct != null,
                directExpired, directBad);
        if (!preferEndpoint && decision == MusicV3.DECIDE_DIRECT) {
            return direct;
        }
        if (hasEndpoint) {
            try {
                MusicSourceParser.PlayResult fresh = resolve(source, track.trackId);
                if (knownBadUrl != null && knownBadUrl.equals(fresh.url)) {
                    throw new IllegalStateException("播放地址已失效");
                }
                remember(source, track, fresh);
                return fresh;
            } catch (Exception e) {
                if (e instanceof PreviewException) throw e;
                if (direct != null && MusicV3.mayFallbackToDirect(
                        directExpired, directBad)) {
                    return direct;
                }
                throw e;
            }
        }
        if (direct != null && decision == MusicV3.DECIDE_DIRECT) return direct;
        if (direct != null) {
            throw new IllegalStateException("播放地址已过期且源无刷新接口，可换个来源");
        }
        throw new IllegalStateException("源未返回可播地址或域名未声明");
    }

    private static String cacheKey(MusicSource source, MusicTrack track) {
        return source.id + ":" + track.trackId;
    }

    private static void remember(MusicSource source, MusicTrack track,
                                 MusicSourceParser.PlayResult result) {
        if (track == null || result == null) return;
        if (RESOLVED.size() > 256) RESOLVED.clear();
        RESOLVED.put(cacheKey(source, track), result);
    }

    public static long cachedExpiresAtMs(MusicSource source, MusicTrack track) {
        if (source == null || track == null) return 0;
        MusicSourceParser.PlayResult cached = RESOLVED.get(cacheKey(source, track));
        return cached == null ? 0 : cached.expiresAtMs;
    }

    private static MusicSourceParser.PlayResult directResult(MusicSource source,
                                                               MusicTrack track,
                                                               MusicSourceParser.PlayResult cached) {
        if (track == null) return null;
        String url = track.playUrl == null ? "" : track.playUrl.trim();
        if (cached != null && cached.url != null && !cached.url.trim().isEmpty()
                && !MusicV3.expiredOrNear(cached.expiresAtMs,
                        System.currentTimeMillis())
                && MusicLogic.hostAllowed(cached.url.trim(), source.baseUrl,
                        source.mediaHosts)) {
            url = cached.url.trim();
        }
        if (url.isEmpty()) return null;
        if (!MusicLogic.hostAllowed(url, source.baseUrl, source.mediaHosts)) {
            return null;
        }
        MusicSourceParser.PlayResult result = new MusicSourceParser.PlayResult();
        result.url = url;
        result.playKind = MusicSourceParser.declaredKind(source, track.playKind);
        if (cached != null && url.equals(cached.url)) {
            result.expiresAtMs = cached.expiresAtMs;
            result.expiresAt = cached.expiresAtMs;
            if (!cached.playKind.isEmpty()) result.playKind = cached.playKind;
            result.version = cached.version;
            result.lyricsUrl = cached.lyricsUrl;
        }
        if (result.lyricsUrl.isEmpty() && track.lyricsUrl != null
                && MusicLogic.hostAllowed(track.lyricsUrl.trim(), source.baseUrl,
                        source.mediaHosts)) {
            result.lyricsUrl = track.lyricsUrl.trim();
        }
        return result;
    }

    public static String fetchConfig(String url) throws Exception {
        if (!MusicLogic.isHttps(url)) {
            throw new IllegalArgumentException("配置链接必须是 HTTPS");
        }
        byte[] bytes = GuardedFetch.fetch(url, null, true,
                MusicSourceParser.MAX_CONFIG_BYTES, 8000, 10000,
                u -> MusicLogic.hostAllowed(u, url, null));
        if (bytes == null) throw new IllegalStateException("配置拉取失败");
        return new String(bytes, StandardCharsets.UTF_8);
    }

    public static String fetchText(String url, MusicSource source) throws Exception {
        if (!MusicLogic.hostAllowed(url, source.baseUrl, source.mediaHosts)) {
            throw new IllegalArgumentException("地址域名未声明");
        }
        byte[] bytes = GuardedFetch.fetch(url, null, true,
                512 * 1024, 6000, 8000,
                u -> MusicLogic.hostAllowed(u, source.baseUrl, source.mediaHosts));
        if (bytes == null) throw new IllegalStateException("请求失败");
        return new String(bytes, StandardCharsets.UTF_8);
    }

    public static int checkSource(MusicSource source) {
        return checkSource(source, DEFAULT_TEST_WORD).status;
    }

    public static CheckResult checkSource(MusicSource source, String testWord) {
        CheckResult check = new CheckResult();
        if (!source.enabled) {
            check.status = 1;
            check.message = "已配置（未启用）";
            return check;
        }
        String word = testWord == null || testWord.trim().isEmpty()
                ? DEFAULT_TEST_WORD : testWord.trim();
        MusicSourceParser.SearchResult result;
        try {
            result = search(source, word, 1);
        } catch (RateLimitedException e) {
            check.status = 1;
            check.retryAfterSec = e.retryAfterSec;
            check.countsAsHealth = false;
            check.message = e.getMessage();
            return check;
        } catch (IOException e) {
            check.status = 1;
            check.countsAsHealth = false;
            check.message = "网络不可用，未计入源故障";
            return check;
        } catch (Exception e) {
            check.status = 0;
            check.message = "搜索失败";
            return check;
        }
        if (result.tracks.isEmpty()) {
            check.status = 1;
            check.countsAsHealth = false;
            check.message = "已配置（测试词无结果，换个词再测）";
            return check;
        }
        check.status = 2;
        check.message = "可搜";
        int limit = Math.min(3, result.tracks.size());
        boolean sawPreview = false;
        boolean sawInvalid = false;
        boolean healthRefreshed = false;
        for (int i = 0; i < limit; i++) {
            check.sampled++;
            MusicTrack track = result.tracks.get(i);
            MusicSourceParser.PlayResult play;
            try {
                play = resolve(source, track, false);
            } catch (PreviewException e) {
                sawPreview = true;
                continue;
            } catch (RateLimitedException e) {
                check.retryAfterSec = e.retryAfterSec;
                check.countsAsHealth = false;
                check.message = e.getMessage();
                return check;
            } catch (Exception e) {
                sawInvalid = true;
                continue;
            }
            boolean refreshedForTrack = false;
            while (true) {
                GuardedFetch.Result probe = null;
                int media;
                try {
                    probe = GuardedFetch.fetchRange(play.url, PROBE_BYTES,
                            6000, 8000,
                            u -> MusicLogic.hostAllowed(u, source.baseUrl,
                                    source.mediaHosts));
                    media = MusicV3.classifyMedia(probe.status,
                            probe.contentType, probe.body, play.playKind);
                } catch (IOException e) {
                    check.countsAsHealth = false;
                    check.message = "网络不可用，未计入源故障";
                    return check;
                } catch (Exception e) {
                    media = MusicV3.MEDIA_INVALID;
                }
                if (media == MusicV3.MEDIA_AUDIO) {
                    check.status = 3;
                    check.message = "音频可读";
                    return check;
                }
                if (media == MusicV3.MEDIA_MANIFEST) {
                    if (MusicV3.isPreview(play.playKind)) {
                        sawPreview = true;
                        break;
                    }
                    check.status = 3;
                    check.message = "清单可读";
                    return check;
                }
                if (media == MusicV3.MEDIA_RATE_LIMITED) {
                    check.retryAfterSec = probe.retryAfterSec;
                    check.countsAsHealth = false;
                    check.message = probe.retryAfterSec > 0
                            ? "请求太频繁，请 " + probe.retryAfterSec
                                    + " 秒后重试"
                            : "请求太频繁，请稍后重试";
                    return check;
                }
                if (media == MusicV3.MEDIA_PREVIEW) {
                    sawPreview = true;
                    break;
                }
                if (!healthRefreshed && MusicV3.hasResolve(source)) {
                    healthRefreshed = true;
                    refreshedForTrack = true;
                    try {
                        play = resolve(source, track, true, play.url);
                        continue;
                    } catch (RateLimitedException e) {
                        check.retryAfterSec = e.retryAfterSec;
                        check.countsAsHealth = false;
                        check.message = e.getMessage();
                        return check;
                    } catch (PreviewException e) {
                        sawPreview = true;
                        break;
                    } catch (Exception e) {
                        RESOLVED.remove(cacheKey(source, track));
                        sawInvalid = true;
                        break;
                    }
                }
                if (refreshedForTrack) {
                    RESOLVED.remove(cacheKey(source, track));
                }
                sawInvalid = true;
                break;
            }
        }
        check.previewOnly = sawPreview && !sawInvalid;
        if (sawPreview) {
            check.message = "可搜（抽查为试听，未确认整曲）";
        } else if (sawInvalid) {
            check.message = "可搜（音频片段无效）";
        }
        return check;
    }

    public static String healthLabel(int status) {
        switch (status) {
            case 3:
                return "音频可读";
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
