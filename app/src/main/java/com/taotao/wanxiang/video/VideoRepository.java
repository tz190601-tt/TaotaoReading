package com.taotao.wanxiang.video;

import android.content.Context;

import com.taotao.wanxiang.data.VideoDao;
import com.taotao.wanxiang.util.Http;
import com.taotao.wanxiang.util.Prefs;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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

    private static final String PREF_SEEDED = "video_sample_seeded";
    private static final String SAMPLE_ASSET = "video_sample_config.json";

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

    public void ensureSeeded() {
        if (Prefs.getBool(ctx, PREF_SEEDED, false)) {
            return;
        }
        List<VideoConfig> existing = dao.listConfigs();
        if (!existing.isEmpty()) {
            Prefs.putBool(ctx, PREF_SEEDED, true);
            return;
        }
        String json = readAsset(SAMPLE_ASSET);
        if (json == null) {
            Prefs.putBool(ctx, PREF_SEEDED, true);
            return;
        }
        try {
            importFromText("内置样本", "builtin", json);
        } catch (Exception ignored) {
        }
        Prefs.putBool(ctx, PREF_SEEDED, true);
    }

    public ImportReport importFromText(String name, String source, String json)
            throws VideoException {
        VideoConfigParser.Result parsed = VideoConfigParser.parse(json);
        if (parsed.sites.isEmpty()) {
            throw new VideoException(VideoException.Kind.EMPTY,
                    "配置中没有可用的 CMS 站点");
        }
        long configId = dao.insertConfig(
                name == null || name.trim().isEmpty() ? "影视源" : name.trim(),
                source == null ? "" : source, json, parsed.parses);
        if (configId < 0) {
            throw new VideoException(VideoException.Kind.NETWORK, "保存配置失败");
        }
        dao.replaceConfigSites(configId, parsed.sites);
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

    public ImportReport importFromUrl(String url) throws VideoException {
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
                    e.getMessage() == null ? "拉取配置失败" : e.getMessage(), e);
        }
        if (resp.code != 200) {
            throw new VideoException(VideoException.Kind.HTTP, "HTTP " + resp.code,
                    resp.code);
        }
        String name = hostOf(enforced);
        return importFromText(name.isEmpty() ? "影视源" : name, "url", resp.body);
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

    private String readAsset(String name) {
        InputStream in = null;
        try {
            in = ctx.getAssets().open(name);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) {
                bos.write(buf, 0, r);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
        }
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
