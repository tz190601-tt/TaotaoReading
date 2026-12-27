package com.taotao.wanxiang.data;

import com.taotao.wanxiang.util.Json;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class FreezeBackupTest {
    public static void main(String[] args) throws Exception {
        Map<String, Object> book = Map.of("_id", 17L, "name", "示例🌱", "type", 2,
                "book_url", "https://example.org/book/17");
        Map<String, Object> prefs = new LinkedHashMap<>();
        for (int i = 0; i < 650; i++) {
            prefs.put("comic_pos_17_" + i, "p5@0.250");
            prefs.put("option_" + i, "值" + i);
        }
        prefs.put("reader_theme", "dark");
        prefs.put("comic_pos_42_0", "p0@0.000");
        prefs.put("comic_pos_17_900", "bad");
        prefs.put("cookie", "excluded");
        Map<String, Object> doc = BackupLogic.buildDocument(Map.of("books", List.of(book)),
                prefs, null, "", 1L, "test", 15);
        Map<String, Object> main = Json.asObject(Json.asObject(doc.get("settings")).get("main"));
        check(main.size() == 651 && main.containsKey("reader_theme"), "完整设置");
        check(!main.containsKey("cookie") && !main.containsKey("comic_pos_17_0"), "独立保存");
        Map<String, Long> ids = Map.of(BackupLogic.bookIdentity(book), 42L);
        Map<String, String> mapped = ComicPositionBackup.remap(doc, ids);
        check(mapped.size() == 650 && "p5@0.250".equals(mapped.get("comic_pos_42_0")), "映射进度");
        check(ComicPositionBackup.remap(doc, Map.of()).isEmpty(), "无匹配不写入");
        byte[] expected = Json.stringify(doc).getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        BackupStreams.write(doc, out, expected.length);
        check(java.util.Arrays.equals(expected, out.toByteArray()), "流式导出逐字节一致");
        try {
            BackupStreams.write(doc, new ByteArrayOutputStream(), expected.length - 1);
            throw new AssertionError("超限未拒绝");
        } catch (IOException expectedFailure) {
            check(expectedFailure.getMessage().contains("64 MiB"), "明确超限");
        }
        doc.put("comic_positions", List.of());
        try {
            BackupLogic.validate(doc);
            throw new AssertionError("损坏的漫画进度不应静默通过");
        } catch (IllegalArgumentException expectedFailure) {
            check(expectedFailure.getMessage().contains("漫画进度"), "提示漫画进度损坏");
        }
        doc.remove("comic_positions");
        main.put("comic_pos_17_7", Map.of("t", "s", "v", "p2@0.125"));
        main.put("comic_pos_42_7", Map.of("t", "s", "v", "p6@1.000"));
        check(ComicPositionBackup.remap(doc, ids).equals(Map.of("comic_pos_42_7", "p2@0.125")), "旧版迁移");
        Json.asArray(Json.asObject(doc.get("tables")).get("books")).add(
                Map.of("_id", 17L, "name", "冲突", "type", 2));
        check(ComicPositionBackup.remap(doc, ids).isEmpty(), "歧义 ID 不误绑");
        for (int i = 0; i < BackupLogic.MAX_PREFS; i++) prefs.put("extra_" + i, true);
        try {
            BackupLogic.sanitizePrefs(prefs);
            throw new AssertionError("设置超限不应截断");
        } catch (IllegalArgumentException expectedFailure) {
            check(expectedFailure.getMessage().contains("上限"), "设置超限明示");
        }
        System.out.println("FreezeBackupTest OK");
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
