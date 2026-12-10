import com.taotao.reading.source.AnalyzeRule;
import com.taotao.reading.source.RuleContext;
import com.taotao.reading.util.Json;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 任意规则对任意 JSON 体的单点求值：Dbg4 <bodyFile> <rule...>（规则直接从命令行取） */
public final class Dbg4 {
    public static void main(String[] args) throws Exception {
        String body = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8);
        Object base = Json.parse(body);
        RuleContext ctx = new RuleContext(null);
        for (int i = 1; i < args.length; i++) {
            System.out.println("RULE>>> " + args[i]);
            System.out.println("VALUE>>> [" + AnalyzeRule.getString(ctx, base, args[i]) + "]");
        }
    }
}
