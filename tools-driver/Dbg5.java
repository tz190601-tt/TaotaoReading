package com.taotao.reading.source;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

/** Dbg5 <sources.json> <index> <url> — fetchPage 原始响应落盘 /tmp/dbg/mdex-engine-body.json */
public final class Dbg5 {
    public static void main(String[] args) throws Exception {
        String json = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8);
        List<BookSource> all = BookSource.parseArray(json);
        BookSource src = all.get(Integer.parseInt(args[1]));
        com.taotao.reading.util.Http.Response r = SourceEngine.fetchPage(src, args[2], "dbg");
        System.out.println("FINAL " + r.finalUrl);
        System.out.println("LEN " + (r.body == null ? -1 : r.body.length()));
        System.out.println("HEAD " + (r.body == null ? "" : r.body.substring(0, Math.min(200, r.body.length())).replace("\n", " ")));
        Files.writeString(Paths.get("/tmp/dbg/engine-body.bin"), r.body == null ? "" : r.body);
    }
}
