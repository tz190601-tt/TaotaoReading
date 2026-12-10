import com.taotao.reading.source.AnalyzeRule;
import com.taotao.reading.source.BookSource;
import com.taotao.reading.source.RuleContext;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

/** 对某个源的某条字段规则做单点求值：Dbg2 <sources.json> <index> <bodyFile> <mapName> <field> */
public final class Dbg2 {
    public static void main(String[] args) throws Exception {
        String json = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8);
        List<BookSource> all = BookSource.parseArray(json);
        BookSource src = all.get(Integer.parseInt(args[1]));
        String body = new String(Files.readAllBytes(Paths.get(args[2])), StandardCharsets.UTF_8);
        Map<String, String> ruleMap = "ruleBookInfo".equals(args[3]) ? src.ruleBookInfo
                : "ruleToc".equals(args[3]) ? src.ruleToc
                : "ruleSearch".equals(args[3]) ? src.ruleSearch : src.ruleContent;
        String rule = ruleMap.get(args[4]);
        System.out.println("RULE>>> " + rule);
        RuleContext ctx = new RuleContext(src);
        ctx.baseUrl = src.bookSourceUrl;
        Object base = body;
        if (args.length > 5 && "json".equals(args[5])) {
            try { base = com.taotao.reading.util.Json.parse(body); } catch (Exception ignored) { }
        }
        // 可选第 7 参起：k=v 预置 ctx 变量（如 bid=107477）
        for (int i = 6; i < args.length; i++) {
            int eq = args[i].indexOf('=');
            if (eq > 0) ctx.vars.put(args[i].substring(0, eq), args[i].substring(eq + 1));
        }
        String v = AnalyzeRule.getString(ctx, base, rule);
        System.out.println("VALUE>>> [" + v + "]");
        System.out.println("VARS>>> " + ctx.vars);
    }
}
