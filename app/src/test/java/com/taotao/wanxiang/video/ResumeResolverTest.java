package com.taotao.wanxiang.video;

import java.util.ArrayList;
import java.util.List;

public class ResumeResolverTest {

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

    private static EpisodeProgress record(String line, String ep, long pos, long dur,
                                          boolean watched, long updateTime) {
        EpisodeProgress p = new EpisodeProgress();
        p.siteKey = "site";
        p.vodId = "vod";
        p.lineName = line;
        p.episodeName = ep;
        p.positionMs = pos;
        p.durationMs = dur;
        p.watched = watched;
        p.updateTime = updateTime;
        return p;
    }

    public static void main(String[] args) {
        long min = 60000L;
        List<EpisodeProgress> records = new ArrayList<>();
        records.add(record("A线", "第8集", 25 * min, 42 * min, false, 1000));
        records.add(record("B线", "第8集", 3 * min, 42 * min, false, 2000));

        ResumeResolver.Decision fault = ResumeResolver.resolve(records, "site", "vod",
                "第8集", "B线", new ResumeResolver.Snapshot(25 * min, 42 * min));
        check("fault snapshot wins", fault.positionMs == 25 * min);

        ResumeResolver.Decision reentry = ResumeResolver.resolve(records, "site", "vod",
                "第8集", "A线", null);
        check("reentry newest wins", reentry.positionMs == 3 * min);

        List<EpisodeProgress> sameLineNewer = new ArrayList<>();
        sameLineNewer.add(record("A线", "第8集", 25 * min, 42 * min, false, 3000));
        sameLineNewer.add(record("B线", "第8集", 3 * min, 42 * min, false, 2000));
        check("same line newest", ResumeResolver.resolve(sameLineNewer, "site", "vod",
                "第8集", "A线", null).positionMs == 25 * min);

        List<EpisodeProgress> watchedOnly = new ArrayList<>();
        watchedOnly.add(record("A线", "第8集", 40 * min, 42 * min, true, 1000));
        check("watched skipped", ResumeResolver.resolve(watchedOnly, "site", "vod",
                "第8集", "A线", null).positionMs == 0);

        List<EpisodeProgress> nearEnd = new ArrayList<>();
        nearEnd.add(record("A线", "第8集", 42 * min - 20000, 42 * min, false, 1000));
        check("near end skipped", ResumeResolver.resolve(nearEnd, "site", "vod",
                "第8集", "A线", null).positionMs == 0);

        List<EpisodeProgress> otherVod = new ArrayList<>();
        EpisodeProgress alien = record("A线", "第8集", 25 * min, 42 * min, false, 1000);
        alien.vodId = "other";
        otherVod.add(alien);
        check("other vod isolated", ResumeResolver.resolve(otherVod, "site", "vod",
                "第8集", "A线", null).positionMs == 0);

        List<EpisodeProgress> otherEp = new ArrayList<>();
        otherEp.add(record("A线", "第9集", 25 * min, 42 * min, false, 1000));
        check("other episode ignored", ResumeResolver.resolve(otherEp, "site", "vod",
                "第8集", "A线", null).positionMs == 0);

        List<EpisodeProgress> variant = new ArrayList<>();
        variant.add(record("B线", "EP08", 25 * min, 42 * min, false, 1000));
        check("name variant matched", ResumeResolver.resolve(variant, "site", "vod",
                "第8集", "A线", null).positionMs == 25 * min);

        check("empty records", ResumeResolver.resolve(new ArrayList<>(), "site", "vod",
                "第8集", "A线", null).positionMs == 0);
        check("zero snapshot ignored", ResumeResolver.resolve(records, "site", "vod",
                "第8集", "A线", new ResumeResolver.Snapshot(0, 42 * min)).positionMs == 3 * min);

        ResumeResolver.Decision d = ResumeResolver.resolve(records, "site", "vod",
                "第8集", "B线", new ResumeResolver.Snapshot(25 * min, 42 * min));
        check("duration ratio ok", ResumeResolver.acceptsDuration(d, 40 * min));
        check("duration ratio too short", !ResumeResolver.acceptsDuration(d, 30 * min));
        check("duration ratio too long", !ResumeResolver.acceptsDuration(d, 60 * min));
        check("duration unknown accepted", ResumeResolver.acceptsDuration(d, 0));
        ResumeResolver.Decision near = new ResumeResolver.Decision(42 * min - 1000, 42 * min);
        check("seek near end rejected", !ResumeResolver.acceptsDuration(near, 42 * min));
        check("zero decision rejected", !ResumeResolver.acceptsDuration(
                new ResumeResolver.Decision(0, 0), 42 * min));

        System.out.println("ResumeResolverTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
