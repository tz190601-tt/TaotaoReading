package com.taotao.wanxiang.video;

import java.util.ArrayList;
import java.util.List;

public class CmsResult {

    public int page = 1;
    public int pageCount = 1;
    public long total;
    public final List<VodItem> items = new ArrayList<>();
    public final List<CmsCategory> categories = new ArrayList<>();

    public boolean hasMore() {
        return page < pageCount;
    }
}
