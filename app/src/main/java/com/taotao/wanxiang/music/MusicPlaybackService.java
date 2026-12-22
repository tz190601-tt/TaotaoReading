package com.taotao.wanxiang.music;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaMetadataRetriever;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;

import com.taotao.wanxiang.MainActivity;
import com.taotao.wanxiang.ui.PageKeys;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.GuardedFetch;
import com.taotao.wanxiang.video.GuardedHttpDataSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

public class MusicPlaybackService extends Service {

    public static final String ACTION_PLAY_QUEUE = "com.taotao.wanxiang.music.PLAY_QUEUE";
    public static final String ACTION_TOGGLE = "com.taotao.wanxiang.music.TOGGLE";
    public static final String ACTION_NEXT = "com.taotao.wanxiang.music.NEXT";
    public static final String ACTION_PREVIOUS = "com.taotao.wanxiang.music.PREVIOUS";
    public static final String ACTION_STOP = "com.taotao.wanxiang.music.STOP";
    public static final String ACTION_SEEK = "com.taotao.wanxiang.music.SEEK";
    public static final String ACTION_JUMP = "com.taotao.wanxiang.music.JUMP";
    public static final String ACTION_SET_MODE = "com.taotao.wanxiang.music.SET_MODE";
    public static final String ACTION_SLEEP = "com.taotao.wanxiang.music.SLEEP";
    public static final String ACTION_PAUSE_EXTERNAL = "com.taotao.wanxiang.music.PAUSE_EXTERNAL";
    public static final String ACTION_RESTORE = "com.taotao.wanxiang.music.RESTORE";
    public static final String ACTION_PAUSE_SOURCE = "com.taotao.wanxiang.music.PAUSE_SOURCE";
    public static final String ACTION_INSERT_NEXT = "com.taotao.wanxiang.music.INSERT_NEXT";
    public static final String ACTION_APPEND = "com.taotao.wanxiang.music.APPEND";

    public static final String EXTRA_TRACK_IDS = "track_ids";
    public static final String EXTRA_INDEX = "index";
    public static final String EXTRA_POSITION = "position";
    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_SLEEP_MINUTES = "sleep_minutes";
    public static final String EXTRA_TRACK_ID = "track_id";
    public static final String EXTRA_SOURCE_ID = "source_id";

    private static final String CHANNEL_ID = "music_playback";
    private static final int NOTIFICATION_ID = 4201;

    private ExoPlayer player;
    private MediaSession session;
    private MusicDao dao;
    private final MusicLogic.QueueState queue = new MusicLogic.QueueState();
    private final List<MusicTrack> queueTracks = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AtomicLong saveGeneration = new AtomicLong(0);
    private long ownershipGeneration;
    private boolean userPaused;
    private boolean restored;
    private boolean foregroundStarted;
    private volatile boolean destroyed;
    private int resolveRetry;
    private int skipStreak;
    private long sleepAtElapsed = -1;
    private boolean sleepAtTrackEnd;
    private Bitmap coverBitmap;
    private String coverKey = "";

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            syncState();
            if (sleepAtElapsed > 0) {
                long remaining = sleepAtElapsed - SystemClock.elapsedRealtime();
                MusicPlayer.state().sleepRemainingMs = Math.max(0, remaining);
                if (remaining <= 0) {
                    sleepAtElapsed = -1;
                    MusicPlayer.state().sleepRemainingMs = -1;
                    pauseInternal(true);
                }
            }
            handler.postDelayed(this, 1000);
        }
    };

    private final Runnable saveTick = new Runnable() {
        @Override
        public void run() {
            if (player != null && player.isPlaying()) saveState();
            handler.postDelayed(this, 10000);
        }
    };

    private final BroadcastReceiver noisyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                pauseInternal(true);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        dao = new MusicDao(this);
        createChannel();
        player = new ExoPlayer.Builder(this).build();
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(), true);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_ENDED) {
                    onTrackEnded();
                }
                syncState();
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                syncState();
                updateNotification();
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                onPlaybackError();
            }
        });
        session = new MediaSession(this, "TaotaoWanxiangMusic");
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                playInternal();
            }

            @Override
            public void onPause() {
                pauseInternal(true);
            }

            @Override
            public void onSkipToNext() {
                nextInternal(false);
            }

            @Override
            public void onSkipToPrevious() {
                previousInternal();
            }

            @Override
            public void onSeekTo(long pos) {
                seekInternal(pos);
            }

            @Override
            public void onStop() {
                stopAndClearInternal();
            }
        });
        session.setActive(true);
        registerReceiver(noisyReceiver,
                new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        handler.post(tick);
        handler.postDelayed(saveTick, 10000);
        restoreSnapshot();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (action == null) return START_STICKY;
        if (!ACTION_RESTORE.equals(action)) ensureForeground();
        switch (action) {
            case ACTION_PLAY_QUEUE: {
                long[] ids = intent.getLongArrayExtra(EXTRA_TRACK_IDS);
                int index = intent.getIntExtra(EXTRA_INDEX, 0);
                if (ids != null && ids.length > 0) {
                    List<Long> list = new ArrayList<>();
                    for (long id : ids) list.add(id);
                    setQueueAndPlay(list, index);
                }
                break;
            }
            case ACTION_TOGGLE:
                if (player.isPlaying()) pauseInternal(true);
                else playInternal();
                break;
            case ACTION_NEXT:
                nextInternal(false);
                break;
            case ACTION_PREVIOUS:
                previousInternal();
                break;
            case ACTION_STOP:
                stopAndClearInternal();
                break;
            case ACTION_SEEK:
                seekInternal(intent.getLongExtra(EXTRA_POSITION, 0));
                break;
            case ACTION_JUMP:
                jumpInternal(intent.getIntExtra(EXTRA_INDEX, -1));
                break;
            case ACTION_SET_MODE: {
                int mode = intent.getIntExtra(EXTRA_MODE, MusicLogic.MODE_SEQUENCE);
                queue.setMode(mode, new Random());
                saveState();
                syncState();
                break;
            }
            case ACTION_SLEEP: {
                int minutes = intent.getIntExtra(EXTRA_SLEEP_MINUTES, 0);
                if (minutes > 0) {
                    sleepAtElapsed = SystemClock.elapsedRealtime() + minutes * 60000L;
                    sleepAtTrackEnd = false;
                } else if (minutes == -1) {
                    sleepAtTrackEnd = true;
                    sleepAtElapsed = -1;
                } else {
                    sleepAtElapsed = -1;
                    sleepAtTrackEnd = false;
                    MusicPlayer.state().sleepRemainingMs = -1;
                }
                syncState();
                break;
            }
            case ACTION_INSERT_NEXT:
                insertTrack(intent.getLongExtra(EXTRA_TRACK_ID, -1), true);
                break;
            case ACTION_APPEND:
                insertTrack(intent.getLongExtra(EXTRA_TRACK_ID, -1), false);
                break;
            case ACTION_PAUSE_EXTERNAL:
                pauseInternal(false);
                break;
            case ACTION_PAUSE_SOURCE: {
                MusicTrack cur = currentTrack();
                String sid = intent.getStringExtra(EXTRA_SOURCE_ID);
                if (cur != null && cur.isOnline() && sid != null
                        && sid.equals(cur.sourceId)) {
                    pauseInternal(true);
                }
                break;
            }
            case ACTION_RESTORE:
                if (!restored) restoreSnapshot();
                syncState();
                break;
            default:
                break;
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        saveState();
        handler.removeCallbacks(tick);
        handler.removeCallbacks(saveTick);
        try {
            unregisterReceiver(noisyReceiver);
        } catch (Exception ignored) {
        }
        if (session != null) {
            session.setActive(false);
            session.release();
        }
        if (player != null) player.release();
        MusicPlayer.State state = MusicPlayer.state();
        state.current = null;
        state.playing = false;
        state.buffering = false;
        state.queueSize = 0;
        state.queueIndex = -1;
        state.queueTracks = new ArrayList<>();
        MusicPlayer.notifyChanged();
        super.onDestroy();
    }

    private void restoreSnapshot() {
        restored = true;
        App.io().execute(() -> {
            MusicDao.QueueSnapshot snap = dao.loadQueue();
            if (snap.trackIds.isEmpty()) return;
            List<MusicTrack> tracks = new ArrayList<>();
            List<Long> ids = new ArrayList<>();
            List<Long> entries = new ArrayList<>();
            int index = 0;
            for (int i = 0; i < snap.trackIds.size(); i++) {
                MusicTrack t = dao.trackById(snap.trackIds.get(i));
                if (t == null) continue;
                if (i < snap.entryIds.size()
                        && snap.entryIds.get(i) == snap.currentEntryId) {
                    index = tracks.size();
                }
                tracks.add(t);
                ids.add(t.id);
                entries.add(i < snap.entryIds.size() ? snap.entryIds.get(i) : -1L);
            }
            if (tracks.isEmpty()) return;
            final int startIndex = index;
            App.onMain(() -> {
                if (destroyed || !queueTracks.isEmpty()) return;
                queueTracks.clear();
                queueTracks.addAll(tracks);
                queue.setQueue(entries, ids, startIndex);
                queue.mode = snap.mode;
                saveGeneration.set(Math.max(saveGeneration.get(), snap.generation));
                userPaused = true;
                prepareCurrent(snap.positionMs, false);
                syncState();
            });
        });
    }

    private void setQueueAndPlay(List<Long> trackIds, int startIndex) {
        App.io().execute(() -> {
            List<MusicTrack> tracks = new ArrayList<>();
            List<Long> ids = new ArrayList<>();
            int index = 0;
            for (int i = 0; i < trackIds.size(); i++) {
                MusicTrack t = dao.trackById(trackIds.get(i));
                if (t == null) continue;
                if (i == startIndex) index = tracks.size();
                tracks.add(t);
                ids.add(t.id);
            }
            if (tracks.isEmpty()) return;
            final int startAt = index;
            App.onMain(() -> {
                if (destroyed) return;
                int keepMode = queue.mode;
                queueTracks.clear();
                queueTracks.addAll(tracks);
                queue.setQueue(null, ids, startAt);
                queue.mode = keepMode;
                if (keepMode == MusicLogic.MODE_SHUFFLE) queue.rebuildShuffle(new Random());
                resolveRetry = 0;
                skipStreak = 0;
                ownershipGeneration = AudioOwnership.claim(AudioOwnership.OWNER_MUSIC);
                userPaused = false;
                prepareCurrent(0, true);
                saveState(0);
                syncState();
            });
        });
    }

    private void insertTrack(long trackId, boolean next) {
        if (trackId <= 0) return;
        if (queueTracks.isEmpty()) {
            List<Long> ids = new ArrayList<>();
            ids.add(trackId);
            setQueueAndPlay(ids, 0);
            return;
        }
        App.io().execute(() -> {
            MusicTrack track = dao.trackById(trackId);
            if (track == null) return;
            App.onMain(() -> {
                if (destroyed) return;
                int at = next ? queue.insertNext(trackId) : queue.append(trackId);
                queueTracks.add(at, track);
                saveState();
                syncState();
            });
        });
    }

    private MusicTrack currentTrack() {
        if (queue.currentIndex < 0 || queue.currentIndex >= queueTracks.size()) return null;
        return queueTracks.get(queue.currentIndex);
    }

    private void prepareCurrent(long positionMs, boolean autoplay) {
        MusicTrack track = currentTrack();
        if (track == null) return;
        MusicPlayer.state().error = "";
        MusicPlayer.state().lyricsUrl = "";
        if (track.isOnline()) {
            resolveAndPrepare(track, positionMs, autoplay);
        } else {
            prepareUri(track, track.uri, positionMs, autoplay, null);
        }
        loadCover(track);
        syncState();
    }

    private void resolveAndPrepare(MusicTrack track, long positionMs, boolean autoplay) {
        final long gen = ownershipGeneration;
        final long trackId = track.id;
        MusicPlayer.state().buffering = true;
        syncState();
        App.io().execute(() -> {
            try {
                MusicSource source = dao.sourceById(track.sourceId);
                if (source == null || !source.enabled) {
                    throw new IllegalStateException("音乐源已禁用或删除");
                }
                MusicSourceParser.PlayResult result =
                        MusicProvider.resolve(source, track.trackId);
                MusicSource fresh = dao.sourceById(track.sourceId);
                if (fresh == null || !fresh.enabled) {
                    throw new IllegalStateException("音乐源已禁用或删除");
                }
                App.onMain(() -> {
                    if (destroyed) return;
                    MusicTrack current = currentTrack();
                    if (current == null || current.id != trackId) return;
                    if (autoplay && !AudioOwnership.isCurrent(
                            AudioOwnership.OWNER_MUSIC, gen)) {
                        return;
                    }
                    MusicPlayer.state().lyricsUrl = result.lyricsUrl;
                    prepareUri(current, result.url, positionMs,
                            autoplay && !userPaused, fresh);
                });
            } catch (Exception e) {
                App.onMain(() -> {
                    if (destroyed) return;
                    MusicTrack current = currentTrack();
                    if (current == null || current.id != trackId) return;
                    MusicPlayer.state().buffering = false;
                    MusicPlayer.state().error = "播放失败：" + e.getMessage();
                    App.io().execute(() -> dao.setAvailable(trackId, false));
                    syncState();
                    updateNotification();
                    if (autoplay && !userPaused) {
                        skipStreak++;
                        if (skipStreak < Math.max(1, queueTracks.size())
                                && queue.nextIndex(true) >= 0
                                && queue.nextIndex(true) != queue.currentIndex) {
                            nextInternal(true);
                        }
                    }
                });
            }
        });
    }

    private void prepareUri(MusicTrack track, String uri, long positionMs,
                            boolean autoplay, MusicSource source) {
        if (uri == null || uri.isEmpty()) {
            MusicPlayer.state().error = "音频地址为空";
            syncState();
            return;
        }
        DataSource.Factory guarded = new GuardedHttpDataSource.Factory(null,
                source == null ? null
                        : u -> MusicLogic.hostAllowed(u, source.baseUrl,
                                source.mediaHosts));
        DataSource.Factory factory = new DefaultDataSource.Factory(this, guarded);
        MediaItem item = MediaItem.fromUri(Uri.parse(uri));
        player.setMediaSource(new ProgressiveMediaSource.Factory(factory)
                .createMediaSource(item));
        player.prepare();
        if (positionMs > 0) player.seekTo(positionMs);
        player.setPlayWhenReady(autoplay);
        if (autoplay) {
            userPaused = false;
            App.io().execute(() -> dao.markPlayed(track.id));
        }
        syncState();
        updateNotification();
    }

    private void playInternal() {
        MusicTrack track = currentTrack();
        if (track == null) return;
        resolveRetry = 0;
        ownershipGeneration = AudioOwnership.claim(AudioOwnership.OWNER_MUSIC);
        userPaused = false;
        if (player.getPlaybackState() == Player.STATE_IDLE
                || player.getPlaybackState() == Player.STATE_ENDED) {
            prepareCurrent(player.getCurrentPosition(), true);
        } else {
            player.setPlayWhenReady(true);
            player.play();
        }
        syncState();
        updateNotification();
    }

    private void pauseInternal(boolean byUser) {
        if (byUser) userPaused = true;
        if (player != null) {
            player.setPlayWhenReady(false);
            player.pause();
        }
        saveState();
        syncState();
        updateNotification();
    }

    private void nextInternal(boolean auto) {
        if (queue.moveNext(auto)) {
            resolveRetry = 0;
            ownershipGeneration = AudioOwnership.claim(AudioOwnership.OWNER_MUSIC);
            userPaused = false;
            prepareCurrent(0, true);
            saveState(0);
        } else if (auto) {
            pauseInternal(false);
        }
        syncState();
    }

    private void previousInternal() {
        long pos = player == null ? 0 : player.getCurrentPosition();
        if (pos > 3000) {
            seekInternal(0);
            return;
        }
        if (queue.movePrevious()) {
            resolveRetry = 0;
            ownershipGeneration = AudioOwnership.claim(AudioOwnership.OWNER_MUSIC);
            userPaused = false;
            prepareCurrent(0, true);
            saveState(0);
        }
        syncState();
    }

    private void jumpInternal(int index) {
        if (index < 0 || index >= queueTracks.size()) return;
        queue.jumpTo(index);
        resolveRetry = 0;
        ownershipGeneration = AudioOwnership.claim(AudioOwnership.OWNER_MUSIC);
        userPaused = false;
        prepareCurrent(0, true);
        saveState(0);
        syncState();
    }

    private void seekInternal(long positionMs) {
        if (player == null) return;
        long duration = player.getDuration();
        if (duration <= 0) return;
        player.seekTo(Math.max(0, Math.min(positionMs, duration)));
        saveState();
        syncState();
    }

    private void stopAndClearInternal() {
        if (player != null) {
            player.stop();
            player.clearMediaItems();
        }
        queueTracks.clear();
        queue.setQueue(null, new ArrayList<Long>(), -1);
        sleepAtElapsed = -1;
        sleepAtTrackEnd = false;
        MusicPlayer.State state = MusicPlayer.state();
        state.current = null;
        state.playing = false;
        state.queueSize = 0;
        state.queueIndex = -1;
        state.positionMs = 0;
        state.durationMs = 0;
        state.sleepRemainingMs = -1;
        AudioOwnership.release(AudioOwnership.OWNER_MUSIC);
        final long gen = saveGeneration.incrementAndGet();
        App.io().execute(() -> dao.clearQueue(gen));
        MusicPlayer.notifyChanged();
        stopForeground(true);
        foregroundStarted = false;
        stopSelf();
    }

    private void onTrackEnded() {
        if (sleepAtTrackEnd) {
            sleepAtTrackEnd = false;
            pauseInternal(true);
            return;
        }
        skipStreak = 0;
        nextInternal(true);
    }

    private void onPlaybackError() {
        MusicTrack track = currentTrack();
        if (track != null && track.isOnline() && resolveRetry < 1) {
            resolveRetry++;
            long pos = player == null ? 0 : Math.max(0, player.getCurrentPosition());
            resolveAndPrepare(track, pos, !userPaused);
            return;
        }
        if (track != null) {
            final long id = track.id;
            App.io().execute(() -> dao.setAvailable(id, false));
        }
        MusicPlayer.state().error = "播放失败";
        skipStreak++;
        if (skipStreak < Math.max(1, queueTracks.size())
                && queue.nextIndex(true) >= 0
                && queue.nextIndex(true) != queue.currentIndex) {
            nextInternal(true);
        } else {
            pauseInternal(false);
        }
        syncState();
    }

    private void saveState() {
        saveState(-1);
    }

    private void saveState(long positionOverrideMs) {
        if (queueTracks.isEmpty()) return;
        final List<Long> ids = new ArrayList<>(queue.trackIds);
        final int index = queue.currentIndex;
        final long pos = positionOverrideMs >= 0 ? positionOverrideMs
                : (player == null ? 0 : Math.max(0, player.getCurrentPosition()));
        final int mode = queue.mode;
        final long gen = saveGeneration.incrementAndGet();
        App.io().execute(() -> dao.saveQueue(ids, index, pos, mode, gen));
    }

    private void syncState() {
        MusicPlayer.State state = MusicPlayer.state();
        MusicTrack track = currentTrack();
        state.current = track;
        state.queueIndex = queue.currentIndex;
        state.queueSize = queueTracks.size();
        state.mode = queue.mode;
        state.queueTracks = new ArrayList<>(queueTracks);
        if (player != null) {
            state.playing = player.isPlaying();
            state.buffering = player.getPlaybackState() == Player.STATE_BUFFERING;
            state.positionMs = Math.max(0, player.getCurrentPosition());
            long duration = player.getDuration();
            state.durationMs = duration > 0 ? duration
                    : (track == null ? 0 : track.durationMs);
        }
        updateSession();
        MusicPlayer.notifyChanged();
    }

    private void updateSession() {
        if (session == null) return;
        MusicTrack track = currentTrack();
        if (track != null) {
            MediaMetadata.Builder builder = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, track.displayTitle())
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, track.displayArtist())
                    .putString(MediaMetadata.METADATA_KEY_ALBUM,
                            track.album == null ? "" : track.album)
                    .putLong(MediaMetadata.METADATA_KEY_DURATION,
                            MusicPlayer.state().durationMs);
            if (coverBitmap != null) {
                builder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, coverBitmap);
            }
            session.setMetadata(builder.build());
        }
        int playbackState = MusicPlayer.state().playing
                ? PlaybackState.STATE_PLAYING
                : (MusicPlayer.state().buffering
                        ? PlaybackState.STATE_BUFFERING : PlaybackState.STATE_PAUSED);
        session.setPlaybackState(new PlaybackState.Builder()
                .setState(playbackState, MusicPlayer.state().positionMs, 1f)
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                        | PlaybackState.ACTION_SKIP_TO_NEXT
                        | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                        | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_STOP)
                .build());
    }

    private void loadCover(MusicTrack track) {
        String key = track.sourceKey;
        if (key.equals(coverKey)) return;
        coverKey = key;
        coverBitmap = null;
        App.io().execute(() -> {
            Bitmap bitmap = null;
            try {
                if (track.isOnline()) {
                    if (track.coverUrl != null && !track.coverUrl.isEmpty()) {
                        MusicSource source = dao.sourceById(track.sourceId);
                        if (source != null && MusicLogic.hostAllowed(
                                track.coverUrl, source.baseUrl, source.mediaHosts)) {
                            byte[] bytes = GuardedFetch.fetch(track.coverUrl, null,
                                    true, false, 4 * 1024 * 1024, 6000, 8000);
                            if (bytes != null) {
                                bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                            }
                        }
                    }
                } else if (track.uri != null && !track.uri.isEmpty()) {
                    MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                    try {
                        retriever.setDataSource(this, Uri.parse(track.uri));
                        byte[] art = retriever.getEmbeddedPicture();
                        if (art != null) {
                            bitmap = BitmapFactory.decodeByteArray(art, 0, art.length);
                        }
                    } finally {
                        retriever.release();
                    }
                }
            } catch (Exception ignored) {
            }
            final Bitmap result = bitmap;
            App.onMain(() -> {
                if (key.equals(coverKey)) {
                    coverBitmap = result;
                    updateSession();
                    updateNotification();
                }
            });
        });
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null && manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(new NotificationChannel(
                        CHANNEL_ID, "音乐播放", NotificationManager.IMPORTANCE_LOW));
            }
        }
    }

    private void ensureForeground() {
        Notification notification = buildNotification();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
        foregroundStarted = true;
    }

    private void updateNotification() {
        if (!foregroundStarted) return;
        NotificationManager manager =
                (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification());
    }

    private PendingIntent serviceIntent(String action, int requestCode) {
        Intent intent = new Intent(this, MusicPlaybackService.class);
        intent.setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getService(this, requestCode, intent, flags);
    }

    private Notification buildNotification() {
        MusicTrack track = currentTrack();
        String title = track == null ? "涛涛万象" : track.displayTitle();
        String artist = track == null ? "" : track.displayArtist();
        Intent open = new Intent(this, MainActivity.class);
        open.putExtra("pageKey", PageKeys.MUSIC);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent contentIntent = PendingIntent.getActivity(this, 0, open, flags);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        builder.setContentTitle(title)
                .setContentText(artist)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(contentIntent)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(MusicPlayer.state().playing)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_media_previous, "上一首",
                        serviceIntent(ACTION_PREVIOUS, 1)).build())
                .addAction(new Notification.Action.Builder(
                        MusicPlayer.state().playing
                                ? android.R.drawable.ic_media_pause
                                : android.R.drawable.ic_media_play,
                        MusicPlayer.state().playing ? "暂停" : "播放",
                        serviceIntent(ACTION_TOGGLE, 2)).build())
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_media_next, "下一首",
                        serviceIntent(ACTION_NEXT, 3)).build())
                .setStyle(new Notification.MediaStyle()
                        .setMediaSession(session == null ? null : session.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 2));
        if (coverBitmap != null) builder.setLargeIcon(coverBitmap);
        return builder.build();
    }
}
