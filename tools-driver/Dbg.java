import com.taotao.reading.source.AnalyzeRule;
import com.taotao.reading.source.RuleContext;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

/** 单点调试：对一份 JSON 响应跑 getElements + 字段规则，打印元素类型与字段值。 */
public final class Dbg {
    public static void main(String[] args) throws Exception {
        String body = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8);
        String listRule = args[1];
        RuleContext ctx = new RuleContext(null);
        List<Object> els = AnalyzeRule.getElements(ctx, body, listRule);
        System.out.println("ELEMENTS " + els.size());
        for (int i = 0; i < Math.min(3, els.size()); i++) {
            Object el = els.get(i);
            System.out.println("EL" + i + " class=" + (el == null ? "null" : el.getClass().getName())
                    + " str=" + String.valueOf(el).substring(0, Math.min(120, String.valueOf(el).length())));
            for (int a = 2; a + 1 < args.length; a += 2) {
                System.out.println("  " + args[a] + " = [" + AnalyzeRule.getString(ctx, el, args[a + 1]) + "]");
            }
        }
    }
}
