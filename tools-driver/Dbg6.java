import com.taotao.reading.source.AnalyzeRule;
import com.taotao.reading.source.BookSource;
import com.taotao.reading.source.RuleContext;
import com.taotao.reading.util.Json;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

/** Dbg6 <sources.json> <index> <bodyFile> — 对 body 跑 ruleToc.chapterList 并逐条取 chapterName/chapterUrl */
public final class Dbg6 {
    public static void main(String[] args) throws Exception {
        String json = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8);
        List<BookSource> all = BookSource.parseArray(json);
        BookSource src = all.get(Integer.parseInt(args[1]));
        String body = new String(Files.readAllBytes(Paths.get(args[2])), StandardCharsets.UTF_8);
        Object base = Json.parse(body);
        RuleContext ctx = new RuleContext(src);
        ctx.baseUrl = "https://api.mangadex.org/manga/test/feed?limit=96&offset=0";
        String listRule = src.ruleToc.get("chapterList");
        List<Object> els = AnalyzeRule.getElements(ctx, base, listRule);
        System.out.println("ELEMENTS " + els.size());
        for (int i = 0; i < Math.min(4, els.size()); i++) {
            Object el = els.get(i);
            System.out.println("EL" + i + " class=" + (el == null ? "null" : el.getClass().getName())
                    + " title=[" + AnalyzeRule.getString(ctx, el, src.ruleToc.get("chapterName")) + "]"
                    + " url=[" + AnalyzeRule.getString(ctx, el, src.ruleToc.get("chapterUrl")) + "]");
        }
    }
}
