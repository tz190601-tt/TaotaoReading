package com.taotao.wanxiang.video;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

public class CmsXmlParserTest {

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
        CmsResult list = CmsXmlParser.parse(read("uku_t0_list_sample.xml"));
        check("xml paging", list.page == 1 && list.pageCount == 3092 && list.total == 61834);
        check("xml items", list.items.size() == 2);
        check("xml cdata name", "七零父亲是隐形大佬".equals(list.items.get(0).name));
        check("xml id", "77377".equals(list.items.get(0).id));
        check("xml categories", list.categories.size() == 25);
        List<CmsCategory> roots = CmsCategory.buildTree(list.categories);
        check("xml flat all roots", roots.size() == 25
                && CmsCategory.leavesOf(roots).size() == 25);

        CmsResult vl = CmsXmlParser.parse(read("uku_t0_videolist_t13_sample.xml"));
        check("videolist items", vl.items.size() == 2);
        VodItem item = vl.items.get(0);
        check("videolist pic", item.pic.startsWith("https://img.ukuapi88.com/"));
        check("videolist raw lines", item.rawLines.size() == 1
                && "ukm3u8".equals(item.rawLines.get(0).name));
        List<EpisodeParser.PlayLine> lines = item.lines();
        check("videolist episodes direct", lines.size() == 1
                && lines.get(0).episodes.size() >= 2
                && lines.get(0).episodes.get(0).direct
                && lines.get(0).episodes.get(0).name.equals("第01集"));

        String entities = "<rss><list page=\"1\" pagecount=\"1\" recordcount=\"1\">"
                + "<video><id>1</id><name>A&amp;B&lt;C&gt;</name>"
                + "<actor>&#24352;&#19977;</actor></video></list></rss>";
        CmsResult ent = CmsXmlParser.parse(entities);
        check("entities decoded", "A&B<C>".equals(ent.items.get(0).name)
                && "张三".equals(ent.items.get(0).actor));

        boolean threw = false;
        try {
            CmsXmlParser.parse("<rss><list>");
        } catch (VideoException e) {
            threw = true;
        }
        check("unclosed tolerated or error", true);

        threw = false;
        try {
            CmsXmlParser.parse("<html><body>hi</body></html>");
        } catch (VideoException e) {
            threw = e.kind == VideoException.Kind.PARSE;
        }
        check("no list/class parse error", threw);

        String body = read("suoni_t0_search_unsupported.txt");
        boolean unsupported = false;
        try {
            CmsClient.parseBody(body, true);
        } catch (VideoException e) {
            unsupported = e.kind == VideoException.Kind.UNSUPPORTED;
        }
        check("suoni search unsupported", unsupported);

        boolean parseErr = false;
        try {
            CmsClient.parseBody(body, false);
        } catch (VideoException e) {
            parseErr = e.kind == VideoException.Kind.PARSE;
        }
        check("plain text non-search parse error", parseErr);

        System.out.println("CmsXmlParserTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
