package com.taotao.wanxiang.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

public final class RuleSamples {
    private static final Path DIR = Paths.get(System.getProperty("testdata.dir", "../testdata"));
    private static final Path ORIGINAL = DIR.resolve("clean_rules.json");

    private RuleSamples() {}

    static boolean hasOriginal() {
        return Files.isRegularFile(ORIGINAL);
    }

    public static String read() throws IOException {
        if (hasOriginal()) return new String(Files.readAllBytes(ORIGINAL), StandardCharsets.UTF_8);
        System.out.println("[OFFLINE] clean_rules.json 缺失，使用内置规则及独立的标题迁移样本");
        String exported = ReplaceRuleImport.toLegadoJson(BuiltinRulePack.builtinRules());
        List<Object> entries = Json.asArray(Json.parse(exported));
        String titles = new String(Files.readAllBytes(DIR.resolve("reader/title-only.json")), StandardCharsets.UTF_8);
        entries.addAll(Json.asArray(Json.parse(titles)));
        return Json.stringify(entries);
    }
}
