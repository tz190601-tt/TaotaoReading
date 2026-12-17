package com.taotao.wanxiang.video;

public class VideoItemCacheTest {

    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    private static VodItem item(String id, int playUrlChars) {
        VodItem item = new VodItem();
        item.id = id;
        if (playUrlChars > 0) {
            StringBuilder sb = new StringBuilder(playUrlChars);
            for (int i = 0; i < playUrlChars; i++) {
                sb.append('x');
            }
            item.playUrl = sb.toString();
        }
        return item;
    }

    public static void main(String[] args) {
        VideoItemCache.clear();
        VideoItemCache.put("s", item("1", 0));
        check("basic get", VideoItemCache.get("s", "1") != null);
        check("missing null", VideoItemCache.get("s", "2") == null);
        check("other site null", VideoItemCache.get("t", "1") == null);

        VideoItemCache.clear();
        for (int i = 0; i < 70; i++) {
            VideoItemCache.put("s", item(String.valueOf(i), 0));
        }
        check("count cap evicts eldest", VideoItemCache.get("s", "0") == null
                && VideoItemCache.get("s", "5") == null);
        check("count cap keeps newest", VideoItemCache.get("s", "69") != null
                && VideoItemCache.get("s", "6") != null);

        VideoItemCache.clear();
        for (int i = 0; i < 64; i++) {
            VideoItemCache.put("s", item(String.valueOf(i), 0));
        }
        VideoItemCache.get("s", "0");
        VideoItemCache.put("s", item("64", 0));
        check("lru refresh protects", VideoItemCache.get("s", "0") != null);
        check("lru evicts next eldest", VideoItemCache.get("s", "1") == null);

        VideoItemCache.clear();
        VideoItemCache.put("s", item("big1", 1500000));
        VideoItemCache.put("s", item("big2", 1500000));
        check("byte cap evicts eldest big", VideoItemCache.get("s", "big1") == null);
        check("byte cap keeps newest big", VideoItemCache.get("s", "big2") != null);

        VideoItemCache.clear();
        VideoItemCache.put("s", item("huge", 3000000));
        check("single oversized kept", VideoItemCache.get("s", "huge") != null);

        VideoItemCache.clear();
        VodItem first = item("1", 0);
        VodItem second = item("1", 0);
        VideoItemCache.put("s", first);
        VideoItemCache.put("s", second);
        check("replace same key", VideoItemCache.get("s", "1") == second);

        VideoItemCache.clear();
        check("clear empties", VideoItemCache.get("s", "1") == null);

        System.out.println("VideoItemCacheTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
