package com.taotao.wanxiang.video;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class EpisodeParser {

    public static class Episode {
        public String name = "";
        public String url = "";
        public boolean direct;

        public Episode() {
        }

        public Episode(String name, String url, boolean direct) {
            this.name = name;
            this.url = url;
            this.direct = direct;
        }
    }

    public static class PlayLine {
        public String name = "";
        public final List<Episode> episodes = new ArrayList<>();
        public int directCount;

        public boolean hasDirect() {
            return directCount > 0;
        }

        public Episode episodeAt(int index) {
            if (index < 0 || index >= episodes.size()) {
                return null;
            }
            return episodes.get(index);
        }

        public int indexOfEpisode(String episodeName) {
            if (episodeName == null) {
                return -1;
            }
            for (int i = 0; i < episodes.size(); i++) {
                if (episodeName.equals(episodes.get(i).name)) {
                    return i;
                }
            }
            return -1;
        }
    }

    private static final String[] AD_KEYWORDS = {
            "广告", "加群", "公众号", "防走失", "备用域名", "微信", "QQ群", "最新地址"
    };

    private EpisodeParser() {
    }

    public static List<PlayLine> parse(String playFrom, String playUrl) {
        List<VodItem.RawLine> raw = new ArrayList<>();
        if (playUrl == null || playUrl.trim().isEmpty()) {
            return parse(raw);
        }
        String[] urlGroups = playUrl.split("\\$\\$\\$", -1);
        List<String> names = splitNames(playFrom, urlGroups.length);
        for (int i = 0; i < urlGroups.length; i++) {
            String name = i < names.size() ? names.get(i) : "";
            raw.add(new VodItem.RawLine(name, urlGroups[i]));
        }
        return parse(raw);
    }

    static List<String> splitNames(String playFrom, int groupCount) {
        List<String> out = new ArrayList<>();
        if (playFrom == null || playFrom.trim().isEmpty()) {
            return out;
        }
        String from = playFrom.trim();
        if (from.contains("$$$")) {
            for (String s : from.split("\\$\\$\\$", -1)) {
                out.add(s.trim());
            }
            return out;
        }
        if (groupCount > 1 && from.contains(",")) {
            String[] parts = from.split(",", -1);
            if (parts.length == groupCount) {
                for (String s : parts) {
                    out.add(s.trim());
                }
                return out;
            }
        }
        out.add(from);
        return out;
    }

    public static List<PlayLine> parse(List<VodItem.RawLine> rawLines) {
        List<PlayLine> lines = new ArrayList<>();
        if (rawLines == null) {
            return lines;
        }
        int index = 0;
        for (VodItem.RawLine raw : rawLines) {
            index++;
            if (raw == null || raw.episodes == null || raw.episodes.trim().isEmpty()) {
                continue;
            }
            PlayLine line = new PlayLine();
            line.name = raw.name == null || raw.name.trim().isEmpty()
                    ? "线路" + index : raw.name.trim();
            for (String segment : raw.episodes.split("#", -1)) {
                Episode ep = parseEpisode(segment);
                if (ep == null) {
                    continue;
                }
                line.episodes.add(ep);
                if (ep.direct) {
                    line.directCount++;
                }
            }
            if (!line.episodes.isEmpty()) {
                lines.add(line);
            }
        }
        List<PlayLine> ordered = new ArrayList<>();
        for (PlayLine l : lines) {
            if (l.hasDirect()) {
                ordered.add(l);
            }
        }
        for (PlayLine l : lines) {
            if (!l.hasDirect()) {
                ordered.add(l);
            }
        }
        return ordered;
    }

    static Episode parseEpisode(String segment) {
        if (segment == null) {
            return null;
        }
        String seg = segment.trim();
        if (seg.isEmpty()) {
            return null;
        }
        int dollar = seg.indexOf('$');
        String name;
        String url;
        if (dollar < 0) {
            name = "";
            url = seg;
        } else {
            name = seg.substring(0, dollar).trim();
            url = seg.substring(dollar + 1).trim();
        }
        if (url.isEmpty()) {
            return null;
        }
        if (isAdName(name)) {
            return null;
        }
        if (name.isEmpty()) {
            name = "播放";
        }
        return new Episode(name, url, isDirectUrl(url));
    }

    static boolean isAdName(String name) {
        if (name == null || name.isEmpty()) {
            return false;
        }
        for (String kw : AD_KEYWORDS) {
            if (name.contains(kw)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isDirectUrl(String url) {
        if (url == null) {
            return false;
        }
        String u = url.trim().toLowerCase(Locale.ROOT);
        int hash = u.indexOf('#');
        if (hash >= 0) {
            u = u.substring(0, hash);
        }
        return u.contains(".m3u8") || u.contains(".mp4");
    }

    public static boolean isHlsUrl(String url) {
        if (url == null) {
            return false;
        }
        String u = url.trim().toLowerCase(Locale.ROOT);
        int hash = u.indexOf('#');
        if (hash >= 0) {
            u = u.substring(0, hash);
        }
        return u.contains(".m3u8");
    }
}
