package com.taotao.wanxiang.ui;

import com.taotao.wanxiang.music.MusicLogic;
import com.taotao.wanxiang.music.MusicTrack;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class HomeMusicV2355Test {

    private static int failures = 0;

    private HomeMusicV2355Test() {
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
        try {
            return new String(Files.readAllBytes(new File(path).toPath()),
                    StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static HomeLogic.Item musicItem(long trackId) {
        HomeLogic.Item item = new HomeLogic.Item();
        item.type = HomeLogic.TYPE_MUSIC;
        item.trackId = trackId;
        item.key = "music:" + trackId;
        return item;
    }

    private static MusicTrack track(String key, String album, String artist,
                                    int kind, String coverUrl) {
        MusicTrack track = new MusicTrack();
        track.sourceKey = key;
        track.album = album;
        track.artist = artist;
        track.kind = kind;
        track.coverUrl = coverUrl;
        track.uri = "content://" + key;
        return track;
    }

    private static double luminance(int color) {
        double[] channels = {
                ((color >> 16) & 0xFF) / 255.0,
                ((color >> 8) & 0xFF) / 255.0,
                (color & 0xFF) / 255.0};
        for (int i = 0; i < channels.length; i++) {
            double c = channels[i];
            channels[i] = c <= 0.03928 ? c / 12.92
                    : Math.pow((c + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * channels[0] + 0.7152 * channels[1]
                + 0.0722 * channels[2];
    }

    private static double contrast(int a, int b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    public static void main(String[] args) {
        check("首页默认六板块顺序",
                HomeLogic.visibleSections("", "").equals(Arrays.asList(
                        "continue", "reading", "shows", "recent", "favorites", "today")));
        check("旧顺序插入最近播放",
                HomeLogic.allSectionsInOrder("favorites,continue").equals(
                        Arrays.asList("favorites", "today", "continue", "reading", "shows", "recent")));
        check("旧顺序最近播放居中",
                HomeLogic.allSectionsInOrder("continue,favorites").equals(
                        Arrays.asList("continue", "reading", "shows", "recent", "favorites", "today")));
        check("隐藏最近播放",
                HomeLogic.visibleSections("", "recent").equals(
                        Arrays.asList("continue", "reading", "shows", "favorites", "today")));
        check("至少保留一个板块",
                !HomeLogic.canHideSection(
                        Arrays.asList("continue"), "continue")
                        && HomeLogic.canHideSection(
                                Arrays.asList("continue", "recent"), "recent")
                        && !HomeLogic.canHideSection(
                                Arrays.asList("continue", "recent"), "favorites"));

        List<String> history = HomeLogic.addSearchHistory(
                new ArrayList<String>(), "  活着  余华 ");
        history = HomeLogic.addSearchHistory(history, "三体");
        history = HomeLogic.addSearchHistory(history, "活着 余华");
        check("搜索历史去重置顶",
                history.equals(Arrays.asList("活着 余华", "三体")));
        String joined = HomeLogic.joinSearchHistory(
                Arrays.asList("a,b", "c|d", "活着"));
        check("搜索历史编码往返",
                HomeLogic.parseSearchHistory(joined).equals(
                        Arrays.asList("a,b", "c|d", "活着")));
        check("搜索历史删除",
                HomeLogic.removeSearchHistory(history, "三体").equals(
                        Arrays.asList("活着 余华")));
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            many = HomeLogic.addSearchHistory(many, "词" + i);
        }
        check("搜索历史封顶", many.size() == HomeLogic.MAX_SEARCH_HISTORY
                && "词14".equals(many.get(0)));
        check("搜索历史畸形输入",
                HomeLogic.parseSearchHistory("b64:!!!,,").isEmpty()
                        && HomeLogic.addSearchHistory(null, "  ").isEmpty());

        List<HomeLogic.Item> recent = Arrays.asList(
                musicItem(1), musicItem(2), musicItem(3));
        List<HomeLogic.Item> continueItems = Arrays.asList(musicItem(1));
        List<HomeLogic.Item> recentShown =
                HomeLogic.recentExcluding(recent, continueItems, 10);
        check("最近播放剔除继续中曲目", recentShown.size() == 2
                && recentShown.get(0).trackId == 2);

        check("五栏长按命中",
                HomeLogic.tabIndexAt(50, 500, 6, 5) == 0
                        && HomeLogic.tabIndexAt(250, 500, 6, 5) == 2
                        && HomeLogic.tabIndexAt(490, 500, 6, 5) == 4
                        && HomeLogic.tabIndexAt(3, 500, 6, 5) == -1
                        && HomeLogic.tabIndexAt(497, 500, 6, 5) == -1
                        && HomeLogic.tabIndexAt(100, 0, 6, 5) == -1);

        MusicLogic.QueueState queue = new MusicLogic.QueueState();
        queue.setQueue(null, Arrays.asList(10L, 20L, 30L, 40L), 1);
        queue.history.add(0);
        check("队列下移非当前", queue.move(2, 1)
                && queue.trackIds.equals(Arrays.asList(10L, 20L, 40L, 30L))
                && queue.currentIndex == 1 && queue.currentTrackId() == 20L);
        check("队列上移当前", queue.move(1, -1)
                && queue.trackIds.equals(Arrays.asList(20L, 10L, 40L, 30L))
                && queue.currentIndex == 0 && queue.currentTrackId() == 20L);
        check("队列边界不移", !queue.move(0, -1) && !queue.move(3, 1)
                && !queue.move(9, 1));
        check("队列移到下一首", queue.moveToNext(3)
                && queue.trackIds.equals(Arrays.asList(20L, 30L, 10L, 40L))
                && queue.currentIndex == 0);
        check("队列下一首幂等", !queue.moveToNext(1) && !queue.moveToNext(0));

        MusicLogic.QueueState queue2 = new MusicLogic.QueueState();
        queue2.setQueue(Arrays.asList(101L, 102L, 103L),
                Arrays.asList(10L, 20L, 30L), 2);
        check("队列当前前项移到下一首", queue2.moveToNext(0)
                && queue2.trackIds.equals(Arrays.asList(20L, 30L, 10L))
                && queue2.currentIndex == 1
                && queue2.entryIds.equals(Arrays.asList(102L, 103L, 101L)));
        check("队列移除非当前", queue2.removeAt(0) == 0
                && queue2.trackIds.equals(Arrays.asList(30L, 10L))
                && queue2.currentIndex == 0
                && queue2.entryIds.equals(Arrays.asList(103L, 101L)));
        check("队列移除当前指向下一首", queue2.removeAt(0) == 1
                && queue2.trackIds.equals(Arrays.asList(10L))
                && queue2.currentIndex == 0);
        check("队列移除最后一首", queue2.removeAt(0) == 1
                && queue2.trackIds.isEmpty() && queue2.currentIndex == -1);
        check("队列移除越界", queue2.removeAt(0) == -1);

        MusicLogic.QueueState shuffle = new MusicLogic.QueueState();
        shuffle.setQueue(null, Arrays.asList(1L, 2L, 3L, 4L), 0);
        shuffle.setMode(MusicLogic.MODE_SHUFFLE, new java.util.Random(7));
        shuffle.move(3, -1);
        List<Integer> order = new ArrayList<>(shuffle.shuffleOrder);
        java.util.Collections.sort(order);
        check("队列编辑随机序完整",
                order.equals(Arrays.asList(0, 1, 2, 3)));
        shuffle.removeAt(0);
        order = new ArrayList<>(shuffle.shuffleOrder);
        java.util.Collections.sort(order);
        check("队列移除随机序完整", order.equals(Arrays.asList(0, 1, 2)));

        check("睡眠倒计时标签",
                "定时关闭".equals(MusicLogic.sleepLabel(-1, false))
                        && "定时 · 本曲结束".equals(
                                MusicLogic.sleepLabel(-1, true))
                        && "定时 15:00".equals(
                                MusicLogic.sleepLabel(15 * 60000L, false))
                        && "定时 0:01".equals(MusicLogic.sleepLabel(1, false))
                        && "定时 1:01".equals(
                                MusicLogic.sleepLabel(60500, false)));
        check("队列渲染签名",
                MusicLogic.queueRenderSignature(
                        Arrays.asList(1L, 2L), 0, true)
                        != MusicLogic.queueRenderSignature(
                                Arrays.asList(2L, 1L), 0, true)
                        && MusicLogic.queueRenderSignature(
                                Arrays.asList(1L, 2L), 0, true)
                        != MusicLogic.queueRenderSignature(
                                Arrays.asList(1L, 2L), 0, false));

        List<MusicTrack> picks = MusicLogic.mosaicPicks(Arrays.asList(
                track("a", "专辑一", "歌手", MusicTrack.KIND_LOCAL, ""),
                track("b", "专辑一", "歌手", MusicTrack.KIND_LOCAL, ""),
                track("c", "专辑二", "歌手", MusicTrack.KIND_LOCAL, ""),
                track("d", "", "", MusicTrack.KIND_ONLINE, ""),
                track("e", "", "", MusicTrack.KIND_ONLINE,
                        "https://x/1.jpg"),
                track("f", "", "", MusicTrack.KIND_ONLINE,
                        "https://x/1.jpg"),
                track("g", "专辑三", "歌手", MusicTrack.KIND_LOCAL, ""),
                track("h", "专辑四", "歌手", MusicTrack.KIND_LOCAL, "")));
        check("歌单拼图去重封顶", picks.size() == 4
                && "a".equals(picks.get(0).sourceKey)
                && "c".equals(picks.get(1).sourceKey)
                && "e".equals(picks.get(2).sourceKey)
                && "g".equals(picks.get(3).sourceKey));
        check("歌单拼图空输入", MusicLogic.mosaicPicks(null).isEmpty());

        AppThemes.Palette light = AppThemes.SKY.light;
        AppThemes.Palette dark = AppThemes.SKY.dark;
        check("浅色三级文字对比度",
                contrast(light.textTertiary, light.bg) >= 4.5
                        && contrast(light.textTertiary, light.surface) >= 4.5);
        check("深色三级文字对比度",
                contrast(dark.textTertiary, dark.bg) >= 4.5
                        && contrast(dark.textTertiary, dark.surface) >= 4.5);
        check("浅色强调色对比度",
                contrast(light.accent, light.surface) >= 4.5
                        && contrast(0xFFFFFFFF, light.accent) >= 4.5);
        check("深浅次级文字对比度",
                contrast(light.textSecondary, light.bg) >= 4.5
                        && contrast(dark.textSecondary, dark.surface) >= 4.5);

        String main = read("app/src/main/java/com/taotao/wanxiang/"
                + "MainActivity.java");
        check("五栏徽标与长按接线",
                main.contains("refreshBadges()")
                        && main.contains("showTabMenu(index)")
                        && main.contains("dispatchTouchEvent")
                        && main.contains("BookDownloader.get().isBusy()"));
        String service = read("app/src/main/java/com/taotao/wanxiang/music/"
                + "MusicPlaybackService.java");
        check("队列编辑服务接线",
                service.contains("ACTION_QUEUE_MOVE")
                        && service.contains("ACTION_QUEUE_REMOVE")
                        && service.contains("ACTION_QUEUE_TO_NEXT")
                        && service.contains("sleepAtTrackEnd = sleepAtTrackEnd"));
        String home = read("app/src/main/java/com/taotao/wanxiang/ui/"
                + "HomePage.java");
        check("首页最近与搜索历史接线",
                home.contains("SECTION_RECENT")
                        && home.contains("PREF_SEARCH_HISTORY")
                        && home.contains("MosaicCoverView"));
        String gradle = read("app/build.gradle");
        check("versionCode 129", gradle.contains("versionCode = 129"));
        check("versionName 2.4.0",
                gradle.contains("versionName = \"2.4.0\""));

        if (failures > 0) {
            System.out.println(failures + " FAILURES");
            System.exit(1);
        }
        System.out.println("ALL PASS");
    }
}
