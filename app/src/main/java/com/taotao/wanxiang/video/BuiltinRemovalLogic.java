package com.taotao.wanxiang.video;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class BuiltinRemovalLogic {

    private BuiltinRemovalLogic() {
    }

    public static boolean isBuiltinSource(String source) {
        return "builtin".equals(source);
    }

    public static Map<String, String> remapTargets(List<VideoSite> builtinSites,
            List<VideoSite> userSites) {
        Map<String, String> out = new LinkedHashMap<>();
        if (builtinSites == null || userSites == null) {
            return out;
        }
        for (VideoSite builtin : builtinSites) {
            if (builtin == null) {
                continue;
            }
            for (VideoSite user : userSites) {
                if (user != null && sameSite(builtin, user)) {
                    out.put(builtin.siteKey(), user.siteKey());
                    break;
                }
            }
        }
        return out;
    }

    public static boolean sameSite(VideoSite a, VideoSite b) {
        if (a == null || b == null) {
            return false;
        }
        return norm(a.key).equals(norm(b.key)) && norm(a.api).equals(norm(b.api));
    }

    public static String siteSignature(List<VideoSite> sites) {
        if (sites == null || sites.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (VideoSite site : sites) {
            if (site == null) {
                continue;
            }
            sb.append(site.siteKey()).append('|').append(norm(site.api)).append('|')
                    .append(norm(site.name)).append(site.enabled ? '1' : '0')
                    .append('|').append(site.type)
                    .append(site.searchable ? '1' : '0')
                    .append(site.filterable ? '1' : '0')
                    .append('|').append(site.timeoutMs)
                    .append('|').append(norm(site.ext))
                    .append('|').append(site.categories == null ? ""
                            : String.join(",", site.categories))
                    .append('|');
            if (site.header != null) {
                java.util.List<String> keys =
                        new java.util.ArrayList<>(site.header.keySet());
                java.util.Collections.sort(keys);
                for (String k : keys) {
                    sb.append(norm(k)).append('=')
                            .append(norm(site.header.get(k))).append(',');
                }
            }
            sb.append(';');
        }
        return sb.toString();
    }

    public static boolean shouldReloadSites(String loadedSignature,
            List<VideoSite> freshSites, boolean currentSiteMissing) {
        if (currentSiteMissing) {
            return true;
        }
        String fresh = siteSignature(freshSites);
        return !fresh.equals(loadedSignature == null ? "" : loadedSignature);
    }

    private static String norm(String value) {
        return value == null ? "" : value.trim();
    }
}
