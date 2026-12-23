package com.taotao.wanxiang.data;

import com.taotao.wanxiang.music.LyricOffset;
import com.taotao.wanxiang.reader.PositionAnchor;
import com.taotao.wanxiang.video.EpisodeSearch;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

public final class FeaturesV2357Test {

    private static int failures = 0;

    private FeaturesV2357Test() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static String read(String path) {
        String[] prefixes = {"", "app/", "../", "../../"};
        for (String prefix : prefixes) {
            File f = new File(prefix + path);
            if (f.isFile()) {
                try {
                    return new String(Files.readAllBytes(f.toPath()),
                            StandardCharsets.UTF_8);
                } catch (Exception ignored) {
                }
            }
        }
        return "";
    }

    public static void main(String[] args) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            sb.append("第").append(i).append("段文字内容填充章节正文。");
        }
        String text = sb.toString();
        int anchorPos = text.indexOf("第80段");
        String anchor = PositionAnchor.extract(text, anchorPos);
        check("fraction mid", Math.abs(PositionAnchor.fractionOf(
                text, text.length() / 2) - 0.5) < 0.01);
        check("fraction null", PositionAnchor.fractionOf(null, 5) == 0);
        check("fraction clamp", PositionAnchor.fractionOf(text, 999999) == 1);
        check("resolveWithFraction anchor hit",
                PositionAnchor.resolveWithFraction(text, anchor, 0.8)
                        == anchorPos);
        int fallback = PositionAnchor.resolveWithFraction(text,
                "新源里不存在的锚点文字内容啊啊啊", 0.5);
        check("resolveWithFraction fallback not chapter start",
                fallback > text.length() / 3
                        && fallback < text.length() * 2 / 3);
        check("resolveWithFraction nan fraction",
                PositionAnchor.resolveWithFraction(text, "", Double.NaN) == 0);
        String repeated = "重复句出现在这里凑够锚点长度。中间填充文字。"
                + "重复句出现在这里凑够锚点长度。";
        int second = repeated.lastIndexOf("重复句");
        String repeatedAnchor = PositionAnchor.extract(repeated, second);
        check("resolveWithFraction nearest duplicate",
                PositionAnchor.resolveWithFraction(repeated, repeatedAnchor,
                        0.95) == second);
        check("resolveWithFraction empty text",
                PositionAnchor.resolveWithFraction("", anchor, 0.5) == 0);

        TxtMeta.Result a = TxtMeta.parse("《活着》余华.txt", "");
        check("txt bracket name", "活着".equals(a.name));
        check("txt bracket author", "余华".equals(a.author));
        TxtMeta.Result b = TxtMeta.parse("活着 - 余华.txt", "");
        check("txt dash", "活着".equals(b.name) && "余华".equals(b.author));
        TxtMeta.Result c = TxtMeta.parse("【余华】活着（完本）.txt", "");
        check("txt author bracket", "活着".equals(c.name)
                && "余华".equals(c.author));
        TxtMeta.Result d = TxtMeta.parse("活着（作者：余华）.txt", "");
        check("txt author tag", "活着".equals(d.name)
                && "余华".equals(d.author));
        TxtMeta.Result e = TxtMeta.parse("某书.txt",
                "书名：平凡的世界\n作者：路遥\n简介：陕北农村的故事。\n"
                        + "主人公少平的奋斗。\n\n第一章 开始\n正文");
        check("txt head name", "平凡的世界".equals(e.name));
        check("txt head author", "路遥".equals(e.author));
        check("txt head intro", e.intro.contains("陕北农村")
                && e.intro.contains("少平") && !e.intro.contains("正文"));
        TxtMeta.Result f = TxtMeta.parse("无名.txt",
                "第一章 开始\n作者：不应解析\n正文内容");
        check("txt head stops at chapter", f.author.isEmpty());
        TxtMeta.Result g = TxtMeta.parse("", "");
        check("txt empty fallback", "未命名书籍".equals(g.name));
        TxtMeta.Result h = TxtMeta.parse("活着【精校版】.txt", "");
        check("txt tag stripped", "活着".equals(h.name)
                && h.author.isEmpty());

        List<String> names = new ArrayList<>();
        for (int i = 1; i <= 130; i++) {
            names.add("第" + i + "集");
        }
        check("episode empty query all",
                EpisodeSearch.filter(names, "").size() == 130);
        List<Integer> exact = EpisodeSearch.filter(names, "12");
        check("episode exact number only",
                exact.size() == 1 && exact.get(0) == 11);
        check("episode exact 120",
                EpisodeSearch.filter(names, "120").get(0) == 119);
        check("episode no match", EpisodeSearch.filter(names, "999").isEmpty());
        List<String> named = new ArrayList<>();
        named.add("第1集 开端");
        named.add("第2集 决战前夜");
        named.add("番外 幕后");
        check("episode text filter",
                EpisodeSearch.filter(named, "决战").get(0) == 1);
        check("episode number parse",
                EpisodeSearch.episodeNumber("第12集") == 12
                        && EpisodeSearch.episodeNumber("番外") == -1
                        && EpisodeSearch.episodeNumber(null) == -1);
        check("episode null names", EpisodeSearch.filter(null, "1").isEmpty());

        check("lyric clamp high", LyricOffset.clampMs(99999) == 10000);
        check("lyric clamp low", LyricOffset.clampMs(-99999) == -10000);
        check("lyric step snap", LyricOffset.clampMs(730) == 500
                || LyricOffset.clampMs(730) == 1000);
        check("lyric slider roundtrip",
                LyricOffset.sliderToMs(LyricOffset.msToSlider(2500)) == 2500
                        && LyricOffset.sliderToMs(
                                LyricOffset.msToSlider(-3000)) == -3000
                        && LyricOffset.msToSlider(0)
                                == LyricOffset.SLIDER_MAX / 2);
        check("lyric label", "无".equals(LyricOffset.label(0))
                && LyricOffset.label(1500).contains("+1.5")
                && LyricOffset.label(-2000).contains("-2.0"));
        check("lyric seek target", LyricOffset.seekTargetMs(10000, 2000) == 8000
                && LyricOffset.seekTargetMs(1000, 5000) == 0);

        String reader = read("src/main/java/com/taotao/wanxiang/reader/"
                + "ReaderActivity.java");
        check("reader switch fraction wired",
                reader.contains("pendingResumeFraction")
                        && reader.contains("resolveWithFraction")
                        && reader.contains("target.book, switchAnchor"));
        String helper = read("src/main/java/com/taotao/wanxiang/source/"
                + "SourceSwitchHelper.java");
        check("switch anchor persisted",
                helper.contains("updated.lastReadAnchor = anchor"));
        String txt = read("src/main/java/com/taotao/wanxiang/data/"
                + "TxtImporter.java");
        check("txt meta wired", txt.contains("TxtMeta.parse")
                && txt.contains("book.intro = meta.intro"));
        String grid = read("src/main/java/com/taotao/wanxiang/video/"
                + "EpisodeGridView.java");
        check("episode search wired", grid.contains("EpisodeSearch.filter")
                && grid.contains("搜索选集")
                && grid.contains("filtered.get(position)"));
        String dao = read("src/main/java/com/taotao/wanxiang/music/"
                + "MusicDao.java");
        check("play count increment", dao.contains(
                "play_count=COALESCE(play_count,0)+1")
                && dao.contains("listMostPlayed")
                && dao.contains("setLyricOffset"));
        int tvStart = dao.indexOf("private static ContentValues trackValues");
        int tvEnd = dao.indexOf("private static MusicTrack readTrack");
        String trackValues = tvStart >= 0 && tvEnd > tvStart
                ? dao.substring(tvStart, tvEnd) : "";
        check("trackValues keeps stats", !trackValues.isEmpty()
                && !trackValues.contains("play_count")
                && !trackValues.contains("lyric_offset_ms"));
        String page = read("src/main/java/com/taotao/wanxiang/music/"
                + "MusicPage.java");
        check("most played ui", page.contains("最常听")
                && page.contains("listMostPlayed(50)")
                && page.contains("clearPlayCounts"));
        String player = read("src/main/java/com/taotao/wanxiang/music/"
                + "MusicPlayerActivity.java");
        check("lyric offset ui", player.contains("歌词偏移")
                && player.contains("positionMs + current.lyricOffsetMs")
                && player.contains("LyricOffset.seekTargetMs"));
        String db = read("src/main/java/com/taotao/wanxiang/data/"
                + "DbHelper.java");
        check("db v15", db.contains("DB_VERSION = 15")
                && db.contains("oldVersion < 13"));
        int createStart = db.indexOf("private static void createMusicTables");
        int createEnd = db.indexOf("PREF_KEY_CORRUPT_NOTICE");
        String createBody = createStart >= 0 && createEnd > createStart
                ? db.substring(createStart, createEnd) : "";
        check("play_count index not in createMusicTables",
                !createBody.isEmpty()
                        && !createBody.contains("idx_music_tracks_play_count"));
        int addCol = db.indexOf("\"column:music_tracks.play_count\"");
        int upgradeIndex = db.indexOf("\"index:idx_music_tracks_play_count\"");
        check("play_count index after addColumn",
                addCol >= 0 && upgradeIndex > addCol);
        String gradle = read("app/build.gradle");
        check("versionCode 122", gradle.contains("versionCode = 122"));
        check("versionName 2.3.66",
                gradle.contains("versionName = \"2.3.66\""));
        String manifest = read("src/main/AndroidManifest.xml");
        check("manifest 122 2.3.66",
                manifest.contains("android:versionCode=\"122\"")
                        && manifest.contains("android:versionName=\"2.3.66\""));

        System.out.println("FeaturesV2357Test failures=" + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }
}
