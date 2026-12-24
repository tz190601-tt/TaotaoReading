package com.taotao.wanxiang.ui;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class MineAggregateV2369Test {
    private static int failures = 0;
    private MineAggregateV2369Test() {}
    private static void check(String name, boolean cond) {
        System.out.println((cond ? "ok - " : "FAIL - ") + name);
        if (!cond) failures++;
    }
    private static String read(String rel) {
        for (String prefix : new String[]{"", "app/", "../", "../../"}) {
            try {
                File f = new File(prefix + rel);
                if (f.isFile()) return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            } catch (Exception ignored) {}
        }
        return "";
    }
    public static void main(String[] args) {
        String mine = read("src/main/java/com/taotao/wanxiang/ui/MinePage.java");
        String main = read("src/main/java/com/taotao/wanxiang/MainActivity.java");
        check("only aggregate in source group", mine.contains("聚合源导入")
                && !mine.contains("书源管理") && !mine.contains("影视源管理")
                && !mine.contains("音乐源管理"));
        check("aggregate reuses ui logic", mine.contains("AggregateImportUi.tryHandle"));
        check("request code wired", main.contains("REQ_AGGREGATE_IMPORT = 1010")
                && main.contains("handleAggregateImportResult"));
        check("default start home", PageKeys.HOME.equals(PageKeys.resolveInitial(null, null, "")));
        check("explicit start kept", PageKeys.BOOKS.equals(PageKeys.resolveInitial(null, null, PageKeys.BOOKS)));
        String gradle = read("app/build.gradle");
        String glass = read("src/main/java/com/taotao/wanxiang/ui/GlassDialog.java");
        check("dialog status bar safe margin", glass.contains("status_bar_height")
                && glass.contains("plp.topMargin") && glass.contains("0.62f"));
        check("version 125 2.3.72", gradle.contains("versionCode = 128")
                && gradle.contains("versionName = \"2.3.72\""));
        System.out.println("MineAggregateV2369Test failed=" + failures);
        if (failures > 0) System.exit(1);
    }
}
