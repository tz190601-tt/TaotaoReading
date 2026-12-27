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
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.browse.MediaBrowser;
import android.media.MediaMetadataRetriever;
import android.media.audiofx.Equalizer;
import android.service.media.MediaBrowserService;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;

import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;

import com.taotao.wanxiang.MainActivity;
import com.taotao.wanxiang.ui.PageKeys;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.GuardedFetch;
import com.taotao.wanxiang.util.Prefs;
import com.taotao.wanxiang.util.UiCopy;
import com.taotao.wanxiang.video.GuardedHttpDataSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Collections;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public class MusicPlaybackService extends MediaBrowserService {

    static final String ACTION_LIBRARY_SEARCH = "com.taotao.wanxiang.music.LIBRARY_SEARCH";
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
    public static final String ACTION_APPLY_FX = "com.taotao.wanxiang.music.APPLY_FX";
    public static final String ACTION_PLAY_MEDIA_ID = "com.taotao.wanxiang.music.PLAY_MEDIA_ID";
    public static final String ACTION_QUEUE_MOVE = "com.taotao.wanxiang.music.QUEUE_MOVE";
    public static final String ACTION_QUEUE_REMOVE = "com.taotao.wanxiang.music.QUEUE_REMOVE";
    public static final String ACTION_QUEUE_TO_NEXT = "com.taotao.wanxiang.music.QUEUE_TO_NEXT";

    public static final String EXTRA_TRACK_IDS = "track_ids";
    public static final String EXTRA_INDEX = "index";
    public static final String EXTRA_POSITION = "position";
    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_SLEEP_MINUTES = "sleep_minutes";
    public static final String EXTRA_TRACK_ID = "track_id";
    public static final String EXTRA_SOURCE_ID = "source_id";
    public static final String EXTRA_MEDIA_ID = "media_id";
    public static final String EXTRA_DELTA = "delta";
    public static final String EXTRA_CMD_TOKEN = "cmd_token";

    private static String cachedCommandToken;

    public static synchronized String commandToken(Context ctx) {
        if (cachedCommandToken != null) return cachedCommandToken;
        String token = Prefs.getString(ctx, "music_cmd_token", "");
        if (token == null || token.isEmpty()) {
            token = java.util.UUID.randomUUID().toString();
            Prefs.putString(ctx, "music_cmd_token", token);
        }
        cachedCommandToken = token;
        return token;
    }

    private static final String CHANNEL_ID = "music_playback";
    private static final int NOTIFICATION_ID = 4201;

    private ExoPlayer player;
    private ExoPlayer altPlayer;
    private Equalizer equalizer;
    private Equalizer altEqualizer;
    private float mainGain = 1f;
    private float altGain = 1f;
    private float fadeGainOut = 1f;
    private ExoPlayer fadingOutPlayer;
    private final PlaybackFx.CrossfadeMachine crossfade =
            new PlaybackFx.CrossfadeMachine();
    private MusicTrack preloadTrack;
    private String preloadLyricsUrl = "";
    private long preloadExpiresAtMs;
    private boolean preloadRefreshed;
    private String lastResolvedUrl = "";
    private volatile long preloadGeneration;
    private long queueGeneration;
    private final PlaybackRequest requestState = new PlaybackRequest();
    private long fadeLastTickElapsed;
    private int crossfadeSec;
    private float speedRate = 1f;
    private float pitchRate = 1f;
    private boolean replayGainEnabled = true;
    private boolean eqEnabled;
    private int eqPreset = -1;
    private MediaSession session;
    private MusicDao dao;
    private final MusicLogic.QueueState queue = new MusicLogic.QueueState();
    private final List<MusicTrack> queueTracks = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private static final Executor QUEUE_IO = Executors.newSingleThreadExecutor();
    private static java.lang.ref.WeakReference<MusicPlaybackService> active =
            new java.lang.ref.WeakReference<>(null);
    private final java.util.Set<Long> removedIds = new java.util.HashSet<>();
    private final QueueRevision revision = new QueueRevision();
    private long seenCatalog = MusicDao.catalogVersion();
    private boolean refreshingMetadata;
    private long ownershipGeneration;
    private boolean userPaused;
    private boolean restored;
    private boolean restoreInFlight;
    private int queueBuildInFlight;
    private final List<long[]> pendingInserts = new ArrayList<>();
    private String fadePreviousLyricsUrl = "";
    private boolean foregroundStarted;
    private int lastStartId;
    private volatile boolean destroyed;
    private int resolveRetry;
    private String preloadLastUrl = "";
    private long pendingSeekMs = -1;
    private int skipStreak;
    private long sleepAtElapsed = -1;
    private boolean sleepAtTrackEnd;
    private Bitmap coverBitmap;
    private String coverKey = "";
    private long lastQueueSignature = Long.MIN_VALUE;
    private long lastStateQueueSignature = Long.MIN_VALUE;
    private String lastMetadataSignature;
    private String lastPlaybackSignature;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (sleepAtElapsed > 0) {
                long remaining = sleepAtElapsed - SystemClock.elapsedRealtime();
                if (remaining <= 0) {
                    sleepAtElapsed = -1;
                    MusicPlayer.state().sleepRemainingMs = -1;
                    pauseInternal();
                } else {
                    MusicPlayer.state().sleepRemainingMs = remaining;
                }
            }
            syncState();
            MusicPlayer.State state = MusicPlayer.state();
            handler.postDelayed(this, MusicLogic.tickDelayMs(
                    state.playing, state.buffering,
                    sleepAtElapsed > 0 || sleepAtTrackEnd));
        }
    };

    private final Runnable saveTick = new Runnable() {
        @Override
        public void run() {
            if (player != null && player.isPlaying()) saveState();
            handler.postDelayed(this, 10000);
        }
    };

    private final Runnable fadeRamp = new Runnable() {
        @Override
        public void run() {
            if (crossfade.state != PlaybackFx.CrossfadeMachine.FADING) return;
            long now = SystemClock.elapsedRealtime();
            long delta = Math.max(0, now - fadeLastTickElapsed);
            fadeLastTickElapsed = now;
            boolean done = crossfade.advanceFade(delta);
            applyVolumes();
            if (done) {
                finishFade();
            } else {
                handler.postDelayed(this, 50);
            }
        }
    };

    private final Runnable crossfadeCheck = new Runnable() {
        @Override
        public void run() {
            maybeCrossfade();
            long delay = crossfadeSec > 0 ? 1000 : 5000;
            if (crossfadeSec > 0 && player != null && player.isPlaying()
                    && !userPaused && player.getDuration() > 0) {
                long remaining = player.getDuration()
                        - player.getCurrentPosition();
                if (remaining <= (crossfadeSec + 25L) * 1000L) delay = 200;
            }
            handler.postDelayed(this, delay);
        }
    };

    private final AudioOwnership.Listener ownershipListener = newOwner -> {
        if (newOwner != AudioOwnership.OWNER_MUSIC) {
            handler.post(() -> {
                if (!destroyed && !AudioOwnership.isCurrent(AudioOwnership.OWNER_MUSIC, ownershipGeneration)
                        && (playingRequested()
                        || crossfade.isFading())) {
                    pauseInternal();
                }
            });
        }
    };

    private final BroadcastReceiver noisyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                pauseInternal();
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        active = new java.lang.ref.WeakReference<>(this);
        dao = new MusicDao(this);
        createChannel();
        readFxSettings();
        player = createPlayer(true);
        altPlayer = createPlayer(false);
        equalizer = createEqualizer(player);
        altEqualizer = createEqualizer(altPlayer);
        probeEqualizer();
        applyFxToPlayers(true);
        AudioOwnership.addListener(ownershipListener);
        session = new MediaSession(this, "TaotaoWanxiangMusic");
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                playInternal();
            }

            @Override
            public void onPause() {
                pauseInternal();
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

            @Override
            public void onSkipToQueueItem(long id) {
                if (id >= 0 && id < queueTracks.size()) {
                    jumpInternal((int) id);
                }
            }

            @Override
            public void onPlayFromMediaId(String mediaId, Bundle extras) {
                playFromMediaIdInternal(mediaId);
            }

            @Override
            public void onPrepareFromMediaId(String mediaId, Bundle extras) {
                playFromMediaIdInternal(mediaId);
            }

            @Override
            public void onPlayFromSearch(String query, Bundle extras) {
                playFromSearchInternal(query);
            }

            @Override
            public boolean onMediaButtonEvent(Intent mediaButtonIntent) {
                return handleMediaButton(mediaButtonIntent);
            }
        });
        setSessionToken(session.getSessionToken());
        session.setActive(true);
        registerReceiver(noisyReceiver,
                new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        handler.post(tick);
        handler.postDelayed(saveTick, 10000);
        handler.postDelayed(crossfadeCheck, 1000);
        restoreSnapshot();
    }


    private AudioAttributes musicAttributes() {
        return new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build();
    }

    @OptIn(markerClass = UnstableApi.class)
    private ExoPlayer createPlayer(boolean handleFocus) {
        ExoPlayer created = new ExoPlayer.Builder(this).build();
        created.setAudioAttributes(musicAttributes(), handleFocus);
        try {
            AudioManager manager = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (manager != null) {
                int sessionId = manager.generateAudioSessionId();
                if (sessionId > 0) created.setAudioSessionId(sessionId);
            }
        } catch (Exception ignored) {
        }
        created.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                handlePlayerState(created, state);
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                if (created == player) {
                    syncState();
                    updateNotification();
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                onPlayerFailed(created, error);
            }
        });
        return created;
    }

    @OptIn(markerClass = UnstableApi.class)
    private Equalizer createEqualizer(ExoPlayer target) {
        try {
            int sessionId = target.getAudioSessionId();
            if (sessionId <= 0) return null;
            Equalizer created = new Equalizer(0, sessionId);
            created.setEnabled(false);
            return created;
        } catch (Exception e) {
            return null;
        }
    }

    private void probeEqualizer() {
        MusicPlayer.State state = MusicPlayer.state();
        if (equalizer == null) {
            state.eqSupported = false;
            state.eqBandFreqHz = new int[0];
            state.eqBandLevelsMb = new int[0];
            state.eqPresets = new String[0];
            return;
        }
        try {
            int bands = equalizer.getNumberOfBands();
            if (bands <= 0) throw new IllegalStateException("no bands");
            int[] freq = new int[bands];
            int[] levels = new int[bands];
            for (int i = 0; i < bands; i++) {
                freq[i] = equalizer.getCenterFreq((short) i) / 1000;
                levels[i] = equalizer.getBandLevel((short) i);
            }
            short[] range = equalizer.getBandLevelRange();
            int presets = equalizer.getNumberOfPresets();
            String[] names = new String[Math.max(0, presets)];
            for (int i = 0; i < names.length; i++) {
                String name = equalizer.getPresetName((short) i);
                names[i] = name == null || name.isEmpty() ? "预设" : name;
            }
            state.eqSupported = true;
            state.eqBandFreqHz = freq;
            state.eqBandLevelsMb = levels;
            state.eqMinMb = range != null && range.length > 0 ? range[0] : -1500;
            state.eqMaxMb = range != null && range.length > 1 ? range[1] : 1500;
            state.eqPresets = names;
        } catch (Exception e) {
            state.eqSupported = false;
            state.eqBandFreqHz = new int[0];
            state.eqBandLevelsMb = new int[0];
            state.eqPresets = new String[0];
        }
    }

    private void readFxSettings() {
        crossfadeSec = PlaybackFx.clampCrossfadeSec(
                Prefs.getInt(this, PlaybackFx.PREF_CROSSFADE_SEC, 0));
        speedRate = PlaybackFx.rateFromX100(
                Prefs.getInt(this, PlaybackFx.PREF_SPEED_X100, 100));
        pitchRate = PlaybackFx.rateFromX100(
                Prefs.getInt(this, PlaybackFx.PREF_PITCH_X100, 100));
        replayGainEnabled = Prefs.getBool(this, PlaybackFx.PREF_RG_ENABLED, true);
        eqEnabled = Prefs.getBool(this, PlaybackFx.PREF_EQ_ENABLED, false);
        eqPreset = Prefs.getInt(this, PlaybackFx.PREF_EQ_PRESET, -1);
    }

    private float gainFor(MusicTrack track) {
        if (track == null) return 1f;
        return PlaybackFx.gainLinear(replayGainEnabled, track.rgPresent,
                track.rgGainDb, track.rgPeak);
    }

    private void applyFxSettings() {
        int previousCrossfade = crossfadeSec;
        readFxSettings();
        if (crossfadeSec == 0 && previousCrossfade != 0) {
            if (crossfade.isFading()) finishFade();
            else cancelCrossfade();
        }
        mainGain = gainFor(currentTrack());
        if (preloadTrack != null) altGain = gainFor(preloadTrack);
        applyFxToPlayers(true);
        applyVolumes();
        syncState();
    }

    private void applyFxToPlayers(boolean savePresetLevels) {
        PlaybackParameters params = new PlaybackParameters(speedRate, pitchRate);
        if (player != null) player.setPlaybackParameters(params);
        if (altPlayer != null) altPlayer.setPlaybackParameters(params);
        applyEqualizer(equalizer, savePresetLevels);
        applyEqualizer(altEqualizer, false);
    }

    private void applyEqualizer(Equalizer target, boolean savePresetLevels) {
        if (target == null) return;
        try {
            if (!eqEnabled) {
                target.setEnabled(false);
                return;
            }
            int bands = target.getNumberOfBands();
            if (eqPreset >= 0 && eqPreset < target.getNumberOfPresets()) {
                target.usePreset((short) eqPreset);
            } else {
                int[] levels = parseEqBands(bands);
                short[] range = target.getBandLevelRange();
                int min = range != null && range.length > 0 ? range[0] : -1500;
                int max = range != null && range.length > 1 ? range[1] : 1500;
                for (int i = 0; i < bands; i++) {
                    int level = Math.max(min, Math.min(max, levels[i]));
                    target.setBandLevel((short) i, (short) level);
                }
            }
            target.setEnabled(true);
            if (savePresetLevels) {
                int[] levels = new int[bands];
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < bands; i++) {
                    levels[i] = target.getBandLevel((short) i);
                    if (i > 0) sb.append(',');
                    sb.append(levels[i]);
                }
                MusicPlayer.state().eqBandLevelsMb = levels;
                Prefs.putString(this, PlaybackFx.PREF_EQ_BANDS, sb.toString());
            }
        } catch (Exception ignored) {
        }
    }

    private int[] parseEqBands(int bands) {
        int[] levels = new int[bands];
        String raw = Prefs.getString(this, PlaybackFx.PREF_EQ_BANDS, "");
        if (raw == null || raw.isEmpty()) return levels;
        String[] parts = raw.split(",");
        for (int i = 0; i < Math.min(bands, parts.length); i++) {
            try {
                levels[i] = Integer.parseInt(parts[i].trim());
            } catch (Exception ignored) {
            }
        }
        return levels;
    }

    private void applyVolumes() {
        if (player == null) return;
        if (crossfade.isFading() && fadingOutPlayer != null) {
            long elapsed = crossfade.fadeElapsedMs;
            long duration = crossfade.fadeDurationMs;
            player.setVolume(mainGain
                    * PlaybackFx.fadeInFactor(elapsed, duration));
            fadingOutPlayer.setVolume(fadeGainOut
                    * PlaybackFx.fadeOutFactor(elapsed, duration));
        } else {
            player.setVolume(mainGain);
        }
    }

    private void handlePlayerState(ExoPlayer owner, int state) {
        if (owner == fadingOutPlayer && crossfade.isFading()) {
            if (state == Player.STATE_ENDED) {
                crossfade.onOutgoingEnded();
                finishFade();
            }
            return;
        }
        if (owner == altPlayer && !crossfade.isFading()) {
            if (state == Player.STATE_READY) {
                markAvailable(preloadTrack);
                if (crossfade.state
                        == PlaybackFx.CrossfadeMachine.PRELOADING) {
                    crossfade.onPreloadReady(crossfade.targetIndex,
                            crossfade.targetTrackId);
                }
            }
            return;
        }
        if (owner == player) {
            if (state == Player.STATE_READY) {
                markAvailable(currentTrack());
                applyPendingSeek();
            }
            if (state == Player.STATE_ENDED && !crossfade.isFading()) {
                onTrackEnded();
            } else if (state == Player.STATE_ENDED && crossfade.isFading()) {
                finishFade();
                onTrackEnded();
            }
            syncState();
        }
    }

    private void onPlayerFailed(ExoPlayer owner, PlaybackException error) {
        if (owner == fadingOutPlayer && crossfade.isFading()) {
            crossfade.onOutgoingEnded();
            finishFade();
            return;
        }
        if (owner == player && crossfade.isFading()) {
            abortFadeIncomingError(error);
            return;
        }
        if (owner == altPlayer
                && (crossfade.state == PlaybackFx.CrossfadeMachine.PRELOADING
                        || crossfade.state
                                == PlaybackFx.CrossfadeMachine.READY)) {
            preloadFailed();
            return;
        }
        if (owner == player) onPlaybackError(error);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        lastStartId = startId;
        String action = intent == null ? null : intent.getAction();
        if (action == null) return START_STICKY;
        if (!commandToken(this).equals(intent.getStringExtra(EXTRA_CMD_TOKEN))) {
            if (!foregroundStarted) {
                ensureForeground();
                stopLatestStart();
            }
            return START_NOT_STICKY;
        }
        if (!ACTION_RESTORE.equals(action)
                && !ACTION_APPLY_FX.equals(action)) ensureForeground();
        switch (action) {
            case ACTION_LIBRARY_SEARCH:
                playFromSearchInternal(intent.getStringExtra(android.app.SearchManager.QUERY));
                break;
            case ACTION_PLAY_QUEUE: {
                long[] ids = intent.getLongArrayExtra(EXTRA_TRACK_IDS);
                int index = intent.getIntExtra(EXTRA_INDEX, 0);
                if (ids != null && ids.length > 0) {
                    List<Long> list = new ArrayList<>();
                    for (long id : ids) list.add(id);
                    setQueueAndPlay(list, index,
                            intent.getLongExtra(EXTRA_POSITION, 0));
                }
                break;
            }
            case ACTION_TOGGLE:
                if (playingRequested()) {
                    pauseInternal();
                } else {
                    playInternal();
                }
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
                cancelCrossfade();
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
                    MusicPlayer.state().sleepRemainingMs = -1;
                } else {
                    sleepAtElapsed = -1;
                    sleepAtTrackEnd = false;
                    MusicPlayer.state().sleepRemainingMs = -1;
                }
                if (minutes > 0) {
                    MusicPlayer.state().sleepRemainingMs = minutes * 60000L;
                }
                MusicPlayer.state().sleepAtTrackEnd = sleepAtTrackEnd;
                syncState();
                break;
            }
            case ACTION_INSERT_NEXT:
                insertTrack(intent.getLongExtra(EXTRA_TRACK_ID, -1), true);
                break;
            case ACTION_APPEND:
                insertTrack(intent.getLongExtra(EXTRA_TRACK_ID, -1), false);
                break;
            case ACTION_QUEUE_MOVE:
                editQueue(intent.getIntExtra(EXTRA_INDEX, -1),
                        intent.getIntExtra(EXTRA_DELTA, 0), 0);
                break;
            case ACTION_QUEUE_REMOVE:
                editQueue(intent.getIntExtra(EXTRA_INDEX, -1), 0, 1);
                break;
            case ACTION_QUEUE_TO_NEXT:
                editQueue(intent.getIntExtra(EXTRA_INDEX, -1), 0, 2);
                break;
            case ACTION_PAUSE_EXTERNAL:
                pauseInternal();
                break;
            case ACTION_APPLY_FX:
                applyFxSettings();
                break;
            case ACTION_PAUSE_SOURCE: {
                MusicTrack cur = currentTrack();
                String sid = intent.getStringExtra(EXTRA_SOURCE_ID);
                if (cur != null && cur.isOnline() && sid != null
                        && sid.equals(cur.sourceId)) {
                    pauseInternal();
                }
                break;
            }
            case ACTION_PLAY_MEDIA_ID:
                playFromMediaIdInternal(intent.getStringExtra(EXTRA_MEDIA_ID));
                break;
            case ACTION_RESTORE:
                if (!restored) restoreSnapshot();
                syncState();
                break;
            default:
                break;
        }
        if (ACTION_STOP.equals(action) || exitIfIdleNoQueue()) {
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    private boolean exitIfIdleNoQueue() {
        if (destroyed || !queueTracks.isEmpty()
                || queueBuildInFlight > 0 || restoreInFlight) {
            return false;
        }
        coverKey = "";
        coverBitmap = null;
        lastQueueSignature = Long.MIN_VALUE;
        updateSession();
        return stopLatestStart();
    }

    private boolean stopLatestStart() {
        if (lastStartId > 0 && !stopSelfResult(lastStartId)) return false;
        lastStartId = 0;
        if (foregroundStarted) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            foregroundStarted = false;
        }
        return true;
    }

    @Override
    public void onDestroy() {
        if (active.get() == this) active.clear();
        listening.update(this, false);
        destroyed = true;
        saveState();
        handler.removeCallbacks(tick);
        handler.removeCallbacks(saveTick);
        handler.removeCallbacks(crossfadeCheck);
        handler.removeCallbacks(fadeRamp);
        AudioOwnership.removeListener(ownershipListener);
        try {
            unregisterReceiver(noisyReceiver);
        } catch (Exception ignored) {
        }
        if (session != null) {
            session.setActive(false);
            session.release();
        }
        if (equalizer != null) equalizer.release();
        if (altEqualizer != null) altEqualizer.release();
        if (altPlayer != null && altPlayer != player) altPlayer.release();
        if (player != null) player.release();
        MusicPlayer.State state = MusicPlayer.state();
        state.current = null;
        state.playing = false;
        state.buffering = false;
        state.error = "";
        state.lyricsUrl = "";
        state.queueSize = 0;
        state.queueIndex = -1;
        state.queueTracks = new ArrayList<>();
        MusicPlayer.notifyChanged();
        super.onDestroy();
    }

    private void restoreSnapshot() {
        restored = true;
        restoreInFlight = true;
        final long request = queueGeneration;
        QUEUE_IO.execute(() -> {
            try {
                MusicDao.QueueSnapshot snap = dao.loadQueue();
                if (snap.trackIds.isEmpty()) {
                    App.onMain(() -> finishRestore(request));
                    return;
                }
                restoreTracks(snap, request);
            } catch (Exception e) {
                App.onMain(() -> finishRestore(request));
            }
        });
    }

    private void finishRestore(long request) {
        restoreInFlight = false;
        if (destroyed) return;
        drainPendingInserts();
        exitIfIdleNoQueue();
    }

    private void drainPendingInserts() {
        if (destroyed || restoreInFlight || pendingInserts.isEmpty()) return;
        if (queueTracks.isEmpty()) {
            if (queueBuildInFlight > 0) return;
            List<Long> ids = new ArrayList<>();
            for (long[] pending : pendingInserts) ids.add(pending[0]);
            pendingInserts.clear();
            setQueueAndPlay(ids, 0);
            return;
        }
        final List<long[]> replay = new ArrayList<>(pendingInserts);
        pendingInserts.clear();
        final long request = queueGeneration;
        queueBuildInFlight++;
        QUEUE_IO.execute(() -> {
            List<MusicTrack> tracks = new ArrayList<>();
            List<Long> requested = new ArrayList<>();
            for (long[] pending : replay) requested.add(pending[0]);
            java.util.Map<Long, MusicTrack> loaded;
            try {
                loaded = dao.trackMap(requested);
            } catch (RuntimeException e) {
                loaded = Collections.emptyMap();
            }
            for (Long id : requested) tracks.add(loaded.get(id));
            App.onMain(() -> {
                queueBuildInFlight--;
                if (destroyed || request != queueGeneration
                        || queueTracks.isEmpty()) {
                    drainPendingInserts();
                    exitIfIdleNoQueue();
                    return;
                }
                if (crossfade.isFading()) finishFade();
                else cancelCrossfade();
                boolean changed = false;
                for (int i = 0; i < replay.size(); i++) {
                    MusicTrack track = tracks.get(i);
                    if (track == null || removedIds.contains(track.id)) continue;
                    int at = replay.get(i)[1] == 1
                            ? queue.insertNext(track.id)
                            : queue.append(track.id);
                    if (at < 0 || at > queueTracks.size()) continue;
                    queueTracks.add(at, track);
                    revision.orderChanged();
                    changed = true;
                }
                if (changed) {
                    saveState();
                    syncState();
                }
                drainPendingInserts();
                exitIfIdleNoQueue();
            });
        });
    }

    private void restoreTracks(MusicDao.QueueSnapshot snap, long request) {
        List<MusicTrack> tracks = new ArrayList<>();
        List<Long> ids = new ArrayList<>();
        List<Long> entries = new ArrayList<>();
        int index = 0;
        try {
            java.util.Map<Long, MusicTrack> loaded = dao.trackMap(snap.trackIds);
            for (int i = 0; i < snap.trackIds.size(); i++) {
                MusicTrack t = loaded.get(snap.trackIds.get(i));
                if (t == null) continue;
                if (i < snap.entryIds.size()
                        && snap.entryIds.get(i) == snap.currentEntryId) {
                    index = tracks.size();
                }
                tracks.add(t);
                ids.add(t.id);
                entries.add(i < snap.entryIds.size() ? snap.entryIds.get(i) : -1L);
            }
        } catch (Exception e) {
            App.onMain(() -> finishRestore(request));
            return;
        }
        if (tracks.isEmpty()) {
            App.onMain(() -> finishRestore(request));
            return;
        }
        final int startIndex = index;
        App.onMain(() -> {
            if (destroyed || request != queueGeneration
                    || !queueTracks.isEmpty()) {
                finishRestore(request);
                return;
            }
            if (!Collections.disjoint(removedIds, ids)) {
                restoreSnapshot();
                return;
            }
            queueTracks.clear();
            queueTracks.addAll(tracks);
            queue.setQueue(entries, ids, startIndex);
            revision.orderChanged();
            queue.mode = snap.mode;
            userPaused = true;
            prepareCurrent(entries.get(startIndex) == snap.currentEntryId
                    ? snap.positionMs : 0, false);
            syncState();
            finishRestore(request);
        });
    }

    private void setQueueAndPlay(List<Long> trackIds, int startIndex) {
        setQueueAndPlay(trackIds, startIndex, 0);
    }

    private void setQueueAndPlay(List<Long> trackIds, int startIndex,
                                 long positionMs) {
        queueBuildInFlight++;
        final long gen = ++queueGeneration;
        QUEUE_IO.execute(() -> {
            List<MusicTrack> tracks = new ArrayList<>();
            List<Long> ids = new ArrayList<>();
            int index = 0;
            java.util.Map<Long, MusicTrack> loaded;
            try {
                loaded = dao.trackMap(trackIds);
            } catch (RuntimeException e) {
                loaded = Collections.emptyMap();
            }
            for (int i = 0; i < trackIds.size(); i++) {
                MusicTrack t = loaded.get(trackIds.get(i));
                if (t == null) continue;
                if (i == startIndex) index = tracks.size();
                tracks.add(t);
                ids.add(t.id);
            }
            if (tracks.isEmpty()) {
                App.onMain(() -> {
                    queueBuildInFlight--;
                    if (destroyed) return;
                    drainPendingInserts();
                    exitIfIdleNoQueue();
                });
                return;
            }
            final int startAt = index;
            App.onMain(() -> {
                queueBuildInFlight--;
                if (destroyed) return;
                if (gen != queueGeneration) {
                    drainPendingInserts();
                    exitIfIdleNoQueue();
                    return;
                }
                if (!Collections.disjoint(removedIds, ids)) {
                    setQueueAndPlay(trackIds, startIndex, positionMs);
                    return;
                }
                int keepMode = queue.mode;
                queueTracks.clear();
                queueTracks.addAll(tracks);
                queue.setQueue(null, ids, startAt);
                revision.orderChanged();
                queue.mode = keepMode;
                if (keepMode == MusicLogic.MODE_SHUFFLE) queue.rebuildShuffle(new Random());
                resolveRetry = 0;
                skipStreak = 0;
                ownershipGeneration = AudioOwnership.claim(AudioOwnership.OWNER_MUSIC);
                userPaused = false;
                prepareCurrent(Math.max(0, positionMs), true);
                saveState(Math.max(0, positionMs));
                syncState();
                drainPendingInserts();
            });
        });
    }

    private void insertTrack(long trackId, boolean next) {
        if (trackId <= 0) return;
        if (restoreInFlight
                || (queueTracks.isEmpty() && queueBuildInFlight > 0)) {
            pendingInserts.add(new long[]{trackId, next ? 1 : 0});
            return;
        }
        if (queueTracks.isEmpty()) {
            List<Long> ids = new ArrayList<>();
            ids.add(trackId);
            setQueueAndPlay(ids, 0);
            return;
        }
        final long request = queueGeneration;
        queueBuildInFlight++;
        QUEUE_IO.execute(() -> {
            MusicTrack track = null;
            try {
                track = dao.trackById(trackId);
            } catch (Exception ignored) {
            }
            final MusicTrack loaded = track;
            App.onMain(() -> {
                queueBuildInFlight--;
                if (destroyed) return;
                if (loaded == null || removedIds.contains(trackId) || request != queueGeneration) {
                    drainPendingInserts();
                    exitIfIdleNoQueue();
                    return;
                }
                if (queueTracks.isEmpty()) {
                    List<Long> ids = new ArrayList<>();
                    ids.add(trackId);
                    setQueueAndPlay(ids, 0);
                    return;
                }
                if (crossfade.isFading()) finishFade();
                else cancelCrossfade();
                int at = next ? queue.insertNext(trackId) : queue.append(trackId);
                if (at < 0 || at > queueTracks.size()) {
                    exitIfIdleNoQueue();
                    return;
                }
                queueTracks.add(at, loaded);
                revision.orderChanged();
                saveState();
                syncState();
                drainPendingInserts();
            });
        });
    }

    static void changeLibrary(Runnable change) {
        QUEUE_IO.execute(change);
    }

    static void onTrackRemoved(long id) {
        MusicPlaybackService service = active.get();
        if (service == null || service.destroyed) return;
        service.removedIds.add(id);
        service.pendingInserts.removeIf(item -> item[0] == id);
        if (!service.queue.trackIds.contains(id)) return;
        if (service.crossfade.isFading()) service.finishFade();
        boolean playing = service.playingRequested();
        boolean current = service.queue.removeTrack(id);
        service.queueTracks.removeIf(track -> track.id == id);
        service.finishQueueEdit(current, playing);
    }

    static void onTrackRestored(MusicTrack track, List<Long> previous) {
        MusicPlaybackService service = active.get();
        if (service == null || service.destroyed) return;
        service.removedIds.remove(track.id);
        if (service.queueTracks.isEmpty() || !previous.contains(track.id)) return;
        if (service.crossfade.isFading()) service.finishFade();
        List<Integer> positions = service.queue.restoreTrack(track.id, previous);
        if (positions.isEmpty()) return;
        for (int index : positions) service.queueTracks.add(index, track);
        service.finishQueueEdit(false, false);
    }

    private void editQueue(int index, int delta, int op) {
        if (index < 0 || index >= queueTracks.size()) return;
        if (crossfade.isFading()) finishFade();
        if (index >= queueTracks.size()) return;
        boolean wasPlaying = playingRequested();
        boolean changed;
        int removed = -1;
        if (op == 1) {
            removed = queue.removeAt(index);
            changed = removed >= 0;
            if (changed) queueTracks.remove(index);
        } else if (op == 2) {
            int before = queue.currentIndex;
            changed = queue.moveToNext(index);
            if (changed) {
                int target = index < before ? before : before + 1;
                MusicTrack moved = queueTracks.remove(index);
                queueTracks.add(target, moved);
            }
        } else {
            changed = queue.move(index, delta);
            if (changed) {
                MusicTrack moved = queueTracks.remove(index);
                queueTracks.add(index + delta, moved);
            }
        }
        if (!changed) return;
        finishQueueEdit(removed == 1, wasPlaying);
    }

    private void finishQueueEdit(boolean removedCurrent, boolean wasPlaying) {
        revision.orderChanged();
        if (!crossfade.isFading()) cancelCrossfade();
        if (removedCurrent) {
            resolveRetry = 0;
            skipStreak = 0;
            if (queueTracks.isEmpty()) {
                if (player != null) {
                    player.stop();
                    player.clearMediaItems();
                }
                userPaused = true;
                queueGeneration++;
                requestState.cancel();
                sleepAtElapsed = -1;
                sleepAtTrackEnd = false;
                restoreInFlight = false;
                pendingInserts.clear();
                clearPlaybackState();
                AudioOwnership.release(AudioOwnership.OWNER_MUSIC);
                clearSavedQueue();
                updateSession();
                MusicPlayer.notifyChanged();
                stopLatestStart();
                return;
            }
            prepareCurrent(0, wasPlaying && !userPaused);
            saveState(0);
        } else {
            saveState();
        }
        syncState();
        updateNotification();
    }

    private MusicTrack currentTrack() {
        if (queue.currentIndex < 0 || queue.currentIndex >= queueTracks.size()) return null;
        return queueTracks.get(queue.currentIndex);
    }

    private void prepareCurrent(long positionMs, boolean autoplay) {
        requestState.cancel();
        pendingSeekMs = -1;
        cancelCrossfade();
        MusicTrack track = currentTrack();
        if (track == null) return;
        MusicPlayer.state().error = "";
        MusicPlayer.state().lyricsUrl = "";
        if (track.isOnline()) {
            if (player != null) {
                player.setPlayWhenReady(false);
                player.pause();
                player.stop();
                player.clearMediaItems();
            }
            resolveAndPrepare(track, positionMs, autoplay, false);
        } else {
            prepareUri(track, track.uri, positionMs, autoplay, null);
        }
        loadCover(track);
        syncState();
    }

    @OptIn(markerClass = UnstableApi.class)
    private void resolveAndPrepare(MusicTrack track, long positionMs,
                                   boolean autoplay, boolean clearCache) {
        final long prepGen = requestState.begin(positionMs, autoplay);
        final boolean retry = resolveRetry > 0;
        final String failedUrl = retry ? lastResolvedUrl : "";
        final long trackId = track.id;
        final String cacheKey = track.sourceKey != null
                && !track.sourceKey.isEmpty() ? track.sourceKey
                : lastResolvedUrl;
        MusicPlayer.state().buffering = true;
        syncState();
        App.interactive(() -> {
            if (destroyed || !requestState.complete(prepGen)) return;
            MusicPlayer.state().buffering = false;
            MusicPlayer.state().error = "任务繁忙，请稍后重试";
            syncState();
            updateNotification();
        }).execute(() -> {
            try {
                if (clearCache && cacheKey != null && !cacheKey.isEmpty()) {
                    try {
                        MusicCache.removeResource(this, cacheKey);
                    } catch (Exception ignored) {
                    }
                }
                MusicSource source = dao.sourceById(track.sourceId);
                if (source == null || !source.enabled) {
                    throw new IllegalStateException("音乐源已禁用或删除");
                }
                MusicSourceParser.PlayResult result = MusicProvider.resolve(
                        source, track, retry, failedUrl);
                MusicSource fresh = dao.sourceById(track.sourceId);
                if (fresh == null || !fresh.enabled) {
                    throw new IllegalStateException("音乐源已禁用或删除");
                }
                App.onMain(() -> {
                    if (destroyed || !requestState.complete(prepGen)) return;
                    MusicTrack current = currentTrack();
                    if (current == null || current.id != trackId) return;
                    boolean mayPlay = requestState.wantsPlay() && !userPaused
                            && AudioOwnership.isCurrent(AudioOwnership.OWNER_MUSIC, ownershipGeneration);
                    lastResolvedUrl = result.url;
                    if (!result.playKind.isEmpty() && !result.playKind.equals(current.playKind)) {
                        current.playKind = result.playKind;
                        revision.metadataChanged();
                        MusicTrack saved = current.copy();
                        App.io().execute(() -> dao.rememberKind(saved));
                    }
                    MusicPlayer.state().lyricsUrl = result.lyricsUrl;
                    prepareUri(current, result.url, pendingSeekMs >= 0 ? pendingSeekMs : positionMs,
                            mayPlay, fresh);
                });
            } catch (Exception e) {
                App.onMain(() -> {
                    if (destroyed || !requestState.complete(prepGen)) return;
                    MusicTrack current = currentTrack();
                    if (current == null || current.id != trackId) return;
                    MusicPlayer.state().buffering = false;
                    MusicPlayer.state().error = UiCopy.fail("播放", e);
                    if (isDeterministicResolveFailure(e)) {
                        markUnavailable(current);
                    }
                    syncState();
                    updateNotification();
                    if (requestState.wantsPlay() && !userPaused
                            && AudioOwnership.isCurrent(AudioOwnership.OWNER_MUSIC, ownershipGeneration)) {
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

    @OptIn(markerClass = UnstableApi.class)
    private void prepareUri(MusicTrack track, String uri, long positionMs,
                            boolean autoplay, MusicSource source) {
        boolean preview = track != null && MusicV3.isPreview(track.playKind);
        if (preview || uri == null || uri.isEmpty()) {
            if (player != null) {
                player.setPlayWhenReady(false);
                player.pause();
                player.stop();
                player.clearMediaItems();
            }
            MusicPlayer.state().buffering = false;
            MusicPlayer.state().error = preview ? "仅提供试听，请换个来源" : "音频地址为空";
            if (track != null && !track.isOnline()) {
                markUnavailable(track);
            }
            syncState();
            updateNotification();
            if (autoplay && !userPaused) {
                skipStreak++;
                if (skipStreak < Math.max(1, queueTracks.size())
                        && queue.nextIndex(true) >= 0
                        && queue.nextIndex(true) != queue.currentIndex) {
                    nextInternal(true);
                } else {
                    pauseInternal();
                }
            }
            return;
        }
        DataSource.Factory guarded = new GuardedHttpDataSource.Factory(null,
                source == null ? null
                        : u -> MusicLogic.hostAllowed(u, source.baseUrl,
                                source.mediaHosts));
        DataSource.Factory factory = dataSourceFactory(track, guarded, source);
        MediaItem item = mediaItemFor(track, uri);
        mainGain = gainFor(track);
        player.setMediaSource(mediaSourceFor(factory, item, uri));
        player.setPlaybackParameters(
                new PlaybackParameters(speedRate, pitchRate));
        player.setVolume(mainGain);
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


    @OptIn(markerClass = UnstableApi.class)
    private DataSource.Factory dataSourceFactory(MusicTrack track,
                                                 DataSource.Factory guarded,
                                                 MusicSource source) {
        if (source == null || track == null || !track.isOnline()) {
            return new DefaultDataSource.Factory(this, guarded);
        }
        return MusicCache.factory(this, guarded);
    }

    @OptIn(markerClass = UnstableApi.class)
    private static MediaSource mediaSourceFor(DataSource.Factory factory,
                                              MediaItem item, String uri) {
        if (MusicLogic.isHlsUri(uri)) {
            return new HlsMediaSource.Factory(factory).createMediaSource(item);
        }
        return new ProgressiveMediaSource.Factory(factory)
                .createMediaSource(item);
    }

    @OptIn(markerClass = UnstableApi.class)
    private static MediaItem mediaItemFor(MusicTrack track, String uri) {
        MediaItem.Builder builder = new MediaItem.Builder()
                .setUri(Uri.parse(uri));
        if (track != null && track.isOnline()
                && track.sourceKey != null && !track.sourceKey.isEmpty()) {
            builder.setCustomCacheKey(track.sourceKey);
        }
        return builder.build();
    }

    private boolean playingRequested() {
        if (userPaused) return false;
        if (requestState.resolving()) return requestState.wantsPlay();
        return player != null && player.getPlayWhenReady()
                && player.getPlaybackState() != Player.STATE_ENDED
                && player.getPlaybackState() != Player.STATE_IDLE;
    }

    private void playInternal() {
        MusicTrack track = currentTrack();
        if (track == null) return;
        resolveRetry = 0;
        ownershipGeneration = AudioOwnership.claim(AudioOwnership.OWNER_MUSIC);
        userPaused = false;
        if (requestState.resolving()) {
            requestState.setPlaying(true);
            syncState();
            updateNotification();
            return;
        }
        if (crossfade.state
                == PlaybackFx.CrossfadeMachine.FADING_PAUSED) {
            crossfade.onResume();
            if (fadingOutPlayer != null) {
                fadingOutPlayer.setPlayWhenReady(true);
                fadingOutPlayer.play();
            }
            player.setPlayWhenReady(true);
            player.play();
            fadeLastTickElapsed = SystemClock.elapsedRealtime();
            handler.removeCallbacks(fadeRamp);
            handler.postDelayed(fadeRamp, 50);
            syncState();
            updateNotification();
            return;
        }
        if (player.getPlaybackState() == Player.STATE_ENDED) {
            prepareCurrent(0, true);
        } else if (player.getPlaybackState() == Player.STATE_IDLE) {
            prepareCurrent(pendingSeekMs >= 0 ? pendingSeekMs
                    : player.getCurrentPosition(), true);
        } else {
            player.setPlayWhenReady(true);
            player.play();
        }
        syncState();
        updateNotification();
    }

    private void pauseInternal() {
        userPaused = true;
        requestState.setPlaying(false);
        if (crossfade.isFading()) {
            crossfade.onPause();
            handler.removeCallbacks(fadeRamp);
            if (fadingOutPlayer != null) {
                fadingOutPlayer.setPlayWhenReady(false);
                fadingOutPlayer.pause();
            }
        } else if (crossfade.isBusy()) {
            cancelCrossfade();
        }
        if (player != null) {
            player.setPlayWhenReady(false);
            player.pause();
        }
        saveState();
        syncState();
        updateNotification();
    }

    private void nextInternal(boolean auto) {
        if (!auto) {
            cancelCrossfade();
            skipStreak = 0;
        }
        if (queue.moveNext(auto)) {
            resolveRetry = 0;
            ownershipGeneration = AudioOwnership.claim(AudioOwnership.OWNER_MUSIC);
            userPaused = false;
            prepareCurrent(0, true);
            saveState(0);
        } else if (auto) {
            pauseInternal();
        }
        syncState();
    }

    private void previousInternal() {
        cancelCrossfade();
        skipStreak = 0;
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
        cancelCrossfade();
        skipStreak = 0;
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
        if (crossfade.isFading()) finishFade();
        else if (crossfade.isBusy()
                || crossfade.state == PlaybackFx.CrossfadeMachine.FAILED) {
            cancelCrossfade();
        }
        long duration = player.getDuration();
        if (duration <= 0) {
            pendingSeekMs = Math.max(0, positionMs);
            if (player.getPlaybackState() == Player.STATE_READY) {
                applyPendingSeek();
            } else {
                saveState(pendingSeekMs);
                syncState();
            }
            return;
        }
        pendingSeekMs = -1;
        player.seekTo(Math.max(0, Math.min(positionMs, duration)));
        saveState();
        syncState();
    }

    private void applyPendingSeek() {
        if (player == null || pendingSeekMs < 0) return;
        long target = pendingSeekMs;
        pendingSeekMs = -1;
        long duration = player.getDuration();
        if (duration > 0) target = Math.min(target, duration);
        player.seekTo(Math.max(0, target));
        saveState(Math.max(0, target));
        syncState();
    }

    private void clearPlaybackState() {
        MusicPlayer.State state = MusicPlayer.state();
        state.current = null;
        state.playing = false;
        state.buffering = false;
        state.error = "";
        state.lyricsUrl = "";
        state.queueSize = 0;
        state.queueIndex = -1;
        state.queueTracks = new ArrayList<>();
        state.positionMs = 0;
        state.durationMs = 0;
        state.sleepRemainingMs = -1;
        state.sleepAtTrackEnd = false;
        lastStateQueueSignature = Long.MIN_VALUE;
        lastQueueSignature = Long.MIN_VALUE;
        coverKey = "";
        coverBitmap = null;
        fadePreviousLyricsUrl = "";
    }

    private void stopAndClearInternal() {
        queueGeneration++;
        requestState.cancel();
        pendingSeekMs = -1;
        cancelCrossfade();
        if (altPlayer != null && altPlayer != player) {
            altPlayer.stop();
            altPlayer.clearMediaItems();
        }
        if (player != null) {
            player.stop();
            player.clearMediaItems();
        }
        queueTracks.clear();
        queue.setQueue(null, new ArrayList<Long>(), -1);
        sleepAtElapsed = -1;
        sleepAtTrackEnd = false;
        restoreInFlight = false;
        pendingInserts.clear();
        clearPlaybackState();
        AudioOwnership.release(AudioOwnership.OWNER_MUSIC);
        clearSavedQueue();
        updateSession();
        MusicPlayer.notifyChanged();
        stopLatestStart();
    }

    private void onTrackEnded() {
        if (userPaused) {
            syncState();
            updateNotification();
            return;
        }
        if (sleepAtTrackEnd) {
            sleepAtTrackEnd = false;
            MusicPlayer.state().sleepAtTrackEnd = false;
            pauseInternal();
            return;
        }
        skipStreak = 0;
        nextInternal(true);
    }

    private void onPlaybackError(PlaybackException error) {
        MusicTrack track = currentTrack();
        if (track != null && track.isOnline() && resolveRetry < 1) {
            resolveRetry++;
            long pos = requestState.position(pendingSeekMs, player == null ? 0 : player.getCurrentPosition());
            if (player != null) {
                player.setPlayWhenReady(false);
                player.pause();
                player.stop();
                player.clearMediaItems();
            }
            resolveAndPrepare(track, pos, !userPaused, true);
            return;
        }
        if (track != null && isDeterministicPlaybackFailure(error)) {
            markUnavailable(track);
        }
        MusicPlayer.state().error = "播放失败";
        skipStreak++;
        if (!userPaused
                && skipStreak < Math.max(1, queueTracks.size())
                && queue.nextIndex(true) >= 0
                && queue.nextIndex(true) != queue.currentIndex) {
            nextInternal(true);
        } else {
            pauseInternal();
        }
        syncState();
    }

    private void markAvailable(MusicTrack track) {
        if (track == null || track.available) return;
        track.available = true;
        revision.metadataChanged();
        final long trackId = track.id;
        App.io().execute(() -> dao.setAvailable(trackId, true));
    }

    private void markUnavailable(MusicTrack track) {
        if (track == null) return;
        track.available = false;
        revision.metadataChanged();
        final long trackId = track.id;
        App.io().execute(() -> dao.setAvailable(trackId, false));
    }

    private static boolean isDeterministicPlaybackFailure(
            PlaybackException error) {
        if (error == null) return false;
        switch (error.errorCode) {
            case PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND:
            case PlaybackException.ERROR_CODE_IO_NO_PERMISSION:
            case PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED:
            case PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE:
            case PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED:
            case PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED:
            case PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED:
            case PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED:
            case PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES:
            case PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED:
            case PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED:
            case PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED:
                return true;
            default:
                return hasDeterministicCause(error);
        }
    }

    private static boolean isDeterministicResolveFailure(Throwable error) {
        for (Throwable cause = error; cause != null;
             cause = cause.getCause()) {
            if (cause instanceof java.io.FileNotFoundException) return true;
            String message = String.valueOf(cause);
            if (message.contains("源未提供播放端点")
                    || message.contains("播放地址不在源域名内")
                    || message.contains("请求地址不在源域名内")
                    || message.contains("源未返回可播地址或域名未声明")
                    || message.contains("播放地址已失效")
                    || message.contains("播放地址已过期且源无刷新接口，可换个来源")
                    || message.contains("（HTTP 404）")
                    || message.contains("（HTTP 410）")) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasDeterministicCause(Throwable error) {
        for (Throwable cause = error; cause != null;
             cause = cause.getCause()) {
            if (cause instanceof java.io.FileNotFoundException) return true;
            String message = String.valueOf(cause);
            if ((message.contains("HTTP 404")
                    || message.contains("HTTP 410")
                    || message.contains("（HTTP 404）")
                    || message.contains("（HTTP 410）"))) {
                return true;
            }
        }
        return false;
    }

    private void maybeCrossfade() {
        if (destroyed || crossfade.isFading()) return;
        MusicTrack track = currentTrack();
        if (track == null || player == null || !player.isPlaying()
                || userPaused) {
            return;
        }
        long duration = player.getDuration();
        if (duration <= 0) return;
        long remaining = (long) ((duration - player.getCurrentPosition())
                / speedRate);
        if (remaining < 0) return;
        int nextIndex = queue.nextIndex(true);
        if (!PlaybackFx.canCrossfade(queue.mode, crossfadeSec,
                sleepAtTrackEnd, nextIndex, queue.currentIndex)) {
            if (crossfade.isBusy()) cancelCrossfade();
            return;
        }
        if (crossfade.state == PlaybackFx.CrossfadeMachine.PRELOADING
                || crossfade.state == PlaybackFx.CrossfadeMachine.READY) {
            if (crossfade.targetIndex != nextIndex
                    || nextIndex >= queueTracks.size()
                    || crossfade.targetTrackId
                            != queueTracks.get(nextIndex).id) {
                cancelCrossfade();
                return;
            }
        }
        if (crossfade.state == PlaybackFx.CrossfadeMachine.IDLE
                && PlaybackFx.shouldPreload(remaining, crossfadeSec,
                        true, false)
                && nextIndex < queueTracks.size()) {
            MusicTrack next = queueTracks.get(nextIndex);
            if (MusicV3.isPreview(next.playKind)) return;
            if (crossfade.beginPreload(nextIndex, next.id)) {
                preloadTrack = next;
                preloadLyricsUrl = "";
                preloadExpiresAtMs = 0;
                preloadRefreshed = false;
                resolvePreload(PreloadReason.INITIAL);
            }
            return;
        }
        if (crossfade.state == PlaybackFx.CrossfadeMachine.READY
                && PlaybackFx.shouldStartFade(remaining, crossfadeSec,
                        true, false, true)) {
            if (MusicV3.expiredOrNear(preloadExpiresAtMs,
                    System.currentTimeMillis())) {
                if (!preloadRefreshed) {
                    preloadRefreshed = true;
                    cancelCrossfade();
                    MusicTrack next = queueTracks.get(nextIndex);
                    if (MusicV3.isPreview(next.playKind)) return;
                    if (crossfade.beginPreload(nextIndex, next.id)) {
                        preloadTrack = next;
                        preloadLyricsUrl = "";
                        preloadExpiresAtMs = 0;
                        resolvePreload(PreloadReason.EXPIRY);
                    }
                } else {
                    cancelCrossfade();
                }
                return;
            }
            startFade(remaining);
        }
    }

    private enum PreloadReason {
        INITIAL, EXPIRY, RETRY
    }

    private void resolvePreload(PreloadReason reason) {
        final boolean retry = reason == PreloadReason.RETRY;
        final String failedUrl = retry ? preloadLastUrl : "";
        preloadLastUrl = "";
        MusicTrack track = preloadTrack;
        if (track == null) return;
        final long gen = ++preloadGeneration;
        final long trackId = track.id;
        if (!track.isOnline()) {
            prepareAlt(track, track.uri, null);
            return;
        }
        App.interactive(() -> {
            if (!destroyed && gen == preloadGeneration) cancelCrossfade();
        }).execute(() -> {
            try {
                MusicSource source = dao.sourceById(track.sourceId);
                if (source == null || !source.enabled) {
                    throw new IllegalStateException("音乐源已禁用或删除");
                }
                if (gen != preloadGeneration) return;
                if (retry && track.sourceKey != null && !track.sourceKey.isEmpty()) {
                    try {
                        MusicCache.removeResource(this, track.sourceKey);
                    } catch (Exception ignored) {
                    }
                }
                MusicSourceParser.PlayResult result = MusicProvider.resolve(
                        source, track, reason != PreloadReason.INITIAL, failedUrl);
                MusicSource fresh = dao.sourceById(track.sourceId);
                if (fresh == null || !fresh.enabled) {
                    throw new IllegalStateException("音乐源已禁用或删除");
                }
                App.onMain(() -> {
                    if (destroyed || gen != preloadGeneration) return;
                    if (crossfade.state
                                    != PlaybackFx.CrossfadeMachine.PRELOADING
                            || crossfade.targetTrackId != trackId
                            || preloadTrack == null
                            || preloadTrack.id != trackId) return;
                    preloadLyricsUrl = result.lyricsUrl;
                    preloadExpiresAtMs = result.expiresAtMs;
                    prepareAlt(preloadTrack, result.url, fresh);
                });
            } catch (Exception e) {
                App.onMain(() -> {
                    if (destroyed || gen != preloadGeneration) return;
                    if (crossfade.state
                                    != PlaybackFx.CrossfadeMachine.PRELOADING
                            || crossfade.targetTrackId != trackId) return;
                    preloadFailed();
                });
            }
        });
    }

    @OptIn(markerClass = UnstableApi.class)
    private void prepareAlt(MusicTrack track, String uri, MusicSource source) {
        preloadLastUrl = uri == null ? "" : uri;
        if (uri == null || uri.isEmpty() || altPlayer == null) {
            preloadFailed();
            return;
        }
        altGain = gainFor(track);
        DataSource.Factory guarded = new GuardedHttpDataSource.Factory(null,
                source == null ? null
                        : u -> MusicLogic.hostAllowed(u, source.baseUrl,
                                source.mediaHosts));
        DataSource.Factory factory = dataSourceFactory(track, guarded, source);
        MediaItem item = mediaItemFor(track, uri);
        altPlayer.stop();
        altPlayer.clearMediaItems();
        altPlayer.setMediaSource(mediaSourceFor(factory, item, uri));
        altPlayer.setPlaybackParameters(
                new PlaybackParameters(speedRate, pitchRate));
        altPlayer.setVolume(0f);
        altPlayer.prepare();
        altPlayer.seekTo(0);
        altPlayer.setPlayWhenReady(false);
        if (altPlayer.getPlaybackState() == Player.STATE_READY) {
            crossfade.onPreloadReady(crossfade.targetIndex,
                    crossfade.targetTrackId);
        }
    }

    private void preloadFailed() {
        if (crossfade.onPreloadFailed()) {
            resolvePreload(PreloadReason.RETRY);
            return;
        }
        preloadGeneration++;
        if (altPlayer != null) {
            altPlayer.stop();
            altPlayer.clearMediaItems();
        }
    }

    private void startFade(long remainingMs) {
        int nextIndex = queue.nextIndex(true);
        if (nextIndex != crossfade.targetIndex
                || preloadTrack == null
                || preloadTrack.id != crossfade.targetTrackId) {
            cancelCrossfade();
            return;
        }
        long durationMs = Math.min(crossfadeSec * 1000L,
                Math.max(1L, remainingMs));
        if (!crossfade.beginFade(durationMs)) return;
        if (!queue.moveNext(true)) {
            crossfade.reset();
            cancelCrossfade();
            return;
        }
        resolveRetry = 0;
        skipStreak = 0;
        pendingSeekMs = -1;
        fadingOutPlayer = player;
        fadeGainOut = mainGain;
        ExoPlayer swapPlayer = player;
        player = altPlayer;
        altPlayer = swapPlayer;
        Equalizer swapEq = equalizer;
        equalizer = altEqualizer;
        altEqualizer = swapEq;
        float swapGain = mainGain;
        mainGain = altGain;
        altGain = swapGain;
        ownershipGeneration = AudioOwnership.claim(
                AudioOwnership.OWNER_MUSIC);
        userPaused = false;
        fadingOutPlayer.setAudioAttributes(musicAttributes(), false);
        player.setAudioAttributes(musicAttributes(), true);
        player.setVolume(0f);
        player.setPlayWhenReady(true);
        player.play();
        MusicTrack incoming = currentTrack();
        MusicPlayer.state().error = "";
        fadePreviousLyricsUrl = MusicPlayer.state().lyricsUrl == null
                ? "" : MusicPlayer.state().lyricsUrl;
        MusicPlayer.state().lyricsUrl = preloadLyricsUrl;
        preloadTrack = null;
        preloadLyricsUrl = "";
        if (incoming != null) {
            final long incomingId = incoming.id;
            App.io().execute(() -> dao.markPlayed(incomingId));
            loadCover(incoming);
        }
        fadeLastTickElapsed = SystemClock.elapsedRealtime();
        handler.removeCallbacks(fadeRamp);
        handler.postDelayed(fadeRamp, 50);
        saveState(0);
        syncState();
        updateNotification();
    }

    private void finishFade() {
        handler.removeCallbacks(fadeRamp);
        if (crossfade.isFading()) crossfade.reset();
        if (fadingOutPlayer != null) {
            fadingOutPlayer.setPlayWhenReady(false);
            fadingOutPlayer.pause();
            fadingOutPlayer.stop();
            fadingOutPlayer.clearMediaItems();
            fadingOutPlayer = null;
        }
        preloadTrack = null;
        preloadLyricsUrl = "";
        fadePreviousLyricsUrl = "";
        if (player != null) player.setVolume(mainGain);
        syncState();
        updateNotification();
    }

    private void abortFadeIncomingError(PlaybackException error) {
        handler.removeCallbacks(fadeRamp);
        ExoPlayer incoming = player;
        ExoPlayer outgoing = fadingOutPlayer;
        crossfade.onIncomingError();
        fadingOutPlayer = null;
        preloadTrack = null;
        preloadLyricsUrl = "";
        if (incoming != null) {
            incoming.setPlayWhenReady(false);
            incoming.pause();
            incoming.stop();
            incoming.clearMediaItems();
        }
        if (outgoing == null
                || outgoing.getPlaybackState() == Player.STATE_ENDED) {
            fadePreviousLyricsUrl = "";
            if (player != null) player.setVolume(mainGain);
            onPlaybackError(error);
            return;
        }
        player = outgoing;
        altPlayer = incoming;
        Equalizer swapEq = equalizer;
        equalizer = altEqualizer;
        altEqualizer = swapEq;
        float swapGain = mainGain;
        mainGain = fadeGainOut;
        altGain = swapGain;
        queue.movePrevious();
        if (altPlayer != null) {
            altPlayer.setAudioAttributes(musicAttributes(), false);
        }
        player.setAudioAttributes(musicAttributes(), true);
        player.setVolume(mainGain);
        player.setPlayWhenReady(!userPaused);
        if (!userPaused) player.play();
        MusicPlayer.state().lyricsUrl = fadePreviousLyricsUrl;
        fadePreviousLyricsUrl = "";
        MusicTrack restored = currentTrack();
        if (restored != null) loadCover(restored);
        syncState();
        updateNotification();
    }

    private void cancelCrossfade() {
        handler.removeCallbacks(fadeRamp);
        preloadGeneration++;
        if (crossfade.isFading() && fadingOutPlayer != null) {
            fadingOutPlayer.setPlayWhenReady(false);
            fadingOutPlayer.pause();
            fadingOutPlayer.stop();
            fadingOutPlayer.clearMediaItems();
            fadingOutPlayer = null;
            if (player != null) player.setVolume(mainGain);
        } else if (altPlayer != null
                && altPlayer != fadingOutPlayer) {
            altPlayer.setPlayWhenReady(false);
            altPlayer.stop();
            altPlayer.clearMediaItems();
        }
        crossfade.reset();
        preloadTrack = null;
        preloadLyricsUrl = "";
        fadePreviousLyricsUrl = "";
    }

    private void saveState() {
        saveState(-1);
    }

    private void clearSavedQueue() {
        revision.orderChanged();
        QUEUE_IO.execute(dao::clearQueue);
    }

    private void saveState(long positionOverrideMs) {
        if (queueTracks.isEmpty()) return;
        final List<Long> ids = revision.snapshot(queue.trackIds);
        final int index = queue.currentIndex;
        final long pos = positionOverrideMs >= 0 ? positionOverrideMs : requestState.position(
                pendingSeekMs, player == null ? 0 : player.getCurrentPosition());
        final int mode = queue.mode;
        QUEUE_IO.execute(() -> dao.saveQueue(ids, index, pos, mode));
    }

    private final com.taotao.wanxiang.data.PlaybackTime listening =
            new com.taotao.wanxiang.data.PlaybackTime("music");

    private void refreshQueueMetadata() {
        long catalog = MusicDao.catalogVersion();
        if (catalog == seenCatalog || refreshingMetadata || queueTracks.isEmpty()) return;
        long order = revision.order();
        List<Long> ids = revision.snapshot(queue.trackIds);
        refreshingMetadata = true;
        QUEUE_IO.execute(() -> {
            java.util.Map<Long, MusicTrack> updated;
            try {
                updated = dao.trackMap(ids);
            } catch (RuntimeException e) {
                App.onMain(() -> refreshingMetadata = false);
                return;
            }
            App.onMain(() -> {
                refreshingMetadata = false;
                if (destroyed || order != revision.order() || catalog != MusicDao.catalogVersion()) return;
                seenCatalog = catalog;
                boolean changed = false;
                for (MusicTrack track : queueTracks) {
                    MusicTrack row = updated.get(track.id);
                    if (row == null || !row.sourceKey.equals(track.sourceKey)) continue;
                    if (row.title.equals(track.title) && row.artist.equals(track.artist)
                            && row.album.equals(track.album) && row.coverUrl.equals(track.coverUrl)
                            && row.playKind.equals(track.playKind)) continue;
                    track.title = row.title;
                    track.artist = row.artist;
                    track.album = row.album;
                    track.coverUrl = row.coverUrl;
                    track.playKind = row.playKind;
                    changed = true;
                }
                if (changed) {
                    if (currentTrack() != null) loadCover(currentTrack());
                    if (preloadTrack != null && MusicV3.isPreview(preloadTrack.playKind)) cancelCrossfade();
                    revision.metadataChanged();
                    syncState();
                    updateNotification();
                }
            });
        });
    }

    private void syncState() {
        listening.update(this, !destroyed && player != null && player.isPlaying());
        MusicPlayer.State state = MusicPlayer.state();
        MusicTrack track = currentTrack();
        state.current = track;
        state.queueIndex = queue.currentIndex;
        state.queueSize = queueTracks.size();
        state.mode = queue.mode;
        refreshQueueMetadata();
        long queueSignature = revision.version();
        if (queueSignature != lastStateQueueSignature) {
            lastStateQueueSignature = queueSignature;
            state.queueRevision++;
            state.queueTracks = new ArrayList<>(queueTracks);
        }
        if (player != null) {
            state.speedRate = speedRate;
            state.playing = playingRequested();
            state.buffering = (requestState.resolving() && requestState.wantsPlay())
                    || player.getPlaybackState() == Player.STATE_BUFFERING;
            state.positionMs = requestState.position(pendingSeekMs, player.getCurrentPosition());
            long duration = player.getDuration();
            state.durationMs = requestState.resolving() ? 0 : duration > 0 ? duration
                    : (track == null || track.isOnline() ? 0 : track.durationMs);
        }
        updateSession();
        MusicPlayer.notifyChanged();
    }

    private void updateSession() {
        if (session == null) return;
        MusicTrack track = currentTrack();
        String metadataSignature = track == null ? ""
                : track.id + "|" + MusicPlayer.state().durationMs + "|"
                + coverKey + "|" + (coverBitmap == null ? 0
                        : System.identityHashCode(coverBitmap)) + "|"
                + (track.coverUrl == null ? "" : track.coverUrl) + "|"
                + track.displayTitle() + "|" + track.displayArtist() + "|"
                + (track.album == null ? "" : track.album);
        if (track == null) {
            if (!"".equals(lastMetadataSignature)) {
                lastMetadataSignature = "";
                session.setMetadata(null);
            }
        } else if (!metadataSignature.equals(lastMetadataSignature)) {
            lastMetadataSignature = metadataSignature;
            MediaMetadata.Builder builder = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_MEDIA_ID,
                            MusicLogic.mediaIdForTrack(
                                    MusicLogic.MEDIA_LIBRARY, track.id))
                    .putString(MediaMetadata.METADATA_KEY_TITLE, track.displayTitle())
                    .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE,
                            track.displayTitle())
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, track.displayArtist())
                    .putString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                            track.displayArtist())
                    .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,
                            track.displayArtist())
                    .putString(MediaMetadata.METADATA_KEY_ALBUM,
                            track.album == null ? "" : track.album)
                    .putLong(MediaMetadata.METADATA_KEY_DURATION,
                            MusicPlayer.state().durationMs);
            if (track.coverUrl != null
                    && track.coverUrl.startsWith("https://")) {
                builder.putString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
                        track.coverUrl);
                builder.putString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI,
                        track.coverUrl);
            }
            if (coverBitmap != null) {
                builder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, coverBitmap);
            }
            session.setMetadata(builder.build());
        }
        int playbackState = !MusicPlayer.state().playing ? PlaybackState.STATE_PAUSED
                : MusicPlayer.state().buffering ? PlaybackState.STATE_BUFFERING : PlaybackState.STATE_PLAYING;
        String playbackSignature = playbackState + "|"
                + (MusicPlayer.state().playing
                        ? MusicPlayer.state().positionMs / 1000L
                        : MusicPlayer.state().positionMs)
                + "|" + queue.currentIndex + "|" + speedRate;
        syncSessionQueue();
        if (playbackSignature.equals(lastPlaybackSignature)) return;
        lastPlaybackSignature = playbackSignature;
        session.setPlaybackState(new PlaybackState.Builder()
                .setState(playbackState, MusicPlayer.state().positionMs,
                        MusicPlayer.state().playing ? speedRate : 0f)
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                        | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_SKIP_TO_NEXT
                        | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                        | PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM
                        | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_STOP)
                .setActiveQueueItemId(queue.currentIndex)
                .build());
    }


    private void syncSessionQueue() {
        long key = revision.version();
        if (key == lastQueueSignature) return;
        lastQueueSignature = key;
        if (queueTracks.isEmpty()) {
            session.setQueue(null);
            session.setQueueTitle(null);
            return;
        }
        List<MediaSession.QueueItem> items = new ArrayList<>();
        for (int i = 0; i < queueTracks.size(); i++) {
            MusicTrack t = queueTracks.get(i);
            MediaDescription description = new MediaDescription.Builder()
                    .setMediaId(MusicLogic.mediaIdForTrack(
                            MusicLogic.MEDIA_LIBRARY, t.id))
                    .setTitle(t.displayTitle())
                    .setSubtitle(t.displayArtist())
                    .setDescription(t.album == null ? "" : t.album)
                    .build();
            items.add(new MediaSession.QueueItem(description, i));
        }
        session.setQueueTitle("播放队列");
        session.setQueue(items);
    }

    private static String artworkKey(MusicTrack track) {
        String address = track.isOnline() ? track.coverUrl : track.uri;
        return (track.sourceKey == null ? "" : track.sourceKey) + "|" + (address == null ? "" : address);
    }

    private void loadCover(MusicTrack track) {
        String key = artworkKey(track);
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
                                    true, 4 * 1024 * 1024, 6000, 8000,
                                    u -> MusicLogic.hostAllowed(u, source.baseUrl,
                                            source.mediaHosts));
                            if (bytes != null) {
                                bitmap = MusicUi.decodeBounded(bytes, 512);
                            }
                        }
                    }
                } else if (track.uri != null && !track.uri.isEmpty()) {
                    MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                    try {
                        retriever.setDataSource(this, Uri.parse(track.uri));
                        byte[] art = retriever.getEmbeddedPicture();
                        if (art != null) {
                            bitmap = MusicUi.decodeBounded(art, 512);
                        }
                    } finally {
                        retriever.release();
                    }
                }
            } catch (Exception | OutOfMemoryError ignored) {
            }
            final Bitmap result = bitmap;
            App.onMain(() -> {
                MusicTrack current = currentTrack();
                if (current != null && key.equals(coverKey)
                        && key.equals(artworkKey(current))) {
                    coverBitmap = result;
                    if (result == null) {
                        coverKey = "";
                    }
                    updateSession();
                    updateNotification();
                }
            });
        });
    }


    @Override
    public BrowserRoot onGetRoot(String clientPackageName, int clientUid,
                                 Bundle rootHints) {
        if (!MusicLogic.browseClientAllowed(clientPackageName,
                getPackageName())) {
            return null;
        }
        Bundle extras = new Bundle();
        extras.putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED",
                true);
        extras.putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 1);
        extras.putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1);
        return new BrowserRoot(MusicLogic.MEDIA_ROOT, extras);
    }

    @Override
    public void onLoadChildren(String parentId,
                               Result<List<MediaBrowser.MediaItem>> result) {
        result.detach();
        App.io().execute(() -> {
            List<MediaBrowser.MediaItem> items = new ArrayList<>();
            try {
                if (MusicLogic.MEDIA_ROOT.equals(parentId)) {
                    items.add(browsableItem(MusicLogic.MEDIA_LIBRARY, "曲库"));
                    items.add(browsableItem(MusicLogic.MEDIA_LIKED,
                            "我喜欢的音乐"));
                    items.add(browsableItem(MusicLogic.MEDIA_PLAYLISTS, "歌单"));
                } else if (MusicLogic.MEDIA_LIBRARY.equals(parentId)) {
                    for (MusicTrack t : dao.listTracks()) {
                        if (items.size() >= 1000) break;
                        items.add(playableItem(MusicLogic.mediaIdForTrack(
                                MusicLogic.MEDIA_LIBRARY, t.id), t));
                    }
                } else if (MusicLogic.MEDIA_LIKED.equals(parentId)) {
                    for (MusicTrack t : dao.listLiked()) {
                        if (items.size() >= 1000) break;
                        items.add(playableItem(MusicLogic.mediaIdForTrack(
                                MusicLogic.MEDIA_LIKED, t.id), t));
                    }
                } else if (MusicLogic.MEDIA_PLAYLISTS.equals(parentId)) {
                    for (MusicDao.Playlist playlist : dao.listPlaylists()) {
                        if (items.size() >= 1000) break;
                        items.add(browsableItem(
                                MusicLogic.mediaIdForPlaylist(playlist.id),
                                playlist.name));
                    }
                } else if (parentId != null
                        && parentId.startsWith("playlist:")) {
                    long playlistId = -1;
                    try {
                        String[] parts = parentId.split(":");
                        if (parts.length == 2) {
                            playlistId = Long.parseLong(parts[1]);
                        }
                    } catch (Exception ignored) {
                    }
                    if (playlistId > 0) {
                        for (MusicTrack t : dao.playlistTracks(playlistId)) {
                            if (items.size() >= 1000) break;
                            items.add(playableItem(
                                    MusicLogic.mediaIdForPlaylistTrack(
                                            playlistId, t.id), t));
                        }
                    }
                }
            } catch (Exception ignored) {
            }
            try {
                result.sendResult(items);
            } catch (Exception ignored) {
            }
        });
    }

    private static MediaBrowser.MediaItem browsableItem(String mediaId,
                                                        String title) {
        return new MediaBrowser.MediaItem(new MediaDescription.Builder()
                .setMediaId(mediaId).setTitle(title).build(),
                MediaBrowser.MediaItem.FLAG_BROWSABLE);
    }

    private static MediaBrowser.MediaItem playableItem(String mediaId,
                                                       MusicTrack track) {
        MediaDescription.Builder builder = new MediaDescription.Builder()
                .setMediaId(mediaId)
                .setTitle(track.displayTitle())
                .setSubtitle(track.displayArtist())
                .setDescription(track.album == null ? "" : track.album);
        if (track.coverUrl != null
                && track.coverUrl.startsWith("https://")) {
            builder.setIconUri(Uri.parse(track.coverUrl));
        }
        return new MediaBrowser.MediaItem(builder.build(),
                MediaBrowser.MediaItem.FLAG_PLAYABLE);
    }

    private void playFromMediaIdInternal(String mediaId) {
        long[] parsed = MusicLogic.parseMediaId(mediaId);
        if (parsed == null) return;
        ensureForeground();
        queueBuildInFlight++;
        App.io().execute(() -> {
            List<MusicTrack> tracks = new ArrayList<>();
            try {
                if (parsed[0] == 1) tracks = dao.listLiked();
                else if (parsed[0] == 2) tracks = dao.playlistTracks(parsed[1]);
                else tracks = dao.listTracks();
            } catch (Exception ignored) {
            }
            List<Long> ids = new ArrayList<>();
            int index = -1;
            for (MusicTrack t : tracks) {
                if (t.id == parsed[2]) index = ids.size();
                ids.add(t.id);
            }
            if (index < 0) {
                ids.clear();
                ids.add(parsed[2]);
                index = 0;
            }
            final List<Long> playIds = ids;
            final int startAt = index;
            App.onMain(() -> {
                if (!destroyed) setQueueAndPlay(playIds, startAt);
                queueBuildInFlight--;
                if (!destroyed) exitIfIdleNoQueue();
            });
        });
    }

    private void playFromSearchInternal(String query) {
        ensureForeground();
        queueBuildInFlight++;
        App.io().execute(() -> {
            String q = query == null ? "" : query.trim();
            List<MusicTrack> pool = new ArrayList<>();
            try {
                pool = q.isEmpty() ? dao.listLiked() : dao.listTracks();
                if (pool.isEmpty()) pool = dao.listTracks();
            } catch (Exception ignored) {
            }
            List<Long> ids = new ArrayList<>();
            for (MusicTrack t : pool) {
                if (q.isEmpty() || MusicLogic.searchRank(
                        t.title, t.artist, t.album, q) >= 0) {
                    ids.add(t.id);
                }
            }
            App.onMain(() -> {
                if (!destroyed && !ids.isEmpty()) {
                    setQueueAndPlay(ids, 0);
                }
                queueBuildInFlight--;
                if (!destroyed) {
                    drainPendingInserts();
                    exitIfIdleNoQueue();
                }
            });
        });
    }

    @SuppressWarnings("deprecation")
    private static KeyEvent legacyKeyEvent(Intent intent) {
        return intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
    }

    private boolean handleMediaButton(Intent intent) {
        if (intent == null) return false;
        KeyEvent event = Build.VERSION.SDK_INT >= 33
                ? intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent.class)
                : legacyKeyEvent(intent);
        if (event == null || event.getAction() != KeyEvent.ACTION_DOWN
                || event.getRepeatCount() > 0) {
            return true;
        }
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                playInternal();
                return true;
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                pauseInternal();
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_HEADSETHOOK:
                if (playingRequested()) {
                    pauseInternal();
                } else {
                    playInternal();
                }
                return true;
            case KeyEvent.KEYCODE_MEDIA_NEXT:
                nextInternal(false);
                return true;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                previousInternal();
                return true;
            case KeyEvent.KEYCODE_MEDIA_STOP:
                stopAndClearInternal();
                return true;
            default:
                return false;
        }
    }

    private void createChannel() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null && manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL_ID, "音乐播放", NotificationManager.IMPORTANCE_LOW));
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
        intent.putExtra(EXTRA_CMD_TOKEN, commandToken(this));
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getService(this, requestCode, intent, flags);
    }

    private Notification buildNotification() {
        MusicTrack track = currentTrack();
        String title = track == null ? "涛涛万象" : track.displayTitle();
        String artist = track == null ? "" : track.displayArtist();
        Intent open = new Intent(this, MainActivity.class);
        open.putExtra("pageKey", PageKeys.MUSIC);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent contentIntent = PendingIntent.getActivity(this, 0, open, flags);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL_ID);
        builder.setContentTitle(title)
                .setContentText(artist)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(contentIntent)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(MusicPlayer.state().playing)
                .addAction(new Notification.Action.Builder(
                        android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_previous), "上一首",
                        serviceIntent(ACTION_PREVIOUS, 1)).build())
                .addAction(new Notification.Action.Builder(
                        android.graphics.drawable.Icon.createWithResource(this,
                                MusicPlayer.state().playing ? android.R.drawable.ic_media_pause
                                        : android.R.drawable.ic_media_play),
                        MusicPlayer.state().playing ? "暂停" : "播放",
                        serviceIntent(ACTION_TOGGLE, 2)).build())
                .addAction(new Notification.Action.Builder(
                        android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_next), "下一首",
                        serviceIntent(ACTION_NEXT, 3)).build())
                .setStyle(new Notification.MediaStyle()
                        .setMediaSession(session == null ? null : session.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 2));
        if (track != null && coverBitmap != null) {
            builder.setLargeIcon(coverBitmap);
        }
        return builder.build();
    }
}
