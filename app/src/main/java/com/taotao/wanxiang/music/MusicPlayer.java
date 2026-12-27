package com.taotao.wanxiang.music;

import android.content.Context;
import android.content.Intent;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class MusicPlayer {

    public interface Listener {
        void onStateChanged();
    }

    public static final class State {
        public MusicTrack current;
        public boolean playing;
        public boolean buffering;
        public long positionMs;
        public long durationMs;
        public int mode = MusicLogic.MODE_SEQUENCE;
        public int queueIndex = -1;
        public int queueSize;
        public String error = "";
        public long sleepRemainingMs = -1;
        public boolean sleepAtTrackEnd;
        public float speedRate = 1f;
        public long queueRevision;
        public List<MusicTrack> queueTracks = new ArrayList<>();
        public String lyricsUrl = "";
        public boolean eqSupported;
        public int[] eqBandFreqHz = new int[0];
        public int[] eqBandLevelsMb = new int[0];
        public int eqMinMb;
        public int eqMaxMb;
        public String[] eqPresets = new String[0];

        public boolean hasQueue() {
            return current != null && queueSize > 0;
        }
    }

    private static final State STATE = new State();
    private static final CopyOnWriteArrayList<Listener> LISTENERS =
            new CopyOnWriteArrayList<>();

    private MusicPlayer() {}

    public static State state() {
        return STATE;
    }

    public static void addListener(Listener listener) {
        if (listener != null && !LISTENERS.contains(listener)) LISTENERS.add(listener);
    }

    public static void removeListener(Listener listener) {
        LISTENERS.remove(listener);
    }

    static void notifyChanged() {
        for (Listener l : LISTENERS) {
            try {
                l.onStateChanged();
            } catch (Exception ignored) {
            }
        }
    }

    public static void playFromSearch(Context ctx, String query) {
        Intent intent = new Intent(ctx, MusicPlaybackService.class);
        intent.setAction(MusicPlaybackService.ACTION_LIBRARY_SEARCH);
        intent.putExtra(android.app.SearchManager.QUERY, query);
        start(ctx, intent);
    }

    public static void playQueue(Context ctx, List<Long> trackIds, int startIndex) {
        if (trackIds == null || trackIds.isEmpty()) return;
        long[] ids = new long[trackIds.size()];
        for (int i = 0; i < trackIds.size(); i++) ids[i] = trackIds.get(i);
        Intent intent = new Intent(ctx, MusicPlaybackService.class);
        intent.setAction(MusicPlaybackService.ACTION_PLAY_QUEUE);
        intent.putExtra(MusicPlaybackService.EXTRA_TRACK_IDS, ids);
        intent.putExtra(MusicPlaybackService.EXTRA_INDEX, startIndex);
        start(ctx, intent);
    }

    public static void playQueueAt(Context ctx, List<Long> trackIds,
                                   int startIndex, long positionMs) {
        if (trackIds == null || trackIds.isEmpty()) return;
        long[] ids = new long[trackIds.size()];
        for (int i = 0; i < trackIds.size(); i++) ids[i] = trackIds.get(i);
        Intent intent = new Intent(ctx, MusicPlaybackService.class);
        intent.setAction(MusicPlaybackService.ACTION_PLAY_QUEUE);
        intent.putExtra(MusicPlaybackService.EXTRA_TRACK_IDS, ids);
        intent.putExtra(MusicPlaybackService.EXTRA_INDEX, startIndex);
        intent.putExtra(MusicPlaybackService.EXTRA_POSITION,
                Math.max(0, positionMs));
        start(ctx, intent);
    }

    public static void playTracks(Context ctx, List<MusicTrack> tracks, int startIndex) {
        List<Long> ids = new ArrayList<>();
        int index = 0;
        for (int i = 0; i < tracks.size(); i++) {
            MusicTrack t = tracks.get(i);
            if (t.id > 0) {
                if (i == startIndex) index = ids.size();
                ids.add(t.id);
            }
        }
        if (ids.isEmpty()) return;
        index = Math.max(0, Math.min(index, ids.size() - 1));
        playQueue(ctx, ids, index);
    }

    public static void insertNext(Context ctx, long trackId) {
        Intent intent = new Intent(ctx, MusicPlaybackService.class);
        intent.setAction(MusicPlaybackService.ACTION_INSERT_NEXT);
        intent.putExtra(MusicPlaybackService.EXTRA_TRACK_ID, trackId);
        start(ctx, intent);
    }

    public static void appendQueue(Context ctx, long trackId) {
        Intent intent = new Intent(ctx, MusicPlaybackService.class);
        intent.setAction(MusicPlaybackService.ACTION_APPEND);
        intent.putExtra(MusicPlaybackService.EXTRA_TRACK_ID, trackId);
        start(ctx, intent);
    }

    public static void toggle(Context ctx) {
        send(ctx, MusicPlaybackService.ACTION_TOGGLE);
    }

    public static void next(Context ctx) {
        send(ctx, MusicPlaybackService.ACTION_NEXT);
    }

    public static void previous(Context ctx) {
        send(ctx, MusicPlaybackService.ACTION_PREVIOUS);
    }

    public static void stopAndClear(Context ctx) {
        send(ctx, MusicPlaybackService.ACTION_STOP);
    }

    public static void seekTo(Context ctx, long positionMs) {
        Intent intent = new Intent(ctx, MusicPlaybackService.class);
        intent.setAction(MusicPlaybackService.ACTION_SEEK);
        intent.putExtra(MusicPlaybackService.EXTRA_POSITION, positionMs);
        start(ctx, intent);
    }

    public static void jumpTo(Context ctx, int index) {
        Intent intent = new Intent(ctx, MusicPlaybackService.class);
        intent.setAction(MusicPlaybackService.ACTION_JUMP);
        intent.putExtra(MusicPlaybackService.EXTRA_INDEX, index);
        start(ctx, intent);
    }

    public static void setMode(Context ctx, int mode) {
        Intent intent = new Intent(ctx, MusicPlaybackService.class);
        intent.setAction(MusicPlaybackService.ACTION_SET_MODE);
        intent.putExtra(MusicPlaybackService.EXTRA_MODE, mode);
        start(ctx, intent);
    }

    public static void moveQueueItem(Context ctx, int index, int delta) {
        Intent intent = new Intent(ctx, MusicPlaybackService.class);
        intent.setAction(MusicPlaybackService.ACTION_QUEUE_MOVE);
        intent.putExtra(MusicPlaybackService.EXTRA_INDEX, index);
        intent.putExtra(MusicPlaybackService.EXTRA_DELTA, delta);
        start(ctx, intent);
    }

    public static void removeQueueItem(Context ctx, int index) {
        Intent intent = new Intent(ctx, MusicPlaybackService.class);
        intent.setAction(MusicPlaybackService.ACTION_QUEUE_REMOVE);
        intent.putExtra(MusicPlaybackService.EXTRA_INDEX, index);
        start(ctx, intent);
    }

    public static void moveQueueItemToNext(Context ctx, int index) {
        Intent intent = new Intent(ctx, MusicPlaybackService.class);
        intent.setAction(MusicPlaybackService.ACTION_QUEUE_TO_NEXT);
        intent.putExtra(MusicPlaybackService.EXTRA_INDEX, index);
        start(ctx, intent);
    }

    public static void setSleepMinutes(Context ctx, int minutes) {
        Intent intent = new Intent(ctx, MusicPlaybackService.class);
        intent.setAction(MusicPlaybackService.ACTION_SLEEP);
        intent.putExtra(MusicPlaybackService.EXTRA_SLEEP_MINUTES, minutes);
        start(ctx, intent);
    }

    public static void applyFx(Context ctx) {
        Intent intent = new Intent(ctx, MusicPlaybackService.class);
        intent.setAction(MusicPlaybackService.ACTION_APPLY_FX);
        intent.putExtra(MusicPlaybackService.EXTRA_CMD_TOKEN,
                MusicPlaybackService.commandToken(ctx));
        try {
            ctx.startService(intent);
        } catch (Exception ignored) {
        }
    }

    public static void pauseForExternal(Context ctx, int owner) {
        AudioOwnership.claim(owner);
        if (STATE.playing) {
            send(ctx, MusicPlaybackService.ACTION_PAUSE_EXTERNAL);
        }
    }

    public static void pauseIfSource(Context ctx, String sourceId) {
        Intent intent = new Intent(ctx, MusicPlaybackService.class);
        intent.setAction(MusicPlaybackService.ACTION_PAUSE_SOURCE);
        intent.putExtra(MusicPlaybackService.EXTRA_SOURCE_ID, sourceId);
        start(ctx, intent);
    }

    public static void ensureRestored(Context ctx) {
        if (!STATE.hasQueue()) {
            Intent intent = new Intent(ctx, MusicPlaybackService.class);
            intent.setAction(MusicPlaybackService.ACTION_RESTORE);
            intent.putExtra(MusicPlaybackService.EXTRA_CMD_TOKEN,
                    MusicPlaybackService.commandToken(ctx));
            try {
                ctx.startService(intent);
            } catch (Exception ignored) {
            }
        }
    }

    private static void send(Context ctx, String action) {
        Intent intent = new Intent(ctx, MusicPlaybackService.class);
        intent.setAction(action);
        start(ctx, intent);
    }

    private static void start(Context ctx, Intent intent) {
        intent.putExtra(MusicPlaybackService.EXTRA_CMD_TOKEN,
                MusicPlaybackService.commandToken(ctx));
        try {
            ctx.startForegroundService(intent);
        } catch (Exception ignored) {
        }
    }
}
