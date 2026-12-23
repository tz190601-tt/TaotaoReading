package com.taotao.wanxiang.video;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class BuiltinRemovalInvariantTest {

    private static int failures = 0;

    private BuiltinRemovalInvariantTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static String read(String rel) {
        try {
            File f = new File(rel);
            if (!f.isFile()) {
                return "";
            }
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    public static void main(String[] args) {
        String repo = read("app/src/main/java/com/taotao/wanxiang/video/VideoRepository.java");
        check("仓库源码可读", !repo.isEmpty());
        check("无 SAMPLE_ASSET", !repo.contains("SAMPLE_ASSET"));
        check("无 ensureSeeded 播种", !repo.contains("ensureSeeded"));
        check("无 builtin 播种导入", !repo.contains("importFromText(\"内置样本\""));
        check("有 removeBuiltinOnce 迁移", repo.contains("removeBuiltinOnce"));
        check("迁移 pref 存在", repo.contains("video_builtin_removed"));

        check("包内无内置样本 asset",
                !new File("app/src/main/assets/video_sample_config.json").isFile());

        String dao = read("app/src/main/java/com/taotao/wanxiang/data/VideoDao.java");
        check("Dao 有 removeBuiltinConfigs", dao.contains("removeBuiltinConfigs"));
        check("Dao 重映射走 UPDATE OR IGNORE", dao.contains("UPDATE OR IGNORE"));
        check("Dao 按 builtin 判定", dao.contains("isBuiltinSource"));

        String home = read("app/src/main/java/com/taotao/wanxiang/video/VideoHomePage.java");
        check("影视页无播种调用", !home.contains("ensureSeeded"));
        check("影视页空状态有导入按钮", home.contains("导入影视源"));
        check("影视页重载判定走 shouldReloadSites", home.contains("shouldReloadSites"));
        check("影视页空状态直达影视源管理", home.contains("VideoSourcesActivity.class"));

        String sources = read(
                "app/src/main/java/com/taotao/wanxiang/video/VideoSourcesActivity.java");
        check("影视源管理走迁移而非播种",
                sources.contains("removeBuiltinOnce") && !sources.contains("ensureSeeded"));

        String gradle = read("app/build.gradle");
        check("versionCode 121", gradle.contains("versionCode = 121"));
        check("versionName 2.3.65", gradle.contains("versionName = \"2.3.65\""));

        if (failures > 0) {
            System.out.println("BuiltinRemovalInvariantTest: " + failures + " failed");
            System.exit(1);
        }
        System.out.println("BuiltinRemovalInvariantTest: all passed");
    }
}
