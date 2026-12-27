package com.taotao.wanxiang.music;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class MusicReviewTest {
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    private static void resolution() {
        PlaybackRequest request = new PlaybackRequest();
        long first = request.begin(5000, true);
        request.setPlaying(false);
        check(request.resolving() && !request.wantsPlay(), "pause does not restart");
        check(request.position(-1, 0) == 5000 && request.position(7200, 0) == 7200, "pending seek first");
        check(request.complete(first) && !request.wantsPlay() && !request.complete(first), "pause wins");
        long old = request.begin(0, true);
        long current = request.begin(7000, false);
        request.setPlaying(true);
        check(!request.complete(old) && request.resolving(), "reject old callback");
        check(request.complete(current) && request.wantsPlay(), "resume current");
        check(request.position(-1, 8100) == 8100, "player position");
        long abandoned = request.begin(0, true);
        request.cancel();
        check(!request.complete(abandoned) && !request.wantsPlay(), "cancel");
    }

    private static void queue() {
        QueueRevision revision = new QueueRevision();
        List<Long> ids = new ArrayList<>();
        for (long i = 0; i < 10000; i++) ids.add(i % 5000);
        List<Long> first = revision.snapshot(ids);
        for (int i = 0; i < 240; i++) check(revision.snapshot(ids) == first, "reuse snapshot");
        long v = revision.version();
        revision.metadataChanged();
        check(revision.version() != v && revision.snapshot(ids) == first, "only metadata changed");
        Collections.swap(ids, 2, 5);
        revision.orderChanged();
        check(first.get(2) == 2 && revision.snapshot(ids).equals(ids), "independent order and duplicates");
    }

    private static void playbackKinds() throws Exception {
        MusicSource source = new MusicSource();
        source.baseUrl = "https://example.org/";
        MusicTrack track = new MusicTrack();
        track.playUrl = "https://example.org/direct";
        for (String kind : new String[]{"preview", "TRIAL", "sample", "试听", "試聽"}) {
            track.playKind = kind;
            for (boolean refresh : new boolean[]{false, true}) {
                try {
                    MusicProvider.resolve(source, track, refresh);
                    throw new AssertionError("preview accepted " + kind);
                } catch (MusicProvider.PreviewException expected) {
                    check(MusicV3.isPreview(kind), "preview classification");
                }
            }
        }
        for (String kind : new String[]{"", "unknown", "full"}) {
            track.playKind = kind;
            check(MusicProvider.resolve(source, track, false).url.equals(track.playUrl), "allow " + kind);
        }
        track.playKind = "";
        MusicSourceParser.PlayResult late = MusicSourceParser.parsePlay(
                "{\"url\":\"https://example.org/late\",\"playKind\":\"preview\"}", source);
        try {
            MusicProvider.requirePlayable(late.playKind);
            throw new AssertionError("late preview");
        } catch (MusicProvider.PreviewException expected) {
            check(late.url.endsWith("/late"), "late classification");
        }
        source.name = "试听";
        try {
            MusicProvider.resolve(source, track, true);
            throw new AssertionError("preview address");
        } catch (MusicProvider.PreviewException expected) {
            check(MusicV3.isPreview(MusicSourceParser.declaredKind(source, "")), "preview source");
        }
    }

    private static void search() throws Exception {
        MusicV3.SearchSession session = new MusicV3.SearchSession(3, 1000);
        check(session.accept(3, 1001) && !session.accept(2, 1001)
                && !session.accept(3, 1001 + MusicV3.SEARCH_DEADLINE_MS), "generation and deadline");
        MusicSearchTasks tasks = new MusicSearchTasks(Runnable::run);
        try {
            CountDownLatch started = new CountDownLatch(3);
            CountDownLatch release = new CountDownLatch(1);
            AtomicInteger calls = new AtomicInteger();
            tasks.submit(Collections.nCopies(1000, 1), () -> true, x -> {
                calls.incrementAndGet();
                started.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException stop) {
                    Thread.currentThread().interrupt();
                }
            });
            check(started.await(3, TimeUnit.SECONDS), "bounded search workers");
            CountDownLatch done = new CountDownLatch(4);
            tasks.submit(Collections.nCopies(4, 2), () -> true, x -> done.countDown());
            check(done.await(3, TimeUnit.SECONDS) && calls.get() == 3, "replace slow search");
            tasks.close();
            AtomicInteger clock = new AtomicInteger();
            CountDownLatch expired = new CountDownLatch(1);
            tasks.submit(Collections.nCopies(40, 3), () -> {
                if (clock.get() >= 1) expired.countDown();
                return clock.get() < 1;
            }, x -> clock.compareAndSet(0, 1));
            check(expired.await(3, TimeUnit.SECONDS), "deadline after returning");
        } finally {
            tasks.close();
        }
    }

    public static void main(String[] args) throws Exception {
        resolution();
        queue();
        playbackKinds();
        search();
        System.out.println("ok - playback intent, queue snapshots, preview handling and search");
    }
}
