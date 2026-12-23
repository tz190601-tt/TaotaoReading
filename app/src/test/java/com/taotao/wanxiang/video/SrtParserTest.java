package com.taotao.wanxiang.video;

import java.util.List;

public class SrtParserTest {

    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    public static void main(String[] args) {
        String basic = "1\n00:00:01,000 --> 00:00:03,500\n你好\n\n"
                + "2\n00:00:04,000 --> 00:00:06,000\n世界\n第二行\n";
        List<SrtParser.Cue> cues = SrtParser.parse(basic);
        check("basic cues", cues.size() == 2
                && cues.get(0).startMs == 1000 && cues.get(0).endMs == 3500
                && cues.get(0).text.equals("你好"));
        check("multiline cue", cues.get(1).text.equals("世界\n第二行"));
        check("cue at hit", SrtParser.cueTextAt(cues, 2000, 0).equals("你好"));
        check("cue at gap", SrtParser.cueTextAt(cues, 3700, 0).isEmpty());
        check("cue at end exclusive", SrtParser.cueTextAt(cues, 3500, 0).isEmpty());
        check("cue offset shifts", SrtParser.cueTextAt(cues, 500, 500).equals("你好")
                && SrtParser.cueTextAt(cues, 2000, -1500).isEmpty());
        check("cue before first", SrtParser.cueTextAt(cues, 0, 0).isEmpty()
                && SrtParser.cueTextAt(cues, 100, -500).isEmpty());

        String messy = "\uFEFF00:01.5 --> 00:03.25\r\n<i>斜体</i>文本\r\n\r\n"
                + "坏块没有时间\r\n随便一行\r\n\r\n"
                + "7\r\n01:02:03,456 --> 01:02:05,000\r\n{\\an8}顶部字幕\r\n";
        List<SrtParser.Cue> messyCues = SrtParser.parse(messy);
        check("bom crlf no index dot fraction", messyCues.size() == 2
                && messyCues.get(0).startMs == 1500 && messyCues.get(0).endMs == 3250);
        check("tags stripped", messyCues.get(0).text.equals("斜体文本")
                && messyCues.get(1).text.equals("顶部字幕"));
        check("hours parsed", messyCues.get(1).startMs == 3723456L);

        String unsorted = "1\n00:00:10,000 --> 00:00:12,000\n后\n\n"
                + "2\n00:00:02,000 --> 00:00:04,000\n先\n";
        List<SrtParser.Cue> sorted = SrtParser.parse(unsorted);
        check("unsorted sorted", sorted.size() == 2
                && sorted.get(0).text.equals("先")
                && SrtParser.cueTextAt(sorted, 11000, 0).equals("后"));

        String badEnd = "1\n00:00:05,000 --> 00:00:05,000\n同刻\n\n"
                + "2\n00:00:08,000 --> 00:00:07,000\n倒置\n";
        List<SrtParser.Cue> fixed = SrtParser.parse(badEnd);
        check("bad end fixed", fixed.size() == 2
                && fixed.get(0).endMs == 7000 && fixed.get(1).endMs == 10000);

        check("empty safe", SrtParser.parse("").isEmpty()
                && SrtParser.parse(null).isEmpty()
                && SrtParser.parse("没有字幕\n只有文字").isEmpty()
                && SrtParser.cueTextAt(null, 1000, 0).isEmpty());
        check("time without body dropped",
                SrtParser.parse("1\n00:00:01,000 --> 00:00:02,000\n\n").isEmpty());
        check("overlap earlier cue found", SrtParser.cueTextAt(
                SrtParser.parse("1\n00:00:01,000 --> 00:00:10,000\n长\n\n"
                        + "2\n00:00:02,000 --> 00:00:03,000\n短\n"),
                5000, 0).equals("长"));

        System.out.println("SrtParserTest passed=" + passed + " failed=" + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }
}
