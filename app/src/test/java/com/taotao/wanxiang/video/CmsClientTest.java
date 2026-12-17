package com.taotao.wanxiang.video;

public class CmsClientTest {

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

    private static boolean probeAccepts(String body) {
        try {
            CmsResult parsed = CmsClient.parseBody(body, false);
            return !parsed.categories.isEmpty() || !parsed.items.isEmpty()
                    || parsed.total > 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static VodItem item(String id) {
        VodItem item = new VodItem();
        item.id = id;
        return item;
    }

    public static void main(String[] args) {
        CmsResult two = new CmsResult();
        two.items.add(item("7"));
        two.items.add(item("9"));
        check("pick exact id", CmsClient.pick(two, "9") == two.items.get(1));
        check("pick mismatch rejected", CmsClient.pick(two, "5") == null);
        CmsResult singleWrong = new CmsResult();
        singleWrong.items.add(item("7"));
        check("pick single wrong id rejected", CmsClient.pick(singleWrong, "5") == null);
        CmsResult singleNoId = new CmsResult();
        singleNoId.items.add(item(""));
        check("pick single id-less accepted", CmsClient.pick(singleNoId, "5")
                == singleNoId.items.get(0));
        CmsResult empty = new CmsResult();
        check("pick empty null", CmsClient.pick(empty, "5") == null);

        check("probe accepts list json", probeAccepts(
                "{\"code\":1,\"class\":[{\"type_id\":1,\"type_name\":\"电影\"}],\"list\":[]}"));
        check("probe accepts items json", probeAccepts(
                "{\"code\":1,\"list\":[{\"vod_id\":1,\"vod_name\":\"片\"}]}"));
        check("probe rejects waf json", !probeAccepts(
                "{\"code\":403,\"msg\":\"challenge\"}"));
        check("probe rejects empty json", !probeAccepts("{}"));
        check("probe rejects portal html", !probeAccepts(
                "<html><head><title>portal</title></head><body>hi</body></html>"));
        check("probe rejects garbage", !probeAccepts("not json at all"));
        check("probe accepts xml list", probeAccepts(
                "<rss version=\"5.1\"><list page=\"1\" pagecount=\"2\" recordcount=\"3\">"
                        + "</list><class><ty id=\"1\">电影</ty></class></rss>"));

        System.out.println("CmsClientTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
