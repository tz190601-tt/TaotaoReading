package com.taotao.wanxiang.music;

import java.util.List;

public class LrcParserTest {
    private static int failed;
    private static void check(String name, boolean ok) {
        if (!ok) { failed++; System.out.println("FAIL " + name); }
    }
    public static void main(String[] args) {
        List<MusicLogic.LrcLine> word = MusicLogic.parseLrc(
                "[00:10.00]<00:10.00>你<00:10.50>好<00:11.00>呀\n"
                        + "[00:12.00]下一行\n");
        check("word lines", word.size() == 2);
        check("word text plain", "你好呀".equals(word.get(0).text));
        check("word count", word.get(0).words.size() == 3);
        check("word times", word.get(0).words.get(1).timeMs == 10500
                && word.get(0).words.get(1).endMs == 11000
                && word.get(0).words.get(2).endMs == 12000);
        check("word highlight mid", MusicLogic.lrcHighlightedChars(
                word.get(0), 12000, 10750) == 1);
        check("word highlight done", MusicLogic.lrcHighlightedChars(
                word.get(0), 12000, 12000) == 3);
        check("word highlight before", MusicLogic.lrcHighlightedChars(
                word.get(0), 12000, 9000) == 0);

        List<MusicLogic.LrcLine> mixed = MusicLogic.parseLrc(
                "[00:01.00]普通行\n"
                        + "[00:03.00]<00:03.00>逐<00:03.40>字行\n"
                        + "[00:05.00]又是普通\n");
        check("mixed size", mixed.size() == 3);
        check("mixed plain no words", mixed.get(0).words.isEmpty()
                && mixed.get(2).words.isEmpty());
        check("mixed word line", mixed.get(1).words.size() == 2
                && "逐字行".equals(mixed.get(1).text));
        check("plain highlight proportional", MusicLogic.lrcHighlightedChars(
                mixed.get(0), 3000, 2000) == 1);

        List<MusicLogic.LrcLine> offset = MusicLogic.parseLrc(
                "[offset:-500]\n[00:10.00]<00:10.00>甲<00:10.50>乙\n");
        check("offset line", offset.get(0).timeMs == 9500);
        check("offset words", offset.get(0).words.get(0).timeMs == 9500
                && offset.get(0).words.get(1).timeMs == 10000);

        List<MusicLogic.LrcLine> multi = MusicLogic.parseLrc(
                "[00:10.00][00:20.00]<00:10.00>重<00:10.50>复\n");
        check("multi stamp lines", multi.size() == 2
                && multi.get(1).timeMs == 20000);
        check("multi stamp words shifted",
                multi.get(1).words.get(0).timeMs == 20000
                        && multi.get(1).words.get(1).timeMs == 20500);

        List<MusicLogic.LrcLine> bad = MusicLogic.parseLrc(
                "[ti:标题]\n[ar:歌手]\n这行没时间\n[99:99.99]坏秒\n"
                        + "[00:0a.00]坏数字\n[00:05.00]好行<不是时间>保留\n"
                        + "[00:07.00]<00:07.00>好<坏>字\n[未闭合\n");
        check("bad tolerated", bad.size() == 2
                && "好行<不是时间>保留".equals(bad.get(0).text));
        check("bad word tag kept as text", "好<坏>字".equals(bad.get(1).text));

        check("empty file", MusicLogic.parseLrc("").isEmpty());
        check("null file", MusicLogic.parseLrc(null).isEmpty());
        check("only meta", MusicLogic.parseLrc("[ti:x]\n[offset:100]\n")
                .isEmpty());
        check("bom", MusicLogic.parseLrc("\uFEFF[00:01.00]词")
                .get(0).text.equals("词"));

        check("sidecar same dir", MusicLogic.sidecarKey(
                "com.android.externalstorage.documents", "primary:Music",
                "Song.MP3").equals(MusicLogic.sidecarKey(
                "com.android.externalstorage.documents", "primary:Music",
                "song.lrc")));
        check("sidecar diff dir", !MusicLogic.sidecarKey("p", "primary:A",
                "song.mp3").equals(MusicLogic.sidecarKey("p", "primary:B",
                "song.lrc")));
        check("sidecar diff provider", !MusicLogic.sidecarKey("p1", "d",
                "song.mp3").equals(MusicLogic.sidecarKey("p2", "d",
                "song.lrc")));
        check("is lrc", MusicLogic.isLrcName("a.LRC")
                && !MusicLogic.isLrcName("a.mp3")
                && !MusicLogic.isLrcName(null));
        System.out.println("LrcParserTest failed=" + failed);
        if (failed > 0) System.exit(1);
    }
}
