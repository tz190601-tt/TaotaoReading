package com.taotao.wanxiang.video;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class VideoSite {

    public static final int HTTPS_UNKNOWN = 0;
    public static final int HTTPS_OK = 1;
    public static final int HTTPS_DROPPED = 2;

    public long configId;
    public String key = "";
    public String name = "";
    public int type;
    public String api = "";
    public boolean searchable = true;
    public boolean filterable = true;
    public int timeoutMs = 12000;
    public Map<String, String> header = new LinkedHashMap<>();
    public List<String> categories;
    public String ext = "";
    public boolean enabled = true;
    public int healthStatus;
    public int healthMs = -1;
    public long healthTime;
    public int searchSupported = -1;
    public int httpsState = HTTPS_UNKNOWN;
    public String effectiveApi = "";

    public String siteKey() {
        return configId + ":" + key;
    }

    public boolean isCms() {
        return type == 0 || type == 1 || type == 4;
    }

    public String displayName() {
        return name == null || name.isEmpty() ? key : name;
    }
}
