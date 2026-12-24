package com.taotao.wanxiang.ui;

import android.content.Context;
import android.content.Intent;

import com.taotao.wanxiang.data.SourceDao;
import com.taotao.wanxiang.music.MusicDao;
import com.taotao.wanxiang.music.MusicSource;
import com.taotao.wanxiang.music.MusicSourcesActivity;
import com.taotao.wanxiang.source.SourceHealth;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.video.VideoRepository;
import com.taotao.wanxiang.video.VideoSite;
import com.taotao.wanxiang.video.VideoSourcesActivity;

import java.util.ArrayList;
import java.util.List;

final class SourceOverview {
    final List<SourceDao.SourceRow> books = new ArrayList<>();
    final List<VideoSite> videos = new ArrayList<>();
    final List<MusicSource> music = new ArrayList<>();

    static int rank(int category, int status, long checked, long now) {
        if (checked <= 0 || now - checked > 7L * 86400000 || checked > now) return 1;
        if (category == HomeLogic.TYPE_MUSIC) return status >= 2 ? 0 : status == 1 ? 1 : 3;
        if (status == 1) return 0;
        if (category == HomeLogic.TYPE_BOOK && status == SourceHealth.CODE_SLOW) return 2;
        return status == 0 ? 1 : 3;
    }

    SourceOverview(Context ctx, int type) {
        long now = System.currentTimeMillis();
        if (HomeLogic.typeMatches(HomeLogic.TYPE_BOOK, type)) {
            for (SourceDao.SourceRow row : new SourceDao(ctx).listAll()) {
                if (row.enabled) books.add(row);
            }
            books.sort(java.util.Comparator.comparingInt(s -> rank(0, s.healthStatus, s.healthTime, now)));
        }
        if (HomeLogic.typeMatches(HomeLogic.TYPE_VIDEO, type)) {
            videos.addAll(new VideoRepository(ctx).enabledSites());
            videos.sort(java.util.Comparator.comparingInt(s -> rank(1, s.healthStatus, s.healthTime, now)));
        }
        if (HomeLogic.typeMatches(HomeLogic.TYPE_MUSIC, type)) {
            for (MusicSource source : new MusicDao(ctx).listSources()) {
                if (source.enabled) music.add(source);
            }
            music.sort(java.util.Comparator.comparingInt(s -> rank(2, s.healthStatus, s.healthTime, now)));
        }
    }

    private static String summary(String name, int[] counts) {
        StringBuilder label = new StringBuilder(name);
        String[] status = {"可用", "待检测", "较慢", "待复测"};
        for (int i : new int[]{3, 2, 1, 0}) {
            if (counts[i] > 0) label.append("  ·  ").append(status[i]).append(" ").append(counts[i]);
        }
        if (name.length() == label.length()) label.append("  ·  未启用");
        return label.toString();
    }

    static void show(android.view.View anchor) {
        Context ctx = anchor.getContext();
        App.io().execute(() -> {
            try {
                SourceOverview overview = new SourceOverview(ctx, -1);
                long now = System.currentTimeMillis();
                int[][] counts = new int[3][4];
                for (SourceDao.SourceRow s : overview.books) counts[0][rank(0, s.healthStatus, s.healthTime, now)]++;
                for (VideoSite s : overview.videos) counts[1][rank(1, s.healthStatus, s.healthTime, now)]++;
                for (MusicSource s : overview.music) counts[2][rank(2, s.healthStatus, s.healthTime, now)]++;
                String[] labels = {summary("书漫", counts[0]), summary("影视", counts[1]), summary("音乐", counts[2])};
                Class<?>[] screens = {SourcesActivity.class, VideoSourcesActivity.class, MusicSourcesActivity.class};
                App.onMain(() -> {
                    if (anchor.isShown()) GlassDialog.menu(ctx, "源健康", labels,
                            i -> ctx.startActivity(new Intent(ctx, screens[i])));
                });
            } catch (Exception e) {
                App.onMain(() -> {
                    if (anchor.isShown()) Widgets.toast(ctx, "读取源状态失败");
                });
            }
        });
    }
}
