package com.taotao.wanxiang.ui;

import android.content.Context;

import com.taotao.wanxiang.data.SourceDao;
import com.taotao.wanxiang.music.MusicDao;
import com.taotao.wanxiang.music.MusicPlayer;
import com.taotao.wanxiang.music.MusicSource;
import com.taotao.wanxiang.music.MusicTrack;
import com.taotao.wanxiang.music.MusicProvider;
import com.taotao.wanxiang.source.BookSource;
import com.taotao.wanxiang.source.SearchBook;
import com.taotao.wanxiang.source.SourceEngine;
import com.taotao.wanxiang.source.SourceHealth;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.GuardedFetch;
import com.taotao.wanxiang.video.CmsPages;
import com.taotao.wanxiang.video.CmsResult;
import com.taotao.wanxiang.video.VideoRepository;
import com.taotao.wanxiang.video.VideoSite;
import com.taotao.wanxiang.video.VodItem;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

final class GlobalSearch {
    interface Request {
        void search(List<HomeLogic.Item> hits) throws Exception;
    }

    private final Context ctx;
    private final String query;
    private final Runnable refresh;
    private final long deadline = System.currentTimeMillis() + 14000;
    private final Runnable timeout = () -> {
        timedOut = true;
        finish();
    };
    private volatile boolean running = true;
    private int failures;
    private final List<HomeLogic.Item> results = new ArrayList<>();
    private final List<GuardedFetch.RequestScope> scopes = new ArrayList<>();
    private int requests;
    private boolean timedOut;

    GlobalSearch(Context ctx, String query, int filter, Runnable refresh) {
        this.ctx = ctx;
        this.query = query;
        this.refresh = refresh;
        App.mainHandler().postDelayed(timeout, 14000);
        App.interactive(() -> App.mainHandler().post(() -> {
            if (!running) return;
            failures++;
            finish();
        })).execute(() -> {
            List<Request> work = new ArrayList<>();
            try {
                prepare(new SourceOverview(ctx, filter), work);
            } catch (Exception e) {
                App.onMain(this::recordFailure);
            }
            App.onMain(() -> start(work));
        });
    }

    private void prepare(SourceOverview sources, List<Request> work) {
        int novels = 0;
        int comics = 0;
        for (SourceDao.SourceRow row : sources.books) {
            if (!running || (novels >= 3 && comics >= 3)) break;
            if (SourceHealth.shouldSkipForSearch(SourceHealth.statusFromCode(row.healthStatus))) continue;
            BookSource source;
            try {
                source = BookSource.parse(row.rawJson);
            } catch (Exception e) {
                continue;
            }
            if (source.isComic()) {
                if (comics >= 3) continue;
                comics++;
            } else {
                if (novels >= 3) continue;
                novels++;
            }
            work.add(out -> {
                for (SearchBook book : SourceEngine.search(source, query, deadline)) {
                    HomeLogic.Item hit = new HomeLogic.Item();
                    hit.type = HomeLogic.TYPE_BOOK;
                    hit.key = "result:" + book.sourceUrl + ":" + book.bookUrl;
                    hit.title = book.name;
                    hit.subtitle = (book.sourceType == 2 ? "漫画" : "小说")
                            + " · " + (android.text.TextUtils.isEmpty(book.author) ? row.name : book.author);
                    hit.coverUrl = book.coverUrl;
                    hit.openResult = () -> DiscoverPage.openResult(ctx, book);
                    out.add(hit);
                    if (out.size() >= 4) break;
                }
            });
        }
        VideoRepository videos = new VideoRepository(ctx);
        int sites = 0;
        for (VideoSite site : sources.videos) {
            if (!site.searchable || site.searchSupported == 0) continue;
            if (++sites > 3) break;
            work.add(out -> {
                CmsResult result = CmsPages.load(videos.client(), site, query, null, 1,
                        () -> running && System.currentTimeMillis() < deadline);
                if (result == null) return;
                for (VodItem video : result.items) {
                    HomeLogic.Item hit = new HomeLogic.Item();
                    hit.type = HomeLogic.TYPE_VIDEO;
                    hit.siteKey = site.siteKey();
                    hit.vodId = video.id;
                    hit.key = "video:" + hit.siteKey + ":" + hit.vodId;
                    hit.title = video.name;
                    hit.subtitle = site.name + (android.text.TextUtils.isEmpty(video.remarks) ? "" : " · " + video.remarks);
                    hit.coverUrl = video.pic;
                    out.add(hit);
                    if (out.size() >= 4) break;
                }
            });
        }
        int providers = 0;
        for (MusicSource source : sources.music) {
            if (++providers > 3) break;
            work.add(out -> {
                for (MusicTrack track : MusicProvider.search(source, query, 1).tracks) {
                    HomeLogic.Item hit = new HomeLogic.Item();
                    hit.type = HomeLogic.TYPE_MUSIC;
                    hit.key = "music:" + track.sourceKey;
                    hit.title = track.displayTitle();
                    hit.subtitle = track.playbackArtist() + " · " + source.name;
                    hit.coverUrl = track.coverUrl;
                    hit.sourceKey = track.sourceKey;
                    hit.kind = track.kind;
                    hit.openResult = () -> play(track);
                    out.add(hit);
                    if (out.size() >= 4) break;
                }
            });
        }
    }

    private void play(MusicTrack track) {
        App.interactive(() -> Widgets.toast(ctx, "任务繁忙，请稍后重试")).execute(() -> {
            long id;
            try {
                id = new MusicDao(ctx).upsertTrack(track);
            } catch (Exception e) {
                id = -1;
            }
            final long saved = id;
            App.onMain(() -> {
                if (saved > 0) MusicPlayer.playQueue(ctx, Collections.singletonList(saved), 0);
                else Widgets.toast(ctx, "歌曲保存失败");
            });
        });
    }

    private void start(List<Request> work) {
        if (!running) return;
        requests = work.size();
        if (requests == 0) {
            finish();
            return;
        }
        AtomicInteger pending = new AtomicInteger(requests);
        for (Request request : work) {
            GuardedFetch.RequestScope scope = new GuardedFetch.RequestScope();
            scopes.add(scope);
            App.submitSearch(() -> scope.run(() -> {
                if (!running || System.currentTimeMillis() >= deadline) return;
                List<HomeLogic.Item> hits = new ArrayList<>();
                try {
                    request.search(hits);
                } catch (Exception e) {
                    App.onMain(this::recordFailure);
                }
                App.onMain(() -> {
                    if (!running) return;
                    results.addAll(hits);
                    if (pending.decrementAndGet() == 0) finish();
                    else if (!hits.isEmpty()) refresh.run();
                });
            }), () -> App.mainHandler().post(() -> {
                if (!running) return;
                failures++;
                if (pending.decrementAndGet() == 0) finish();
            }));
        }
    }

    List<HomeLogic.Item> items(int type) {
        List<HomeLogic.Item> selected = new ArrayList<>();
        for (HomeLogic.Item hit : results) if (hit.type == type) selected.add(hit);
        return HomeLogic.dedupeContinue(selected, 8);
    }

    boolean noSources() {
        return !running && requests == 0 && failures == 0 && !timedOut;
    }

    String status() {
        if (running) return "搜索中 · 取消";
        if (noSources()) return "暂无可搜索的源 · 管理";
        if (results.isEmpty() && (failures > 0 || timedOut)) return "搜索未完成 · 重试";
        return results.isEmpty() ? "未找到在线结果 · 重试" : "重新搜索在线源";
    }

    boolean running() {
        return running;
    }

    private void recordFailure() {
        if (running) failures++;
    }

    private void finish() {
        cancel();
        refresh.run();
    }

    void cancel() {
        running = false;
        App.mainHandler().removeCallbacks(timeout);
        for (GuardedFetch.RequestScope scope : scopes) scope.cancel(App::disconnect);
        scopes.clear();
    }
}
