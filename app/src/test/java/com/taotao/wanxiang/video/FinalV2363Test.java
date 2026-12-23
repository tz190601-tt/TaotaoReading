package com.taotao.wanxiang.video;

import com.taotao.wanxiang.glass.TabLabelSizing;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

public final class FinalV2363Test {

    private static int failures = 0;

    private FinalV2363Test() {}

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
        Map<String, Long> offsets = new LinkedHashMap<>();
        offsets.put(VideoPlaybackLogic.showKey("siteA", "1"), 1500L);
        offsets.put(VideoPlaybackLogic.showKey("siteA", "2"), 0L);
        offsets.put(VideoPlaybackLogic.showKey("siteB", "1"), -999999L);
        String encoded = VideoPlaybackLogic.encodeSubtitleOffsets(offsets);
        Map<String, Long> decoded =
                VideoPlaybackLogic.decodeSubtitleOffsets(encoded);
        check("字幕偏移按剧往返", decoded.size() == 3
                && VideoPlaybackLogic.subtitleOffsetFor(
                        decoded, "siteA", "1", 500) == 1500L);
        check("字幕偏移显式零不回退旧全局",
                VideoPlaybackLogic.subtitleOffsetFor(
                        decoded, "siteA", "2", 500) == 0L);
        check("字幕偏移同站不同剧隔离",
                VideoPlaybackLogic.subtitleOffsetFor(
                        decoded, "siteA", "3", 500) == 500L);
        check("字幕偏移异站同剧隔离且封顶",
                VideoPlaybackLogic.subtitleOffsetFor(
                        decoded, "siteB", "1", 500)
                        == -VideoPlaybackLogic.MAX_SUBTITLE_OFFSET_MS);
        check("字幕偏移畸形行跳过",
                VideoPlaybackLogic.decodeSubtitleOffsets(
                        "bad\n@@@,x\n,100").isEmpty());
        Map<String, Long> many = new LinkedHashMap<>();
        for (int i = 0; i < 250; i++) {
            many.put(VideoPlaybackLogic.showKey("s", String.valueOf(i)), 100L);
        }
        check("字幕偏移封顶200且保留最近",
                VideoPlaybackLogic.decodeSubtitleOffsets(
                        VideoPlaybackLogic.encodeSubtitleOffsets(many)).size()
                        == 200
                        && VideoPlaybackLogic.subtitleOffsetFor(
                                VideoPlaybackLogic.decodeSubtitleOffsets(
                                        VideoPlaybackLogic
                                                .encodeSubtitleOffsets(many)),
                                "s", "249", 0) == 100L);

        check("拖进片尾豁免",
                VideoPlaybackLogic.outroDoneAfterUserSeek(
                        950000, 1000000, 60000, false));
        check("拖到片尾阈值豁免",
                VideoPlaybackLogic.outroDoneAfterUserSeek(
                        940000, 1000000, 60000, false));
        check("小步拖进片尾也豁免",
                VideoPlaybackLogic.outroDoneAfterUserSeek(
                        941000, 1000000, 60000, false)
                        && VideoPlaybackLogic.autoOutroTarget(
                                939000, 941000, 1000000, 90000, 60000,
                                true) == -1L);
        check("拖回片尾前重新布防",
                !VideoPlaybackLogic.outroDoneAfterUserSeek(
                        900000, 1000000, 60000, true));
        check("无片尾记忆不改状态",
                VideoPlaybackLogic.outroDoneAfterUserSeek(
                        950000, 1000000, 0, true)
                        && !VideoPlaybackLogic.outroDoneAfterUserSeek(
                                950000, 1000000, 0, false));
        check("时长未知不改状态",
                VideoPlaybackLogic.outroDoneAfterUserSeek(
                        950000, 0, 60000, true));

        check("底栏标签正常字体不变",
                TabLabelSizing.labelSizeSp(1f) == 12f
                        && TabLabelSizing.effectiveSizeDp(1f) == 12f);
        check("底栏标签大字体封顶",
                Math.abs(TabLabelSizing.effectiveSizeDp(1.3f) - 14f) < 0.01f
                        && Math.abs(TabLabelSizing.effectiveSizeDp(2f)
                                - 14f) < 0.01f);
        check("底栏标签小字体不变",
                TabLabelSizing.labelSizeSp(0.85f) == 12f);
        check("底栏标签畸形字体兜底",
                TabLabelSizing.labelSizeSp(0f) == 12f
                        && TabLabelSizing.labelSizeSp(Float.NaN) == 12f);

        String player = read(
                "src/main/java/com/taotao/wanxiang/video/VideoPlayerActivity.java");
        check("播放器字幕偏移按剧接线",
                player.contains("PREF_SUBTITLE_OFFSETS")
                        && player.contains("subtitleOffsetFor(")
                        && player.contains("encodeSubtitleOffsets"));
        check("播放器手动拖动统一豁免接线",
                player.contains("private void seekByUser(long targetMs)")
                        && player.contains("outroDoneAfterUserSeek(")
                        && player.split("seekByUser\\(").length - 1 >= 5);
        String tab = read(
                "src/main/java/com/taotao/wanxiang/glass/GlassTabBar.java");
        check("底栏大字体接线",
                tab.contains("TabLabelSizing.labelSizeSp(")
                        && tab.contains("setEllipsize")
                        && tab.contains("setIncludeFontPadding(false)"));

        String gradle = read("app/build.gradle");
        check("versionCode 124", gradle.contains("versionCode = 124"));
        check("versionName 2.3.68",
                gradle.contains("versionName = \"2.3.68\""));
        String manifest = read("src/main/AndroidManifest.xml");
        check("manifest 124 2.3.68",
                manifest.contains("android:versionCode=\"124\"")
                        && manifest.contains(
                                "android:versionName=\"2.3.68\""));
        String readme = read("../README.md");
        check("readme version",
                readme.contains("`2.3.68`（versionCode 124）"));
        check("readme recent three", readme.contains("- v2.3.68：")
                && readme.contains("- v2.3.67：")
                && readme.contains("- v2.3.66：")
                && !readme.contains("- v2.3.65："));
        String changelog = read("../CHANGELOG.md");
        check("changelog head",
                changelog.contains("## v2.3.67（versionCode 123）"));

        System.out.println("FinalV2363Test failures=" + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }
}
