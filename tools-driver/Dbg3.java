package com.taotao.reading.source;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

/** 打印 buildSearchRequest 产物 URL（转义可见）：Dbg3 <sources.json> <index> <keywordHex> */
public final class Dbg3 {
    public static void main(String[] args) throws Exception {
        String json = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8);
        List<BookSource> all = BookSource.parseArray(json);
        BookSource src = all.get(Integer.parseInt(args[1]));
        String kw = new String(hex(args[2]), StandardCharsets.UTF_8);
        RuleContext ctx = new RuleContext(src);
        ctx.key = kw;
        SourceEngine.RequestSpec spec = SourceEngine.buildSearchRequest(ctx, src, kw);
        System.out.println("URL>>> [" + spec.url.replace("\n", "\\n") + "]");
        System.out.println("METHOD>>> " + spec.method);
    }

    private static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return b;
    }
}
