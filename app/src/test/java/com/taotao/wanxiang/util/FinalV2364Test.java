package com.taotao.wanxiang.util;

import com.taotao.wanxiang.music.MusicLogic;
import com.taotao.wanxiang.ui.HomeLogic;
import com.taotao.wanxiang.video.EpisodeSearch;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

public final class FinalV2364Test {

    private static int failures = 0;

    private FinalV2364Test() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static String read(String path) throws Exception {
        String[] prefixes = {"", "app/", "../", "../../"};
        for (String prefix : prefixes) {
            File f = new File(prefix + path);
            if (f.isFile()) {
                return new String(Files.readAllBytes(f.toPath()),
                        StandardCharsets.UTF_8);
            }
        }
        throw new IllegalStateException("missing " + path);
    }

    public static void main(String[] args) throws Exception {
        check("全角字母数字归一",
                SearchText.normalize("ＡＢＣ　１２３").equals("abc 123"));
        check("全角标点与多空格归一",
                SearchText.normalize("  Hello，　 World  ")
                        .equals("hello, world"));
        check("归一空值兜底", SearchText.normalize(null).isEmpty()
                && SearchText.normalize("　").isEmpty());

        HomeLogic.Item item = new HomeLogic.Item();
        item.title = "ABC 123";
        item.subtitle = "作者";
        check("首页全角搜索命中",
                HomeLogic.searchRank(item, "ａｂｃ　１２３") == 0);
        check("音乐全角搜索命中",
                MusicLogic.searchRank("ＡＢＣ", "歌手", "", "abc") == 0
                        && MusicLogic.normalize("１２３").equals("123"));
        check("净化规则全角搜索命中",
                RuleDisplay.matches("ＡＢＣ规则", "", "", "", "abc"));

        List<String> names = Arrays.asList(
                "第1集", "第十二集", "第廿一话", "第一百零八回", "第１３集");
        check("选集阿拉伯数字找中文集号",
                EpisodeSearch.filter(names, "12").equals(Arrays.asList(1)));
        check("选集全角数字找中文集号",
                EpisodeSearch.filter(names, "２１").equals(Arrays.asList(2)));
        check("选集中文数字找中文集号",
                EpisodeSearch.filter(names, "一百零八")
                        .equals(Arrays.asList(3)));
        check("选集全角集名解析",
                EpisodeSearch.episodeNumber("第１３集") == 13
                        && EpisodeSearch.filter(names, "13")
                                .equals(Arrays.asList(4)));
        check("中文数字解析边界",
                EpisodeSearch.chineseNumber("十") == 10
                        && EpisodeSearch.chineseNumber("两百") == 200
                        && EpisodeSearch.chineseNumber("一万零一") == 10001
                        && EpisodeSearch.chineseNumber("零") == -1
                        && EpisodeSearch.chineseNumber("abc") == -1
                        && EpisodeSearch.chineseNumber(null) == -1);

        String emoji = "1234567890123456789\uD83D\uDE00tail";
        String noResult = UiCopy.noResult(emoji);
        check("无结果文案截断不拆代理对",
                noResult.contains("1234567890123456789…")
                        && !noResult.contains("\uD83D"));
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 399; i++) longText.append('a');
        longText.append("\uD83D\uDE00tail");
        String biz = FriendlyError.businessText(longText.toString());
        check("业务错误截断不拆代理对",
                biz != null && biz.endsWith("…")
                        && !biz.contains("\uD83D"));

        check("音乐字节数负值兜底",
                MusicLogic.formatBytes(-5).equals("0 B")
                        && MusicLogic.formatBytes(0).equals("0 B")
                        && MusicLogic.formatBytes(512).equals("512 B"));

        String mine = read(
                "src/main/java/com/taotao/wanxiang/ui/MinePage.java");
        check("缓存大小 GB 分支接线",
                mine.contains("1073741824f")
                        && mine.contains("Locale.ROOT"));

        String gradle = read("app/build.gradle");
        check("versionCode 128", gradle.contains("versionCode = 128"));
        check("versionName 2.3.72",
                gradle.contains("versionName = \"2.3.72\""));
        String manifest = read("src/main/AndroidManifest.xml");
        check("manifest 128 2.3.72",
                manifest.contains("android:versionCode=\"128\"")
                        && manifest.contains(
                                "android:versionName=\"2.3.72\""));
        String readme = read("../README.md");
        check("readme version",
                readme.contains("`2.3.72`（versionCode 128）"));
        check("readme recent three", readme.contains("- v2.3.72：")
                && readme.contains("- v2.3.71：")
                && readme.contains("- v2.3.70：")
                && !readme.contains("- v2.3.69："));
        String changelog = read("../CHANGELOG.md");
        check("changelog head",
                changelog.contains("## v2.3.67（versionCode 123）"));

        System.out.println("FinalV2364Test failures=" + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }
}
