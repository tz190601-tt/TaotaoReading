package com.taotao.wanxiang.video;

public class WatchEntry {

    public String siteKey = "";
    public String vodId = "";
    public String name = "";
    public String pic = "";
    public String lineName = "";
    public String episodeName = "";
    public long positionMs;
    public long durationMs;
    public long updateTime;

    public int progressPercent() {
        if (durationMs <= 0) {
            return 0;
        }
        long pct = positionMs * 100 / durationMs;
        if (pct < 0) {
            return 0;
        }
        return (int) Math.min(100, pct);
    }
}
