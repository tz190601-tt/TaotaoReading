package com.taotao.wanxiang.video;

import com.taotao.wanxiang.util.Json;

import java.util.List;
import java.util.Map;

public final class CmsJsonParser {

    private CmsJsonParser() {
    }

    public static CmsResult parse(String body) throws VideoException {
        Object root;
        try {
            root = Json.parse(body == null ? "" : body);
        } catch (Exception e) {
            throw new VideoException(VideoException.Kind.PARSE, "JSON 解析失败", e);
        }
        if (!(root instanceof Map)) {
            throw new VideoException(VideoException.Kind.PARSE, "响应不是 JSON 对象");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) root;
        CmsResult result = new CmsResult();
        result.page = parseInt(Json.getString(map, "page", "1"), 1);
        result.pageCount = parseInt(Json.getString(map, "pagecount", "1"), 1);
        result.total = parseLong(Json.getString(map, "total", "0"), 0);

        List<Object> classes = Json.asArray(map.get("class"));
        if (classes != null) {
            for (Object o : classes) {
                Map<String, Object> c = Json.asObject(o);
                if (c == null) {
                    continue;
                }
                String id = Json.getString(c, "type_id", "");
                if (id.isEmpty()) {
                    continue;
                }
                result.categories.add(new CmsCategory(
                        id,
                        Json.getString(c, "type_pid", "0"),
                        Json.getString(c, "type_name", "")));
            }
        }

        List<Object> list = Json.asArray(map.get("list"));
        if (list != null) {
            for (Object o : list) {
                Map<String, Object> v = Json.asObject(o);
                if (v == null) {
                    continue;
                }
                VodItem item = parseItem(v);
                if (!item.id.isEmpty() || !item.name.isEmpty()) {
                    result.items.add(item);
                }
            }
        }
        return result;
    }

    static VodItem parseItem(Map<String, Object> v) {
        VodItem item = new VodItem();
        item.id = Json.getString(v, "vod_id", "").trim();
        item.name = Json.getString(v, "vod_name", "").trim();
        item.pic = Json.getString(v, "vod_pic", "").trim();
        item.remarks = Json.getString(v, "vod_remarks", "").trim();
        item.year = Json.getString(v, "vod_year", "").trim();
        item.area = Json.getString(v, "vod_area", "").trim();
        item.lang = Json.getString(v, "vod_lang", "").trim();
        item.actor = Json.getString(v, "vod_actor", "").trim();
        item.director = Json.getString(v, "vod_director", "").trim();
        item.content = Json.getString(v, "vod_content", "").trim();
        item.typeId = Json.getString(v, "type_id", "").trim();
        item.typeName = Json.getString(v, "type_name", "").trim();
        item.playFrom = Json.getString(v, "vod_play_from", "");
        item.playUrl = Json.getString(v, "vod_play_url", "");
        return item;
    }

    static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    static long parseLong(String s, long def) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return def;
        }
    }
}
