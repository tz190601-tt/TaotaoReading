package com.taotao.wanxiang.video;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class VideoImportAtomicTest {

    private static int failures = 0;

    private VideoImportAtomicTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(new File(path).toPath()),
                StandardCharsets.UTF_8);
    }

    private static String methodBody(String src, String signature) {
        int start = src.indexOf(signature);
        if (start < 0) return "";
        int brace = src.indexOf('{', start);
        if (brace < 0) return "";
        int depth = 0;
        for (int i = brace; i < src.length(); i++) {
            char c = src.charAt(i);
            if (c == '{') depth++;
            if (c == '}') {
                depth--;
                if (depth == 0) return src.substring(brace, i + 1);
            }
        }
        return "";
    }

    public static void main(String[] args) throws Exception {
        String dao = read("app/src/main/java/com/taotao/wanxiang/data/VideoDao.java");
        String body = methodBody(dao, "public long insertConfigWithSites");
        check("有原子导入方法", !body.isEmpty());
        int begin = body.indexOf("beginTransaction");
        int insertConfig = body.indexOf("insert(\"video_configs\"");
        int writeSites = body.indexOf("replaceSitesLocked");
        int success = body.indexOf("setTransactionSuccessful");
        int end = body.indexOf("endTransaction");
        check("同一事务包住写配置与写站点",
                begin >= 0 && begin < insertConfig && insertConfig < writeSites
                        && writeSites < success && success < end);
        check("配置写失败抛错回滚", body.contains("configId < 0")
                && body.contains("throw new IllegalStateException"));
        String sites = methodBody(dao, "private void replaceSitesLocked");
        check("站点写失败抛错回滚", sites.contains("rowId < 0")
                && sites.contains("throw new IllegalStateException"));
        check("有落库计数", dao.contains("public int countConfigSites")
                && dao.contains("SELECT COUNT(*) FROM video_sites"));

        String repo = read(
                "app/src/main/java/com/taotao/wanxiang/video/VideoRepository.java");
        String imp = methodBody(repo, "public ImportReport importFromText");
        check("导入走原子写入", imp.contains("insertConfigWithSites"));
        check("不再分两步写", !imp.contains("dao.insertConfig(")
                && !imp.contains("replaceConfigSites"));
        check("accepted 为实际入库数",
                imp.contains("report.accepted = dao.countConfigSites(configId)"));
        check("accepted 不再用解析数",
                !imp.contains("report.accepted = parsed.sites.size()"));
        check("写入失败转 VideoException",
                imp.contains("catch (RuntimeException")
                        && imp.contains("保存配置失败"));

        if (failures > 0) {
            System.out.println("VideoImportAtomicTest: " + failures + " failed");
            System.exit(1);
        }
        System.out.println("VideoImportAtomicTest: all passed");
    }
}
