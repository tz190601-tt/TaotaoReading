package com.taotao.wanxiang.video;

import java.util.ArrayList;
import java.util.List;

public class EpisodeMatcherTest {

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

    private static List<EpisodeParser.Episode> eps(String... names) {
        List<EpisodeParser.Episode> out = new ArrayList<>();
        for (String n : names) {
            out.add(new EpisodeParser.Episode(n, "https://cdn.example.com/x.m3u8", true));
        }
        return out;
    }

    public static void main(String[] args) {
        check("exact", EpisodeMatcher.match("第2集", 3,
                eps("第1集", "第2集", "第3集")) == 1);
        check("missing no fallback", EpisodeMatcher.match("第2集", 3,
                eps("第1集", "第3集", "第4集")) == -1);
        check("reversed order", EpisodeMatcher.match("第2集", 3,
                eps("第3集", "第2集", "第1集")) == 1);
        check("2 vs 12", EpisodeMatcher.match("第2集", 12,
                eps("第12集", "第1集")) == -1);
        check("12 found", EpisodeMatcher.match("第12集", 12,
                eps("第2集", "第12集")) == 1);
        check("upper lower differ", EpisodeMatcher.match("第2集上", 4,
                eps("第2集下", "第2集上")) == 1);
        check("upper not plain", EpisodeMatcher.match("第2集上", 4,
                eps("第2集")) == -1);
        check("plain not upper", EpisodeMatcher.match("第2集", 4,
                eps("第2集上", "第2集下")) == -1);
        check("zero pad", EpisodeMatcher.match("第2集", 3,
                eps("01", "02", "03")) == 1);
        check("ep prefix", EpisodeMatcher.match("EP02", 3,
                eps("第1集", "第2集")) == 1);
        check("episode word", EpisodeMatcher.match("Episode 2", 3,
                eps("第1集", "第2集")) == 1);
        check("chinese numeral", EpisodeMatcher.match("第十二集", 12,
                eps("第2集", "第12集")) == 1);
        check("chinese vs arabic", EpisodeMatcher.match("第2集", 12,
                eps("第一集", "第二集")) == 1);
        check("full width digits", EpisodeMatcher.match("第２集", 3,
                eps("第1集", "第2集")) == 1);
        check("season differs", EpisodeMatcher.match("第2季第3集", 3,
                eps("第1季第3集")) == -1);
        check("season same", EpisodeMatcher.match("第2季第3集", 3,
                eps("第1季第3集", "第2季第3集")) == 1);
        check("special exact only", EpisodeMatcher.match("特别篇", 3,
                eps("第1集", "特别篇")) == 1);
        check("special no number match", EpisodeMatcher.match("特别篇", 3,
                eps("第1集", "第2集")) == -1);
        check("ambiguous number", EpisodeMatcher.match("EP2", 3,
                eps("第2集", "02")) == -1);
        check("exact duplicate first", EpisodeMatcher.match("第2集", 3,
                eps("第2集", "第2集")) == 0);
        check("movie single", EpisodeMatcher.match("HD", 1,
                eps("播放")) == 0);
        check("movie not series", EpisodeMatcher.match("HD", 1,
                eps("第1集", "第2集")) == -1);
        check("series not movie", EpisodeMatcher.match("第2集", 3,
                eps("播放")) == -1);
        check("empty candidates", EpisodeMatcher.match("第1集", 1,
                new ArrayList<>()) == -1);
        check("null candidates", EpisodeMatcher.match("第1集", 1, null) == -1);
        check("dub differs", EpisodeMatcher.match("第2集（国语）", 3,
                eps("第2集（粤语）")) == -1);
        check("same identity variants", EpisodeMatcher.sameIdentity("第02集", "EP2"));
        check("same identity season", !EpisodeMatcher.sameIdentity("第1季第2集", "第2季第2集"));
        check("same identity exact", EpisodeMatcher.sameIdentity(" 预告片 ", "预告片"));
        check("normalize spaces", EpisodeMatcher.normalize(" 第 2 集 ").equals("第 2 集"));

        System.out.println("EpisodeMatcherTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
