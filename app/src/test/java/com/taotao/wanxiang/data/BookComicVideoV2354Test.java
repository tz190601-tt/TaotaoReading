package com.taotao.wanxiang.data;

import com.taotao.wanxiang.reader.ComicPageMode;
import com.taotao.wanxiang.source.SourceStats;
import com.taotao.wanxiang.video.FavoriteGroups;
import com.taotao.wanxiang.video.VideoPlaybackLogic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public final class BookComicVideoV2354Test {

    private static int failures = 0;

    private BookComicVideoV2354Test() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    public static void main(String[] args) {
        DownloadQueue<String> queue = new DownloadQueue<String>();
        check("队列入队", queue.enqueue(1, "a") == DownloadQueue.Enqueue.QUEUED);
        check("队列去重", queue.enqueue(1, "a2") == DownloadQueue.Enqueue.DUPLICATE);
        queue.enqueue(2, "b");
        queue.enqueue(3, "c");
        check("队列位置", queue.positionOf(3) == 3 && queue.positionOf(9) == -1);
        check("队列移除中间", queue.remove(2) && queue.positionOf(3) == 2);
        check("队列 FIFO", "a".equals(queue.poll()) && "c".equals(queue.poll())
                && queue.poll() == null);
        DownloadQueue<Integer> full = new DownloadQueue<Integer>();
        for (int i = 0; i < DownloadQueue.MAX_QUEUED; i++) {
            full.enqueue(i, i);
        }
        check("队列封顶", full.enqueue(999, 999) == DownloadQueue.Enqueue.FULL);

        long today = ReadingStats.epochDayFromCivil(2026, 12, 23);
        long monday = ReadingStats.mondayOf(today);
        List<ReadingStats.Segment> segments = Arrays.asList(
                new ReadingStats.Segment("id:1", "甲", 0, monday, 3600),
                new ReadingStats.Segment("id:1", "甲", 0, monday + 1, 1800),
                new ReadingStats.Segment("id:2", "乙", 1, monday - 7, 2700),
                new ReadingStats.Segment("id:2", "乙", 2, monday, 9999));
        check("本周秒数不含听书", ReadingStats.weekSeconds(segments, today) == 5400);
        check("上周秒数", ReadingStats.lastWeekSeconds(segments, today) == 2700);
        check("周环比", ReadingStats.weekDeltaPercent(5400, 2700) == 100
                && ReadingStats.weekDeltaPercent(0, 0) == 0
                && ReadingStats.weekDeltaPercent(60, 0) == Integer.MAX_VALUE);
        check("本周阅读天数", ReadingStats.activeDaysInWeek(segments, today) == 2);
        check("日均窗口", ReadingStats.dailyAverageSeconds(segments, today, 14) > 0
                && ReadingStats.dailyAverageSeconds(null, today, 14) == 0);
        check("预计还需", ReadingStats.etaSeconds(3600, 10, 30) == 7200);
        check("预计数据不足", ReadingStats.etaSeconds(300, 10, 30) == -1
                && ReadingStats.etaSeconds(3600, 30, 30) == -1
                && ReadingStats.etaSeconds(3600, 0, 30) == -1);
        check("预计天数", ReadingStats.etaDays(7200, 3600) == 2
                && ReadingStats.etaDays(7200, 30) == -1);

        check("漫画模式循环大屏", ComicPageMode.next(0, true) == 1
                && ComicPageMode.next(1, true) == 2
                && ComicPageMode.next(2, true) == 0);
        check("漫画模式小屏无双页", ComicPageMode.next(1, false) == 0
                && ComicPageMode.sanitize(2, false) == 1
                && ComicPageMode.sanitize(9, true) == 0);
        check("双页对齐与步长", ComicPageMode.pairStart(5) == 4
                && ComicPageMode.step(2) == 2 && ComicPageMode.step(1) == 1);
        check("双页指示", "5-6 / 10".equals(ComicPageMode.indicator(2, 4, 10))
                && "10 / 10".equals(ComicPageMode.indicator(2, 9, 10))
                && "".equals(ComicPageMode.indicator(2, 0, 0)));

        Map<String, String> groups = FavoriteGroups.parse(
                "siteA\tv1\t电影\nsiteA\tv2\t剧集\n坏行\nsiteB\tv3\t全部");
        check("收藏分组解析", groups.size() == 2
                && "电影".equals(FavoriteGroups.groupOf(groups, "siteA", "v1")));
        String encoded = FavoriteGroups.encode(groups);
        check("收藏分组往返", FavoriteGroups.parse(encoded).size() == 2);
        check("收藏分组名清洗", FavoriteGroups.cleanName(" 全部 ").isEmpty()
                && FavoriteGroups.cleanName("a\tb").equals("a b")
                && FavoriteGroups.cleanName("123456789012345").length() == 12);
        check("收藏分组匹配", FavoriteGroups.matches("全部", "")
                && FavoriteGroups.matches("未分组", "")
                && !FavoriteGroups.matches("电影", "")
                && FavoriteGroups.matches("电影", "电影"));
        check("收藏分组列表", FavoriteGroups.groupNames(groups).size() == 2);

        check("倍速索引清洗", VideoPlaybackLogic.sanitizeSpeedIndex(5, 7) == 5
                && VideoPlaybackLogic.sanitizeSpeedIndex(99, 7) == 2
                && VideoPlaybackLogic.sanitizeSpeedIndex(-1, 7) == 2);
        check("清晰度循环", VideoPlaybackLogic.nextQualityHeight(0) == 1080
                && VideoPlaybackLogic.nextQualityHeight(360) == 0
                && VideoPlaybackLogic.sanitizeQualityHeight(999) == 0
                && "自动".equals(VideoPlaybackLogic.qualityLabel(0)));

        List<SourceStats.Record> records = new ArrayList<SourceStats.Record>();
        SourceStats.Record good = new SourceStats.Record();
        for (int i = 0; i < 9; i++) {
            good.record(SourceStats.Ring.CONTENT, true, null, 1000 + i);
        }
        good.record(SourceStats.Ring.CONTENT, false, SourceStats.FailKind.NETWORK, 2000);
        records.add(good);
        check("书源聚合成功率", SourceStats.aggregatePercent(records,
                SourceStats.Ring.CONTENT) == 90);
        check("书源聚合样本不足", SourceStats.aggregatePercent(records,
                SourceStats.Ring.TOC) == -1);
        SourceStats.Record bad = new SourceStats.Record();
        for (int i = 0; i < 3; i++) {
            bad.record(SourceStats.Ring.CONTENT, false, SourceStats.FailKind.EMPTY,
                    System.currentTimeMillis());
        }
        records.add(bad);
        check("连续失败源计数", SourceStats.unhealthyCount(records) == 1);

        if (failures > 0) {
            throw new AssertionError(failures + " checks failed");
        }
        System.out.println("BookComicVideoV2354Test all ok");
    }
}
