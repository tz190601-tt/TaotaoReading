package com.taotao.wanxiang.video;

import java.util.ArrayList;
import java.util.List;

public class VodItem {

    public static class RawLine {
        public String name = "";
        public String episodes = "";

        public RawLine() {
        }

        public RawLine(String name, String episodes) {
            this.name = name == null ? "" : name;
            this.episodes = episodes == null ? "" : episodes;
        }
    }

    public String id = "";
    public String name = "";
    public String pic = "";
    public String remarks = "";
    public String year = "";
    public String area = "";
    public String lang = "";
    public String actor = "";
    public String director = "";
    public String content = "";
    public String typeId = "";
    public String typeName = "";
    public String playFrom = "";
    public String playUrl = "";
    public final List<RawLine> rawLines = new ArrayList<>();

    public boolean hasPlayData() {
        return !rawLines.isEmpty()
                || (playUrl != null && !playUrl.trim().isEmpty());
    }

    public List<EpisodeParser.PlayLine> lines() {
        if (!rawLines.isEmpty()) {
            return EpisodeParser.parse(rawLines);
        }
        return EpisodeParser.parse(playFrom, playUrl);
    }

    public String metaLine() {
        StringBuilder sb = new StringBuilder();
        appendMeta(sb, year);
        appendMeta(sb, area);
        appendMeta(sb, typeName);
        appendMeta(sb, lang);
        return sb.toString();
    }

    private static void appendMeta(StringBuilder sb, String v) {
        if (v == null || v.trim().isEmpty()) {
            return;
        }
        if (sb.length() > 0) {
            sb.append(" · ");
        }
        sb.append(v.trim());
    }
}
