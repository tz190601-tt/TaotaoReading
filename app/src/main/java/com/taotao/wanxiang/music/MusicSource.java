package com.taotao.wanxiang.music;

import java.util.ArrayList;
import java.util.List;

public class MusicSource {

    public String id = "";
    public String name = "";
    public String baseUrl = "";
    public String search = "";
    public String play = "";
    public int protocolVersion = 1;
    public MusicMapping mapping;
    public String operationsJson = "";
    public List<String> mediaHosts = new ArrayList<>();
    public boolean enabled = true;
    public int sortOrder;
    public String configUrl = "";
    public long addTime;
    public int healthStatus;
    public long healthTime;

    public String host() {
        return MusicLogic.hostOf(baseUrl);
    }

    public MusicSource copy() {
        MusicSource s = new MusicSource();
        s.id = id;
        s.name = name;
        s.baseUrl = baseUrl;
        s.search = search;
        s.play = play;
        s.protocolVersion = protocolVersion;
        s.mapping = mapping == null ? null : mapping.copy();
        s.operationsJson = operationsJson;
        s.mediaHosts = new ArrayList<>(mediaHosts);
        s.enabled = enabled;
        s.sortOrder = sortOrder;
        s.configUrl = configUrl;
        s.addTime = addTime;
        s.healthStatus = healthStatus;
        s.healthTime = healthTime;
        return s;
    }
}
