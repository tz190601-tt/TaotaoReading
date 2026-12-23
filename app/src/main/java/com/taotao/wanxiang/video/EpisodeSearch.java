package com.taotao.wanxiang.video;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.taotao.wanxiang.util.SearchText;

public final class EpisodeSearch {

    public static final int SHOW_THRESHOLD = 24;

    private static final Pattern EPISODE_NUMBER = Pattern.compile(
            "第\\s*(\\d{1,6})\\s*[集话期回]");
    private static final Pattern FIRST_NUMBER = Pattern.compile("(\\d{1,6})");
    private static final Pattern EPISODE_CHINESE = Pattern.compile(
            "第\\s*([零一二三四五六七八九十百千万两廿]+)\\s*[集话期回]");

    private EpisodeSearch() {
    }

    public static List<Integer> filter(List<String> names, String query) {
        List<Integer> out = new ArrayList<>();
        if (names == null) {
            return out;
        }
        String q = SearchText.normalize(query);
        if (q.isEmpty()) {
            for (int i = 0; i < names.size(); i++) {
                out.add(i);
            }
            return out;
        }
        int wantedNumber = q.matches("\\d{1,6}")
                ? Integer.parseInt(q) : chineseNumber(q);
        if (wantedNumber > 0) {
            int wanted = wantedNumber;
            List<Integer> exact = new ArrayList<>();
            for (int i = 0; i < names.size(); i++) {
                if (episodeNumber(names.get(i)) == wanted) {
                    exact.add(i);
                }
            }
            if (!exact.isEmpty()) {
                return exact;
            }
        }
        String needle = q;
        for (int i = 0; i < names.size(); i++) {
            String name = SearchText.normalize(names.get(i));
            if (name.contains(needle)) {
                out.add(i);
            }
        }
        return out;
    }

    public static int episodeNumber(String name) {
        if (name == null) {
            return -1;
        }
        String normalized = SearchText.normalize(name);
        Matcher episode = EPISODE_NUMBER.matcher(normalized);
        if (episode.find()) {
            return parse(episode.group(1));
        }
        Matcher chinese = EPISODE_CHINESE.matcher(normalized);
        if (chinese.find()) {
            int value = chineseNumber(chinese.group(1));
            if (value > 0) {
                return value;
            }
        }
        Matcher first = FIRST_NUMBER.matcher(normalized);
        if (first.find()) {
            return parse(first.group(1));
        }
        return -1;
    }

    public static int chineseNumber(String text) {
        if (text == null) {
            return -1;
        }
        String t = text.trim();
        if (t.isEmpty() || t.length() > 8) {
            return -1;
        }
        long section = 0;
        long number = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            int digit = "零一二三四五六七八九".indexOf(c);
            if (c == '两') digit = 2;
            if (digit >= 0) {
                number = digit;
                continue;
            }
            long unit;
            if (c == '十') unit = 10;
            else if (c == '廿') unit = 20;
            else if (c == '百') unit = 100;
            else if (c == '千') unit = 1000;
            else if (c == '万') unit = 10000;
            else return -1;
            if (unit == 10000) {
                section = (section + number) * unit;
                number = 0;
            } else {
                if (number == 0) number = 1;
                if (c == '廿') {
                    section += unit;
                    number = 0;
                } else {
                    section += number * unit;
                    number = 0;
                }
            }
        }
        long value = section + number;
        return value > 0 && value <= 999999 ? (int) value : -1;
    }

    private static int parse(String digits) {
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
