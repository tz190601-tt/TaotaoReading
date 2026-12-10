import com.taotao.reading.source.AnalyzeRule;
import com.taotao.reading.source.BookSource;
import com.taotao.reading.source.RuleContext;
import com.taotao.reading.util.Json;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

/** Dbg7 <sources.json> <index> <bodyFile> <js...> — 对 body 逐个跑 @js 探针脚本打印结果 */
public final class Dbg7 {
    public static void main(String[] args) throws Exception {
        String json = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8);
        List<BookSource> all = BookSource.parseArray(json);
        BookSource src = all.get(Integer.parseInt(args[1]));
        String body = new String(Files.readAllBytes(Paths.get(args[2])), StandardCharsets.UTF_8);
        Object base = Json.parse(body);
        RuleContext ctx = new RuleContext(src);
        ctx.baseUrl = "https://api.mangadex.org/manga/test/feed?limit=96&offset=0";
        for (int i = 3; i < args.length; i++) {
            String rule = "@js:" + args[i];
            System.out.println("PROBE>>> " + args[i]);
            System.out.println("VALUE>>> [" + AnalyzeRule.getString(ctx, base, rule) + "]");
        }
    }
}
