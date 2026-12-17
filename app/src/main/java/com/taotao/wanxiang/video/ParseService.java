package com.taotao.wanxiang.video;

public class ParseService {

    public String name = "";
    public String url = "";
    public int type;

    public boolean usable() {
        return type == 0 && url != null && !url.trim().isEmpty();
    }
}
