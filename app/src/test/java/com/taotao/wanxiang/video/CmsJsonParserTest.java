package com.taotao.wanxiang.video;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

public class CmsJsonParserTest {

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

    private static String read(String name) throws Exception {
        Path dir = Paths.get(System.getProperty("testdata.dir", "testdata"));
        return new String(Files.readAllBytes(dir.resolve("video").resolve(name)),
                StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        CmsResult list = CmsJsonParser.parse(read("cms_json_list.json"));
        check("paging", list.page == 1 && list.pageCount == 42 && list.total == 831);
        check("items count", list.items.size() == 2);
        VodItem first = list.items.get(0);
        check("18-digit vod_id preserved", "123456789012345678".equals(first.id));
        check("string vod_id", "98765".equals(list.items.get(1).id));
        check("fields", "测试大片".equals(first.name) && "2026".equals(first.year)
                && "国产剧".equals(first.typeName) && "更新至10集".equals(first.remarks));
        check("categories flat", list.categories.size() == 5);

        List<CmsCategory> roots = CmsCategory.buildTree(list.categories);
        check("tree roots", roots.size() == 2);
        check("tree children", roots.get(0).children.size() == 1
                && roots.get(1).children.size() == 2);
        List<CmsCategory> leaves = CmsCategory.leavesOf(roots);
        check("leaves only", leaves.size() == 3);
        boolean hasParent = false;
        for (CmsCategory leaf : leaves) {
            if (leaf.id.equals("1") || leaf.id.equals("2")) {
                hasParent = true;
            }
        }
        check("parent not leaf", !hasParent);

        List<CmsCategory> filtered = CmsCategory.filterByWhitelist(roots,
                java.util.Arrays.asList("电影", "国产剧"));
        check("whitelist keeps movie root", filtered.size() == 2
                && filtered.get(0).name.equals("电影"));
        check("whitelist prunes sibling", filtered.get(1).children.size() == 1
                && filtered.get(1).children.get(0).name.equals("国产剧"));

        CmsResult detail = CmsJsonParser.parse(read("cms_json_detail.json"));
        VodItem item = detail.items.get(0);
        check("detail has play data", item.hasPlayData());
        List<EpisodeParser.PlayLine> lines = item.lines();
        check("detail lines", lines.size() == 2);
        check("detail direct line", lines.get(0).name.equals("m3u8线")
                && lines.get(0).episodes.size() == 2);
        check("detail ad filtered in parse", lines.get(0).episodes.get(1).name.equals("第02集"));
        check("detail page line", lines.get(1).name.equals("解析线")
                && !lines.get(1).episodes.get(0).direct);

        boolean threw = false;
        try {
            CmsJsonParser.parse("not json");
        } catch (VideoException e) {
            threw = e.kind == VideoException.Kind.PARSE;
        }
        check("bad json parse error", threw);

        CmsResult empty = CmsJsonParser.parse("{\"code\":1,\"list\":[]}");
        check("empty list ok", empty.items.isEmpty() && empty.pageCount == 1);

        System.out.println("CmsJsonParserTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
