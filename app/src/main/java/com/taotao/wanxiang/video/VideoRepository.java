package com.taotao.wanxiang.video;

import android.content.Context;

import com.taotao.wanxiang.data.VideoDao;
import com.taotao.wanxiang.util.Http;
import com.taotao.wanxiang.util.Prefs;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class VideoRepository {

    public static class ImportReport {
        public long configId;
        public int accepted;
        public int skippedSpider;
        public int skippedUnknown;
        public int skippedInvalid;
        public int duplicateKeys;
        public int httpSites;
    }

    private static final String PREF_BUILTIN_REMOVED = "video_builtin_removed";

    private final Context ctx;
    private final VideoDao dao;
    private final CmsClient client;

    public VideoRepository(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.dao = new VideoDao(this.ctx);
        this.client = new CmsClient(new CmsClient.HttpsStateStore() {
            @Override
            public void onHttpsState(VideoSite site) {
                dao.updateHttpsState(site);
            }
        });
    }

    public VideoDao dao() {
        return dao;
    }

    public CmsClient client() {
        return client;
    }

    public void removeBuiltinOnce() {
        if (Prefs.getBool(ctx, PREF_BUILTIN_REMOVED, false)) {
            return;
        }
        try {
            dao.removeBuiltinConfigs();
            Prefs.putBool(ctx, PREF_BUILTIN_REMOVED, true);
        } catch (Exception ignored) {
        }
    }

    public ImportReport importFromText(String name, String source, String json)
            throws VideoException {
        VideoConfigParser.Result parsed = VideoConfigParser.parse(json);
        if (parsed.sites.isEmpty()) {
            throw new VideoException(VideoException.Kind.EMPTY,
                    "配置中没有可用的 CMS 站点");
        }
        long configId;
        try {
            configId = dao.insertConfigWithSites(
                    name == null || name.trim().isEmpty() ? "影视源" : name.trim(),
                    source == null ? "" : source, json, parsed.parses, parsed.sites);
        } catch (RuntimeException e) {
            throw new VideoException(VideoException.Kind.NETWORK, "保存配置失败", e);
        }
        ImportReport report = new ImportReport();
        report.configId = configId;
        report.accepted = dao.countConfigSites(configId);
        report.skippedSpider = parsed.skippedSpider;
        report.skippedUnknown = parsed.skippedUnknown;
        report.skippedInvalid = parsed.skippedInvalid;
        report.duplicateKeys = parsed.duplicateKeys;
        report.httpSites = parsed.httpSites;
        return report;
    }

    public static List<ParseService> mergeParses(List<ParseService> existing,
                                                 List<ParseService> incoming) {
        java.util.LinkedHashMap<String, ParseService> byUrl =
                new java.util.LinkedHashMap<>();
        if (existing != null) {
            for (ParseService p : existing) {
                if (p != null && p.url != null && !p.url.trim().isEmpty()) {
                    byUrl.put(p.url.trim(), p);
                }
            }
        }
        if (incoming != null) {
            for (ParseService p : incoming) {
                if (p != null && p.url != null && !p.url.trim().isEmpty()) {
                    byUrl.put(p.url.trim(), p);
                }
            }
        }
        return new ArrayList<>(byUrl.values());
    }

    public ImportReport importAggregate(String name, String json)
            throws VideoException {
        VideoConfigParser.Result parsed = VideoConfigParser.parse(json);
        if (parsed.sites.isEmpty()) {
            throw new VideoException(VideoException.Kind.EMPTY,
                    "配置中没有可用的 CMS 站点");
        }
        String configName = name == null || name.trim().isEmpty()
                ? "涛涛万象聚合源" : name.trim();
        long configId = -1;
        java.util.List<ParseService> existingParses = null;
        for (VideoConfig config : dao.listConfigs()) {
            if ("aggregate".equals(config.source)) {
                configId = config.id;
                existingParses = config.parses;
                break;
            }
        }
        try {
            if (configId > 0) {
                dao.upsertConfigSites(configId, parsed.sites);
                dao.updateConfigRaw(configId, configName, json,
                        mergeParses(existingParses, parsed.parses));
            } else {
                configId = dao.insertConfigWithSites(
                        configName, "aggregate", json, parsed.parses, parsed.sites);
            }
        } catch (RuntimeException e) {
            throw new VideoException(VideoException.Kind.NETWORK, "保存配置失败", e);
        }
        ImportReport report = new ImportReport();
        report.configId = configId;
        report.accepted = parsed.sites.size();
        report.skippedSpider = parsed.skippedSpider;
        report.skippedUnknown = parsed.skippedUnknown;
        report.skippedInvalid = parsed.skippedInvalid;
        report.duplicateKeys = parsed.duplicateKeys;
        report.httpSites = parsed.httpSites;
        return report;
    }

    public String fetchConfigText(String url) throws VideoException {
        String trimmed = url == null ? "" : url.trim();
        String enforced = GuardedHttpLogic.enforceHttps(trimmed);
        if (enforced == null) {
            throw new VideoException(VideoException.Kind.HTTPS_DROPPED,
                    "只支持 https 配置地址");
        }
        Http.Response resp;
        try {
            resp = Http.requestStrict(enforced, "GET", null, null, "UTF-8", 15000);
        } catch (IOException e) {
            throw new VideoException(VideoException.Kind.NETWORK,
                    com.taotao.wanxiang.util.FriendlyError.of(e), e);
        }
        if (resp.code != 200) {
            throw new VideoException(VideoException.Kind.HTTP, "HTTP " + resp.code,
                    resp.code);
        }
        return resp.body;
    }

    public ImportReport importFromUrl(String url) throws VideoException {
        String body = fetchConfigText(url);
        String name = hostOf(GuardedHttpLogic.enforceHttps(url.trim()));
        return importFromText(name.isEmpty() ? "影视源" : name, "url", body);
    }

    public List<VideoSite> sites() {
        return dao.listAllSites();
    }

    public List<VideoSite> enabledSites() {
        List<VideoSite> out = new ArrayList<>();
        for (VideoSite site : dao.listAllSites()) {
            if (site.enabled && site.isCms()) {
                out.add(site);
            }
        }
        return out;
    }

    public List<ParseService> parsesFor(VideoSite site) {
        if (site == null) {
            return new ArrayList<>();
        }
        VideoConfig config = dao.getConfig(site.configId);
        return config == null ? new ArrayList<>() : config.parses;
    }

    public void probeSite(VideoSite site) {
        long start = System.currentTimeMillis();
        try {
            if (site.httpsState == VideoSite.HTTPS_DROPPED
                    && HttpsUpgrade.isHttp(site.api == null ? "" : site.api.trim())) {
                site.httpsState = VideoSite.HTTPS_UNKNOWN;
                site.effectiveApi = "";
                dao.updateHttpsState(site);
            }
            client.home(site);
            site.healthStatus = 1;
            site.healthMs = (int) (System.currentTimeMillis() - start);
        } catch (VideoException e) {
            site.healthStatus = 2;
            site.healthMs = -1;
        } catch (Exception e) {
            site.healthStatus = 2;
            site.healthMs = -1;
        }
        site.healthTime = System.currentTimeMillis();
        dao.updateHealth(site);
    }

    private static String hostOf(String url) {
        try {
            String host = new java.net.URL(url).getHost();
            return host == null ? "" : host;
        } catch (Exception e) {
            return "";
        }
    }
}
