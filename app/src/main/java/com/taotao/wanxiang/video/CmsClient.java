package com.taotao.wanxiang.video;

import com.taotao.wanxiang.util.Http;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

public class CmsClient {

    public interface HttpsStateStore {
        void onHttpsState(VideoSite site);
    }

    private static final int UPGRADE_FAILURE_LIMIT = 3;

    private final HttpsStateStore store;
    private final Map<String, Integer> upgradeFailures = new LinkedHashMap<>();

    public CmsClient(HttpsStateStore store) {
        this.store = store;
    }

    public String resolveApi(VideoSite site) throws VideoException {
        if (site.httpsState == VideoSite.HTTPS_DROPPED) {
            throw new VideoException(VideoException.Kind.HTTPS_DROPPED,
                    "站点仅支持 http 明文，已按策略丢弃");
        }
        if (site.httpsState == VideoSite.HTTPS_OK
                && site.effectiveApi != null && !site.effectiveApi.isEmpty()) {
            return site.effectiveApi;
        }
        String api = site.api == null ? "" : site.api.trim();
        if (HttpsUpgrade.isHttps(api)) {
            site.effectiveApi = api;
            site.httpsState = VideoSite.HTTPS_OK;
            persist(site);
            return api;
        }
        if (HttpsUpgrade.isHttp(api)) {
            String candidate = HttpsUpgrade.upgradeCandidate(api);
            boolean ok = candidate != null && probe(site, candidate);
            HttpsUpgrade.Decision decision = HttpsUpgrade.decide(api, ok);
            if (decision == HttpsUpgrade.Decision.USE_UPGRADED) {
                site.effectiveApi = candidate;
                site.httpsState = VideoSite.HTTPS_OK;
                persist(site);
                return candidate;
            }
            site.httpsState = VideoSite.HTTPS_DROPPED;
            site.effectiveApi = "";
            persist(site);
            throw new VideoException(VideoException.Kind.HTTPS_DROPPED,
                    "https 升级探活失败，已按策略丢弃");
        }
        site.httpsState = VideoSite.HTTPS_DROPPED;
        persist(site);
        throw new VideoException(VideoException.Kind.HTTPS_DROPPED,
                "站点地址不是 https，已按策略丢弃");
    }

    public boolean probe(VideoSite site, String httpsApi) {
        try {
            String url = buildUrl(site, httpsApi, "ac", "list");
            Http.Response resp = fetchRaw(site, url);
            if (resp.code != 200) {
                return false;
            }
            CmsResult parsed = parseBody(resp.body, false);
            return !parsed.categories.isEmpty() || !parsed.items.isEmpty()
                    || parsed.total > 0;
        } catch (Exception e) {
            return false;
        }
    }

    public CmsResult home(VideoSite site) throws VideoException {
        String api = resolveApi(site);
        return request(site, buildUrl(site, api, "ac", "list"), false);
    }

    public CmsResult listByCategory(VideoSite site, String leafTypeId, int page)
            throws VideoException {
        String api = resolveApi(site);
        String pg = String.valueOf(Math.max(1, page));
        if (leafTypeId == null || leafTypeId.trim().isEmpty()) {
            return request(site, buildUrl(site, api, "ac", "videolist", "pg", pg), false);
        }
        return request(site, buildUrl(site, api,
                "ac", "videolist", "t", leafTypeId, "pg", pg), false);
    }

    public CmsResult search(VideoSite site, String keyword, int page) throws VideoException {
        String api = resolveApi(site);
        return request(site, buildUrl(site, api,
                "ac", "videolist", "wd", keyword, "pg", String.valueOf(Math.max(1, page))),
                true);
    }

    public VodItem detail(VideoSite site, String vodId) throws VideoException {
        String api = resolveApi(site);
        CmsResult result = request(site, buildUrl(site, api, "ac", "detail", "ids", vodId),
                false);
        VodItem found = pick(result, vodId);
        if (found != null && found.hasPlayData()) {
            return found;
        }
        VodItem alt = null;
        try {
            CmsResult altResult = request(site,
                    buildUrl(site, api, "ac", "videolist", "ids", vodId), false);
            alt = pick(altResult, vodId);
        } catch (VideoException ignored) {
        }
        if (alt != null && alt.hasPlayData()) {
            return alt;
        }
        if (found != null) {
            return found;
        }
        if (alt != null) {
            return alt;
        }
        throw new VideoException(VideoException.Kind.EMPTY, "详情为空");
    }

    static VodItem pick(CmsResult result, String vodId) {
        for (VodItem item : result.items) {
            if (item.id.equals(vodId)) {
                return item;
            }
        }
        if (result.items.size() == 1 && result.items.get(0).id.isEmpty()) {
            return result.items.get(0);
        }
        return null;
    }

    private CmsResult request(VideoSite site, String url, boolean searchRequest)
            throws VideoException {
        Http.Response resp;
        try {
            resp = fetchRaw(site, url);
        } catch (VideoException e) {
            if (e.kind == VideoException.Kind.NETWORK) {
                noteUpgradeFailure(site);
            }
            throw e;
        }
        if (resp.code != 200) {
            if (resp.code >= 500) {
                noteUpgradeFailure(site);
            }
            throw new VideoException(VideoException.Kind.HTTP,
                    "HTTP " + resp.code, resp.code);
        }
        upgradeFailures.remove(failureKey(site));
        return parseBody(resp.body, searchRequest);
    }

    private void noteUpgradeFailure(VideoSite site) {
        if (com.taotao.wanxiang.util.GuardedFetch.cancelled()) return;
        if (site.httpsState != VideoSite.HTTPS_OK || !isUpgraded(site)) {
            return;
        }
        String key = failureKey(site);
        int count = upgradeFailures.containsKey(key) ? upgradeFailures.get(key) + 1 : 1;
        if (count >= UPGRADE_FAILURE_LIMIT) {
            upgradeFailures.remove(key);
            site.httpsState = VideoSite.HTTPS_UNKNOWN;
            site.effectiveApi = "";
            persist(site);
        } else {
            upgradeFailures.put(key, count);
        }
    }

    private static boolean isUpgraded(VideoSite site) {
        String api = site.api == null ? "" : site.api.trim();
        return HttpsUpgrade.isHttp(api)
                && site.effectiveApi != null && !site.effectiveApi.isEmpty();
    }

    private static String failureKey(VideoSite site) {
        return site.configId + ":" + site.key;
    }

    static CmsResult parseBody(String body, boolean searchRequest) throws VideoException {
        char kind = CmsUrlBuilder.sniffKind(body);
        if (kind == '{') {
            return CmsJsonParser.parse(body);
        }
        if (kind == '<') {
            return CmsXmlParser.parse(body);
        }
        if (searchRequest && CmsUrlBuilder.looksUnsupported(body)) {
            throw new VideoException(VideoException.Kind.UNSUPPORTED, "该站不支持搜索");
        }
        throw new VideoException(VideoException.Kind.PARSE, "响应格式无法识别");
    }

    private Http.Response fetchRaw(VideoSite site, String url) throws VideoException {
        try {
            return Http.requestStrict(url, "GET", headersOf(site), null, "UTF-8",
                    site.timeoutMs);
        } catch (IOException e) {
            String msg = e.getMessage() == null ? "" : e.getMessage();
            if (msg.contains("拒绝访问内网") || msg.contains("内网地址")) {
                throw new VideoException(VideoException.Kind.SSRF, "地址被安全策略拦截", e);
            }
            if (msg.contains("严格通道")) {
                throw new VideoException(VideoException.Kind.HTTPS_DROPPED,
                        "非 https 地址被拒绝", e);
            }
            throw new VideoException(VideoException.Kind.NETWORK,
                    com.taotao.wanxiang.util.FriendlyError.of(e), e);
        }
    }

    static Map<String, String> headersOf(VideoSite site) {
        Map<String, String> out = new LinkedHashMap<>();
        if (site.header != null) {
            for (Map.Entry<String, String> e : site.header.entrySet()) {
                String name = Http.sanitizeHeaderName(e.getKey());
                String value = Http.sanitizeHeaderValue(e.getValue());
                if (name != null && value != null && !value.isEmpty()) {
                    out.put(name, value);
                }
            }
        }
        return out;
    }

    static String buildUrl(VideoSite site, String api, String... keyValues) {
        if (site.type == 4) {
            String ext = CmsUrlBuilder.extParam(site.ext);
            if (ext != null) {
                String[] merged = new String[keyValues.length + 2];
                System.arraycopy(keyValues, 0, merged, 0, keyValues.length);
                merged[keyValues.length] = "ext";
                merged[keyValues.length + 1] = ext;
                return CmsUrlBuilder.build(api, merged);
            }
        }
        return CmsUrlBuilder.build(api, keyValues);
    }

    private void persist(VideoSite site) {
        if (store != null) {
            store.onHttpsState(site);
        }
    }
}
