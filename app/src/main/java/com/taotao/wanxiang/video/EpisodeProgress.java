package com.taotao.wanxiang.video;

public class EpisodeProgress {

    public String siteKey = "";
    public String vodId = "";
    public String lineName = "";
    public String episodeName = "";
    public long positionMs;
    public long durationMs;
    public boolean watched;
    public long updateTime;

    public static String mapKey(String lineName, String episodeName) {
        return (lineName == null ? "" : lineName) + "\u0001"
                + (episodeName == null ? "" : episodeName);
    }

    public String mapKey() {
        return mapKey(lineName, episodeName);
    }
}
