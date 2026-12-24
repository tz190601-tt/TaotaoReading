package com.taotao.wanxiang.ui;

import com.taotao.wanxiang.music.MusicTrack;
import com.taotao.wanxiang.music.MusicSource;
import com.taotao.wanxiang.music.MusicSourceParser;
import com.taotao.wanxiang.video.ContinueTarget;
import com.taotao.wanxiang.video.EpisodeParser;
import com.taotao.wanxiang.video.WatchEntry;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class Wanxiang240Test {
    private static void check(String name, boolean result) {
        if (!result) throw new AssertionError(name);
    }

    public static void main(String[] args) {
        check("single chapter legacy", HomeLogic.bookProgress(1, 0, 0, 0, false) == 0);
        check("half final", HomeLogic.bookProgress(5, 4, 1, 4, false) == 90);
        check("bottom not reached", HomeLogic.bookProgress(5, 4, 3, 4, false) == 99);
        check("finished", HomeLogic.bookProgress(5, 4, 3, 4, true) == 100);
        check("new chapters", HomeLogic.bookProgress(6, 4, 3, 4, true) < 100);
        check("invalid book", HomeLogic.bookProgress(0, 0, 0, 0, false) == -1);

        EpisodeParser.PlayLine line = new EpisodeParser.PlayLine();
        line.name = "A";
        line.episodes.add(new EpisodeParser.Episode("第2集", "", true));
        line.episodes.add(new EpisodeParser.Episode("第3集", "", true));
        WatchEntry entry = new WatchEntry();
        entry.lineName = "B";
        entry.episodeName = "第1集";
        List<EpisodeParser.PlayLine> lines = Collections.singletonList(line);
        check("unmatched", ContinueTarget.resolve(entry, lines) == null);
        entry.episodeName = "第2集";
        entry.durationMs = 1200000;
        entry.positionMs = 600000;
        check("other line", ContinueTarget.resolve(entry, lines).episode == 0);
        entry.positionMs = 1080000;
        check("resume past watched threshold", ContinueTarget.resolve(entry, lines).resume.positionMs == 1080000);
        entry.positionMs = 1190000;
        check("no seek into next", ContinueTarget.resolve(entry, lines).resume == null);
        check("next", ContinueTarget.resolve(entry, lines).episode == 1);
        entry.episodeName = "第3集";
        check("end", ContinueTarget.resolve(entry, lines) == null);
        entry.episodeName = "";
        check("missing episode", ContinueTarget.resolve(entry, lines) == null);

        long now = 900000000L;
        check("healthy", SourceOverview.rank(0, 1, now, now) == 0);
        check("slow", SourceOverview.rank(0, 2, now, now) == 2);
        check("bad video", SourceOverview.rank(1, 2, now, now) == 3);
        check("searchable music", SourceOverview.rank(2, 2, now, now) == 0);
        check("stale", SourceOverview.rank(1, 2, 1L, now) == 1);
        MusicTrack t = new MusicTrack();
        check("local", t.availability().equals("本地"));
        t.kind = MusicTrack.KIND_ONLINE;
        t.durationMs = 30000;
        check("duration is not a declaration", t.availability().equals("待确认"));
        t.playKind = "preview";
        check("preview copy", t.copy().availability().equals("试听"));
        t.playKind = "full";
        check("full", t.availability().equals("整曲"));
        MusicSource src = new MusicSource();
        src.id = "fixture";
        src.name = "测试（试听片段）";
        src.baseUrl = "https://example.invalid";
        MusicSourceParser.SearchResult parsed = MusicSourceParser.parseSearch(
                "{\"items\":[{\"id\":\"1\",\"title\":\"Test\"}]}", src);
        check("source preview", parsed.tracks.get(0).availability().equals("试听"));

        List<HomeLogic.Item> pool = new ArrayList<>();
        for (int i = 0; i < 130; i++) {
            HomeLogic.Item item = new HomeLogic.Item();
            item.time = i;
            item.title = i == 0 ? "TAO" : "Tao " + i;
            item.key = "book:" + i;
            pool.add(item);
        }
        List<HomeLogic.Item> hits = HomeLogic.filterSearch(pool, "tao", -1);
        check("bounded", hits.size() == 100);
        check("exact before prefix", hits.get(0).time == 0 && hits.get(1).time == 129);
        check("exclude featured", HomeLogic.recentExcluding(pool, Arrays.asList(pool.get(0)), 1)
                .get(0).time == 1);
        check("custom order", HomeLogic.visibleSections("today,continue,reading,shows,recent,favorites",
                "reading,shows,favorites").equals(Arrays.asList("today", "continue", "recent")));
    }
}
