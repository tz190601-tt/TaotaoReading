package com.taotao.wanxiang.video;

import java.util.ArrayList;
import java.util.List;

public class VideoConfig {

    public long id;
    public String name = "";
    public String source = "";
    public String rawJson = "";
    public long addTime;
    public final List<ParseService> parses = new ArrayList<>();
}
