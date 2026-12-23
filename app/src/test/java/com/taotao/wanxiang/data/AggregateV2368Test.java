package com.taotao.wanxiang.data;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class AggregateV2368Test {

    private static int failures = 0;

    private AggregateV2368Test() {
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
        for (String prefix : new String[]{"", "app/", "../", "../../"}) {
            try {
                File f = new File(prefix + rel);
                if (f.isFile()) {
                    return new String(Files.readAllBytes(f.toPath()),
                            StandardCharsets.UTF_8);
                }
            } catch (Exception ignored) {
            }
        }
        return "";
    }

    private static final String AGGREGATE = "{"
            + "\"taotaoAggregate\":1,\"name\":\"涛涛万象聚合源\",\"version\":\"20261223\","
            + "\"bookSources\":["
            + "{\"bookSourceName\":\"示例书源\",\"bookSourceUrl\":\"https://book.example.com\","
            + "\"bookSourceType\":0,\"enabled\":true},"
            + "{\"bookSourceName\":\"示例漫画\",\"bookSourceUrl\":\"https://comic.example.com\","
            + "\"bookSourceType\":2,\"enabled\":true},"
            + "{\"bookSourceName\":\"重复书源\",\"bookSourceUrl\":\"https://book.example.com\","
            + "\"bookSourceType\":0,\"enabled\":true}],"
            + "\"videoSites\":["
            + "{\"key\":\"v1\",\"name\":\"示例影视\",\"type\":1,"
            + "\"api\":\"https://video.example.com/api.php/provide/vod\"},"
            + "{\"key\":\"spider\",\"name\":\"蜘蛛源\",\"type\":3,"
            + "\"api\":\"csp_Spider\"}],"
            + "\"musicSources\":["
            + "{\"id\":\"audius\",\"name\":\"Audius（整曲）\","
            + "\"baseUrl\":\"https://api.audius.co\","
            + "\"search\":\"/v1/tracks/search?query={query}&limit=20\","
            + "\"mediaHosts\":[\"*\"],\"enabled\":true,"
            + "\"mapping\":{\"itemsPath\":\"data\",\"id\":\"id\",\"title\":\"title\","
            + "\"artist\":\"user.name\",\"playUrl\":\"stream.url\"}}]"
            + "}";

    public static void main(String[] args) {
        check("aggregate detected", AggregateImporter.isAggregate(AGGREGATE));
        check("plain book array not aggregate",
                !AggregateImporter.isAggregate("[{\"bookSourceName\":\"x\"}]"));
        check("tvbox config not aggregate",
                !AggregateImporter.isAggregate("{\"sites\":[]}"));
        check("music config not aggregate",
                !AggregateImporter.isAggregate("{\"version\":2,\"sources\":[]}"));
        check("garbage not aggregate", !AggregateImporter.isAggregate("not json"));
        check("null not aggregate", !AggregateImporter.isAggregate(null));

        AggregateImporter.Sections sections = AggregateImporter.parse(AGGREGATE);
        check("sections counts", sections.bookCount == 3
                && sections.videoCount == 2 && sections.musicCount == 1);
        check("sections name version", "涛涛万象聚合源".equals(sections.name)
                && "20261223".equals(sections.version));
        check("sections no errors", sections.errors.isEmpty());

        AggregateImporter.Preview preview = AggregateImporter.preview(AGGREGATE);
        check("preview book dedup", preview.bookValid == 2);
        check("preview comic counted", preview.bookComic == 1);
        check("preview video valid", preview.videoValid == 1);
        check("preview video spider skipped", preview.videoSkipped >= 1);
        check("preview music valid", preview.musicSources.size() == 1
                && "audius".equals(preview.musicSources.get(0).id));
        check("preview message counts", preview.message().contains("书源 2")
                && preview.message().contains("影视站点 1")
                && preview.message().contains("音乐源 1"));
        check("preview message discloses wildcard media host",
                preview.message().contains("任意 HTTPS 域名"));
        check("preview message overwrite only",
                preview.message().contains("不删除已有源"));

        AggregateImporter.Sections badVersion = AggregateImporter.parse(
                "{\"taotaoAggregate\":2,\"bookSources\":[{}]}");
        check("unsupported aggregate version rejected",
                !badVersion.errors.isEmpty() && !badVersion.hasAny());
        AggregateImporter.Sections empty = AggregateImporter.parse(
                "{\"taotaoAggregate\":1}");
        check("empty aggregate rejected", !empty.hasAny()
                && !empty.errors.isEmpty());

        String v3 = "{\"taotaoAggregate\":1,\"musicSources\":[{"
                + "\"id\":\"v3src\",\"name\":\"V3 源\",\"baseUrl\":\"https://music.example.com\","
                + "\"enabled\":true,\"operations\":{"
                + "\"search\":{\"method\":\"POST\",\"path\":\"/search\","
                + "\"params\":{\"q\":\"{query}\"}},"
                + "\"resolve\":{\"method\":\"GET\",\"path\":\"/play/{id}\"}},"
                + "\"mapping\":{\"itemsPath\":\"data\",\"id\":\"id\",\"title\":\"title\","
                + "\"playUrl\":\"url\"}}]}";
        AggregateImporter.Preview v3Preview = AggregateImporter.preview(v3);
        check("v3 music section parsed as v3", v3Preview.musicSources.size() == 1
                && v3Preview.musicSources.get(0).protocolVersion == 3);

        AggregateImporter.Report report = new AggregateImporter.Report();
        report.bookSaved = 50;
        report.bookComic = 9;
        report.videoAccepted = 35;
        report.musicAdded = 4;
        check("report summary three counts", report.summary().contains("书源 50")
                && report.summary().contains("影视站点 35")
                && report.summary().contains("音乐源 新增 4"));

        String sourcesPage = read(
                "app/src/main/java/com/taotao/wanxiang/ui/SourcesPage.java");
        String videoPage = read(
                "app/src/main/java/com/taotao/wanxiang/video/VideoSourcesActivity.java");
        String musicPage = read(
                "app/src/main/java/com/taotao/wanxiang/music/MusicSourcesActivity.java");
        String repository = read(
                "app/src/main/java/com/taotao/wanxiang/video/VideoRepository.java");
        check("book entry wired", sourcesPage.contains("AggregateImportUi.tryHandle"));
        check("video entry wired file paste url",
                videoPage.contains("AggregateImportUi.tryHandle")
                        && videoPage.contains("fetchConfigText"));
        check("music entry wired", musicPage.contains("AggregateImportUi.tryHandle"));
        check("video aggregate overwrites own config",
                repository.contains("importAggregate")
                        && repository.contains("\"aggregate\".equals(config.source)")
                        && repository.contains("replaceConfigSites"));

        String gradle = read("app/build.gradle");
        String manifest = read("app/src/main/AndroidManifest.xml");
        check("versionCode 124", gradle.contains("versionCode = 124"));
        check("versionName 2.3.68", gradle.contains("versionName = \"2.3.68\""));
        check("manifest 124 2.3.68", manifest.contains("android:versionCode=\"124\"")
                && manifest.contains("android:versionName=\"2.3.68\""));

        if (failures > 0) {
            System.out.println(failures + " failures");
            System.exit(1);
        }
        System.out.println("AggregateV2368Test all ok");
    }
}
