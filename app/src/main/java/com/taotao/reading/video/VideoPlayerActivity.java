package com.taotao.reading.video;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.datasource.DataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;

import com.taotao.reading.R;
import com.taotao.reading.glass.GlassBar;
import com.taotao.reading.glass.blur.BlurTarget;
import com.taotao.reading.ui.Design;
import com.taotao.reading.ui.GlassDialog;
import com.taotao.reading.ui.Icons;
import com.taotao.reading.ui.Widgets;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Dimen;
import com.taotao.reading.util.Http;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class VideoPlayerActivity extends Activity {

    public static final String EXTRA_SITE_KEY = "siteKey";
    public static final String EXTRA_VOD_ID = "vodId";
    public static final String EXTRA_LINE_INDEX = "lineIndex";
    public static final String EXTRA_EPISODE_INDEX = "episodeIndex";

    private static final float[] SPEEDS = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private VideoRepository repository;
    private VideoSite site;
    private String siteKey = "";
    private String vodId = "";
    private VodItem item;
    private List<EpisodeParser.PlayLine> lines = new ArrayList<>();
    private Map<String, EpisodeProgress> progress = new LinkedHashMap<>();
    private int lineIndex;
    private int episodeIndex;
    private boolean manualLineLock;
    private boolean retriedSameLine;
    private boolean refetchedDetail;
    private boolean triedParseFallback;
    private final java.util.HashSet<Integer> triedLines = new java.util.HashSet<>();
    private boolean readyForEpisode;
    private int playGeneration;
    private boolean wasPlaying;
    private int speedIndex = 2;
    private long resumePositionMs;
    private boolean barsVisible = true;
    private boolean destroyed;
    private int videoWidth;
    private int videoHeight;
    private float videoPixelRatio = 1f;
    private FrameLayout videoRoot;

    private ExoPlayer player;
    private TextureView surfaceView;
    private GlassBar topBar;
    private GlassBar bottomBar;
    private TextView titleView;
    private TextView episodeView;
    private ImageView playPauseButton;
    private SeekBar seekBar;
    private TextView currentTimeView;
    private TextView durationView;
    private TextView speedButton;
    private ProgressBar bufferingView;
    private LinearLayout errorOverlay;
    private TextView errorText;
    private boolean seeking;

    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            if (destroyed) {
                return;
            }
            updateProgressUi();
            handler.postDelayed(this, 500);
        }
    };

    private final Runnable saveTick = new Runnable() {
        @Override
        public void run() {
            if (destroyed) {
                return;
            }
            saveProgress(false);
            handler.postDelayed(this, 5000);
        }
    };

    private final Runnable hideBarsRunnable = () -> setBarsVisible(false);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Design.apply(this);
        setTheme(R.style.AppTheme_Dark);
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        repository = new VideoRepository(this);
        Intent intent = getIntent();
        siteKey = nn(intent.getStringExtra(EXTRA_SITE_KEY));
        vodId = nn(intent.getStringExtra(EXTRA_VOD_ID));
        lineIndex = intent.getIntExtra(EXTRA_LINE_INDEX, -1);
        episodeIndex = intent.getIntExtra(EXTRA_EPISODE_INDEX, -1);
        buildUi();
        setupFullscreen();
        initPlayer();
        loadAndPlay();
    }

    private static String nn(String s) {
        return s == null ? "" : s;
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            setupFullscreen();
        }
    }

    private void setupFullscreen() {
        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            WindowInsetsController controller = w.getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.systemBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            w.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        BlurTarget blurTarget = new BlurTarget(this);
        root.addView(blurTarget, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        surfaceView = new TextureView(this);
        surfaceView.setOnClickListener(v -> toggleBars());
        FrameLayout.LayoutParams surfaceLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER);
        blurTarget.addView(surfaceView, surfaceLp);
        videoRoot = blurTarget;
        blurTarget.setOnClickListener(v -> toggleBars());
        blurTarget.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> fitSurface());

        bufferingView = new ProgressBar(this);
        root.addView(bufferingView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));

        topBar = GlassBar.createReaderBar(this, blurTarget, true);
        LinearLayout topIn = new LinearLayout(this);
        topIn.setOrientation(LinearLayout.HORIZONTAL);
        topIn.setGravity(Gravity.CENTER_VERTICAL);
        topIn.setPadding(Dimen.dp(this, Design.SPACE_SM), Dimen.dp(this, Design.SPACE_XS),
                Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_XS));
        ImageView back = barIcon(Icons.BACK);
        back.setOnClickListener(v -> finish());
        topIn.addView(back);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titleView = Widgets.text(this, "", Design.TEXT_BODY, Color.WHITE, true);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titles.addView(titleView);
        episodeView = Widgets.text(this, "", Design.TEXT_CAPTION, 0xCCFFFFFF, false);
        episodeView.setSingleLine(true);
        episodeView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titles.addView(episodeView);
        LinearLayout.LayoutParams titlesLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titlesLp.leftMargin = Dimen.dp(this, Design.SPACE_SM);
        topIn.addView(titles, titlesLp);
        topBar.addView(topIn, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP);
        topLp.setMargins(Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_SM),
                Dimen.dp(this, Design.SPACE_ITEM), 0);
        root.addView(topBar, topLp);

        bottomBar = GlassBar.createReaderBar(this, blurTarget, true);
        LinearLayout botIn = new LinearLayout(this);
        botIn.setOrientation(LinearLayout.VERTICAL);
        botIn.setPadding(Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_XS),
                Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_XS));
        LinearLayout seekRow = new LinearLayout(this);
        seekRow.setOrientation(LinearLayout.HORIZONTAL);
        seekRow.setGravity(Gravity.CENTER_VERTICAL);
        currentTimeView = Widgets.text(this, "00:00", Design.TEXT_CAPTION, Color.WHITE, false);
        seekRow.addView(currentTimeView);
        seekBar = new SeekBar(this);
        seekBar.setMax(1000);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser && player != null && player.getDuration() > 0) {
                    currentTimeView.setText(formatTime(player.getDuration() * p / 1000));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
                seeking = true;
                handler.removeCallbacks(hideBarsRunnable);
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                seeking = false;
                if (player != null && player.getDuration() > 0) {
                    player.seekTo(player.getDuration() * s.getProgress() / 1000);
                }
                scheduleHideBars();
            }
        });
        LinearLayout.LayoutParams seekLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        seekLp.leftMargin = Dimen.dp(this, Design.SPACE_SM);
        seekLp.rightMargin = Dimen.dp(this, Design.SPACE_SM);
        seekRow.addView(seekBar, seekLp);
        durationView = Widgets.text(this, "00:00", Design.TEXT_CAPTION, Color.WHITE, false);
        seekRow.addView(durationView);
        botIn.addView(seekRow);

        LinearLayout controlRow = new LinearLayout(this);
        controlRow.setOrientation(LinearLayout.HORIZONTAL);
        controlRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView prevButton = barIcon(Icons.PREV);
        prevButton.setOnClickListener(v -> playEpisode(lineIndex, episodeIndex - 1, false));
        controlRow.addView(prevButton);
        playPauseButton = barIcon(Icons.PAUSE);
        playPauseButton.setOnClickListener(v -> togglePlayPause());
        controlRow.addView(playPauseButton);
        ImageView nextButton = barIcon(Icons.NEXT);
        nextButton.setOnClickListener(v -> playEpisode(lineIndex, episodeIndex + 1, false));
        controlRow.addView(nextButton);
        View spacer = new View(this);
        controlRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        speedButton = barText("1.0x");
        speedButton.setOnClickListener(v -> cycleSpeed());
        controlRow.addView(speedButton);
        TextView episodesButton = barText("选集");
        episodesButton.setOnClickListener(v -> showEpisodePanel());
        controlRow.addView(episodesButton);
        botIn.addView(controlRow);
        bottomBar.addView(botIn, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams bottomLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        bottomLp.setMargins(Dimen.dp(this, Design.SPACE_ITEM), 0,
                Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_SM));
        root.addView(bottomBar, bottomLp);

        errorOverlay = new LinearLayout(this);
        errorOverlay.setOrientation(LinearLayout.VERTICAL);
        errorOverlay.setGravity(Gravity.CENTER);
        errorOverlay.setBackgroundColor(0xCC000000);
        errorOverlay.setVisibility(View.GONE);
        errorText = Widgets.text(this, "播放失败", Design.TEXT_BODY, Color.WHITE, true);
        errorOverlay.addView(errorText);
        LinearLayout errorButtons = new LinearLayout(this);
        errorButtons.setOrientation(LinearLayout.HORIZONTAL);
        errorButtons.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams errorButtonsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        errorButtonsLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        TextView retryButton = Widgets.primaryButton(this, "重试");
        retryButton.setOnClickListener(v -> {
            resetFailover();
            playEpisode(lineIndex, episodeIndex, false);
        });
        errorButtons.addView(retryButton);
        TextView pickButton = Widgets.ghostButton(this, "选集");
        LinearLayout.LayoutParams pickLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pickLp.leftMargin = Dimen.dp(this, Design.SPACE_ITEM);
        pickButton.setLayoutParams(pickLp);
        pickButton.setOnClickListener(v -> showEpisodePanel());
        errorButtons.addView(pickButton);
        errorOverlay.addView(errorButtons, errorButtonsLp);
        root.addView(errorOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setContentView(root);
    }

    private ImageView barIcon(int icon) {
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(Icons.of(this, icon, Color.WHITE, 24));
        int size = Dimen.dp(this, 40);
        iv.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        iv.setPadding(Dimen.dp(this, 8), Dimen.dp(this, 8), Dimen.dp(this, 8), Dimen.dp(this, 8));
        iv.setClickable(true);
        iv.setFocusable(true);
        return iv;
    }

    private TextView barText(String label) {
        TextView t = Widgets.text(this, label, Design.TEXT_SUB, Color.WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_SM),
                Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_SM));
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    private void initPlayer() {
        DefaultTrackSelector trackSelector = new DefaultTrackSelector(this);
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(15000, 50000, 2500, 5000)
                .build();
        player = new ExoPlayer.Builder(this)
                .setTrackSelector(trackSelector)
                .setLoadControl(loadControl)
                .build();
        player.setVideoTextureView(surfaceView);
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(), true);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (destroyed) {
                    return;
                }
                bufferingView.setVisibility(state == Player.STATE_BUFFERING
                        ? View.VISIBLE : View.GONE);
                if (state == Player.STATE_READY) {
                    readyForEpisode = true;
                    errorOverlay.setVisibility(View.GONE);
                    if (resumePositionMs > 0) {
                        long duration = player.getDuration();
                        if (duration <= 0 || resumePositionMs < duration - 3000) {
                            player.seekTo(resumePositionMs);
                        }
                        resumePositionMs = 0;
                    }
                    scheduleHideBars();
                }
                if (state == Player.STATE_ENDED) {
                    saveProgress(true);
                    playNextEpisode();
                }
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                playPauseButton.setImageDrawable(Icons.of(VideoPlayerActivity.this,
                        isPlaying ? Icons.PAUSE : Icons.PLAY, Color.WHITE, 24));
                if (isPlaying) {
                    scheduleHideBars();
                } else {
                    handler.removeCallbacks(hideBarsRunnable);
                    setBarsVisible(true);
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                if (destroyed) {
                    return;
                }
                bufferingView.setVisibility(View.GONE);
                handlePlayError(error);
            }

            @Override
            public void onVideoSizeChanged(VideoSize videoSize) {
                videoWidth = videoSize.width;
                videoHeight = videoSize.height;
                videoPixelRatio = videoSize.pixelWidthHeightRatio;
                fitSurface();
            }
        });
        handler.post(progressTick);
        handler.postDelayed(saveTick, 5000);
    }

    private void fitSurface() {
        if (videoRoot == null || surfaceView == null) {
            return;
        }
        int rootW = videoRoot.getWidth();
        int rootH = videoRoot.getHeight();
        if (rootW <= 0 || rootH <= 0 || videoWidth <= 0 || videoHeight <= 0) {
            return;
        }
        float aspect = videoWidth * videoPixelRatio / videoHeight;
        int w = rootW;
        int h = (int) (rootW / aspect);
        if (h > rootH) {
            h = rootH;
            w = (int) (rootH * aspect);
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) surfaceView.getLayoutParams();
        if (lp.width != w || lp.height != h) {
            lp.width = w;
            lp.height = h;
            lp.gravity = Gravity.CENTER;
            surfaceView.setLayoutParams(lp);
        }
    }

    private void loadAndPlay() {
        bufferingView.setVisibility(View.VISIBLE);
        App.io().execute(() -> {
            site = repository.dao().getSite(siteKey);
            progress = repository.dao().getEpisodeProgress(siteKey, vodId);
            WatchEntry history = repository.dao().getHistory(siteKey, vodId);
            item = VideoItemCache.get(siteKey, vodId);
            if (site == null) {
                App.onMain(() -> showError("站点不存在"));
                return;
            }
            if (item == null || !item.hasPlayData()) {
                try {
                    item = repository.client().detail(site, vodId);
                    VideoItemCache.put(siteKey, item);
                } catch (VideoException e) {
                    App.onMain(() -> showError(e.getMessage()));
                    return;
                }
            }
            App.onMain(() -> {
                if (destroyed) {
                    return;
                }
                lines = item.lines();
                if (lines.isEmpty()) {
                    showError("该片暂无播放线路");
                    return;
                }
                resolveStartPosition(history);
                titleView.setText(item.name);
                resetFailover();
                playEpisode(lineIndex, episodeIndex, false);
            });
        });
    }

    private void resolveStartPosition(WatchEntry history) {
        if (lineIndex < 0 || lineIndex >= lines.size()) {
            lineIndex = 0;
            if (history != null) {
                for (int i = 0; i < lines.size(); i++) {
                    if (lines.get(i).name.equals(history.lineName)) {
                        lineIndex = i;
                        break;
                    }
                }
            }
        }
        EpisodeParser.PlayLine line = lines.get(lineIndex);
        if (episodeIndex < 0 || episodeIndex >= line.episodes.size()) {
            episodeIndex = 0;
            if (history != null && line.name.equals(history.lineName)) {
                int idx = line.indexOfEpisode(history.episodeName);
                if (idx >= 0) {
                    episodeIndex = idx;
                }
            }
        }
    }

    private void resetFailover() {
        retriedSameLine = false;
        refetchedDetail = false;
        triedParseFallback = false;
        triedLines.clear();
    }

    private void playEpisode(int targetLine, int targetEpisode, boolean fromFailover) {
        if (lines.isEmpty() || player == null) {
            return;
        }
        if (targetLine < 0 || targetLine >= lines.size()) {
            return;
        }
        EpisodeParser.PlayLine line = lines.get(targetLine);
        if (targetEpisode < 0 || targetEpisode >= line.episodes.size()) {
            return;
        }
        if (!fromFailover) {
            resetFailover();
        }
        if (readyForEpisode && (targetLine != lineIndex || targetEpisode != episodeIndex)) {
            saveProgress(false);
        }
        playGeneration++;
        readyForEpisode = false;
        lineIndex = targetLine;
        episodeIndex = targetEpisode;
        EpisodeParser.Episode ep = line.episodes.get(episodeIndex);
        episodeView.setText(line.name + " · " + ep.name);
        errorOverlay.setVisibility(View.GONE);
        bufferingView.setVisibility(View.VISIBLE);
        EpisodeProgress p = progress.get(EpisodeProgress.mapKey(line.name, ep.name));
        resumePositionMs = p != null && !p.watched ? p.positionMs : 0;
        if (ep.direct) {
            String url = GuardedHttpLogic.enforceHttps(ep.url);
            if (url == null) {
                handleLineUnavailable("该线路地址不是 https");
                return;
            }
            prepareMedia(url, "");
        } else {
            resolvePageEpisode(ep);
        }
    }

    private void resolvePageEpisode(EpisodeParser.Episode ep) {
        final String pageUrl = ep.url;
        final int reqLine = lineIndex;
        final int reqEpisode = episodeIndex;
        final int reqGeneration = playGeneration;
        App.io().execute(() -> {
            List<ParseService> parses = repository.parsesFor(site);
            ParseFallback.Resolved resolved = ParseFallback.resolve(pageUrl, parses,
                    CmsClient.headersOf(site));
            App.onMain(() -> {
                if (destroyed || reqGeneration != playGeneration
                        || reqLine != lineIndex || reqEpisode != episodeIndex) {
                    return;
                }
                if (resolved == null || resolved.mediaUrl == null) {
                    handleLineUnavailable("解析失败");
                    return;
                }
                String url = GuardedHttpLogic.enforceHttps(resolved.mediaUrl);
                if (url == null) {
                    handleLineUnavailable("解析地址不是 https");
                    return;
                }
                prepareMedia(url, resolved.referer);
            });
        });
    }

    private void prepareMedia(String url, String referer) {
        Map<String, String> headers = new LinkedHashMap<>();
        String apiRef = site.effectiveApi != null && !site.effectiveApi.isEmpty()
                ? site.effectiveApi : site.api;
        boolean credentialOk = Http.sameRegistrableDomain(url, apiRef);
        for (Map.Entry<String, String> e : CmsClient.headersOf(site).entrySet()) {
            if (!credentialOk && Http.isCredentialHeader(e.getKey())) {
                continue;
            }
            headers.put(e.getKey(), e.getValue());
        }
        if (referer != null && !referer.isEmpty()) {
            headers.put("Referer", referer);
        }
        if (!hasHeader(headers, "User-Agent")) {
            headers.put("User-Agent", Http.DEFAULT_UA);
        }
        DataSource.Factory factory = new GuardedHttpDataSource.Factory(headers);
        MediaItem mediaItem = MediaItem.fromUri(url);
        MediaSource source;
        if (EpisodeParser.isHlsUrl(url)) {
            source = new HlsMediaSource.Factory(factory).createMediaSource(mediaItem);
        } else {
            source = new ProgressiveMediaSource.Factory(factory).createMediaSource(mediaItem);
        }
        player.setMediaSource(source);
        player.prepare();
        player.setPlaybackSpeed(SPEEDS[speedIndex]);
        player.play();
    }

    private boolean hasHeader(Map<String, String> headers, String name) {
        for (String k : headers.keySet()) {
            if (k.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    private void handleLineUnavailable(String reason) {
        bufferingView.setVisibility(View.GONE);
        if (!manualLineLock && tryNextDirectLine()) {
            return;
        }
        showError(reason + "，可切换线路重试");
    }

    private void handlePlayError(PlaybackException error) {
        if (!retriedSameLine) {
            retriedSameLine = true;
            playEpisode(lineIndex, episodeIndex, true);
            return;
        }
        if (!manualLineLock && !refetchedDetail) {
            refetchedDetail = true;
            refetchAndReplay();
            return;
        }
        if (!manualLineLock && tryNextDirectLine()) {
            return;
        }
        if (!triedParseFallback) {
            triedParseFallback = true;
            EpisodeParser.PlayLine line = lines.get(lineIndex);
            EpisodeParser.Episode ep = line.episodes.get(episodeIndex);
            if (ep.direct) {
                resolvePageEpisode(ep);
                return;
            }
        }
        String message = error == null ? "播放失败" : "播放失败（" + error.errorCode + "）";
        showError(message);
    }

    private void refetchAndReplay() {
        if (lines.isEmpty() || lineIndex < 0 || lineIndex >= lines.size()
                || lines.get(lineIndex).episodes.isEmpty()) {
            showError("播放失败");
            return;
        }
        bufferingView.setVisibility(View.VISIBLE);
        final String currentEpisodeName = lines.get(lineIndex).episodes.get(episodeIndex).name;
        final String currentLineName = lines.get(lineIndex).name;
        final int reqGeneration = playGeneration;
        App.io().execute(() -> {
            try {
                VodItem fresh = repository.client().detail(site, vodId);
                App.onMain(() -> {
                    if (destroyed || reqGeneration != playGeneration) {
                        return;
                    }
                    item = fresh;
                    VideoItemCache.put(siteKey, item);
                    lines = item.lines();
                    if (lines.isEmpty()) {
                        showError("该片暂无播放线路");
                        return;
                    }
                    int newLine = 0;
                    int newEpisode = 0;
                    for (int i = 0; i < lines.size(); i++) {
                        if (lines.get(i).name.equals(currentLineName)) {
                            newLine = i;
                            int idx = lines.get(i).indexOfEpisode(currentEpisodeName);
                            newEpisode = idx >= 0 ? idx : Math.min(episodeIndex,
                                    lines.get(i).episodes.size() - 1);
                            break;
                        }
                    }
                    playEpisode(newLine, newEpisode, true);
                });
            } catch (Exception e) {
                App.onMain(() -> {
                    if (destroyed || reqGeneration != playGeneration) {
                        return;
                    }
                    if (!manualLineLock && tryNextDirectLine()) {
                        return;
                    }
                    showError("播放失败");
                });
            }
        });
    }

    private boolean tryNextDirectLine() {
        EpisodeParser.PlayLine current = lines.get(lineIndex);
        String episodeName = current.episodes.get(episodeIndex).name;
        triedLines.add(lineIndex);
        for (int i = 0; i < lines.size(); i++) {
            if (i == lineIndex || triedLines.contains(i)) {
                continue;
            }
            EpisodeParser.PlayLine candidate = lines.get(i);
            if (!candidate.hasDirect()) {
                continue;
            }
            int idx = candidate.indexOfEpisode(episodeName);
            if (idx < 0) {
                idx = Math.min(episodeIndex, candidate.episodes.size() - 1);
            }
            if (candidate.episodes.get(idx).direct) {
                triedLines.add(i);
                playEpisode(i, idx, true);
                return true;
            }
        }
        return false;
    }

    private void playNextEpisode() {
        EpisodeParser.PlayLine line = lines.get(lineIndex);
        if (episodeIndex + 1 < line.episodes.size()) {
            playEpisode(lineIndex, episodeIndex + 1, false);
        } else {
            setBarsVisible(true);
        }
    }

    private void togglePlayPause() {
        if (player == null) {
            return;
        }
        if (player.isPlaying()) {
            player.pause();
            saveProgress(false);
        } else {
            player.play();
        }
    }

    private void cycleSpeed() {
        speedIndex = (speedIndex + 1) % SPEEDS.length;
        float speed = SPEEDS[speedIndex];
        speedButton.setText(String.format(Locale.US, "%.2gx", speed).replace(".00", ".0"));
        if (player != null) {
            player.setPlaybackSpeed(speed);
        }
    }

    private void showEpisodePanel() {
        EpisodeGridView gridView = new EpisodeGridView(this, 8);
        gridView.setLines(lines, progress, lineIndex, episodeIndex);
        gridView.setListener(new EpisodeGridView.Listener() {
            @Override
            public void onEpisodeSelected(int l, int e) {
                manualLineLock = l != lineIndex;
                playEpisode(l, e, false);
            }

            @Override
            public void onLineSelected(int l) {
            }
        });
        new GlassDialog.Builder(this)
                .title("选集")
                .content(gridView)
                .bottomSheet(true)
                .show();
    }

    private void toggleBars() {
        setBarsVisible(!barsVisible);
        if (barsVisible) {
            scheduleHideBars();
        }
    }

    private void setBarsVisible(boolean visible) {
        barsVisible = visible;
        topBar.setVisibility(visible ? View.VISIBLE : View.GONE);
        bottomBar.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private void scheduleHideBars() {
        handler.removeCallbacks(hideBarsRunnable);
        if (player != null && player.isPlaying()) {
            handler.postDelayed(hideBarsRunnable, 4000);
        }
    }

    private void updateProgressUi() {
        if (player == null || seeking) {
            return;
        }
        long duration = player.getDuration();
        long position = player.getCurrentPosition();
        if (duration > 0) {
            seekBar.setEnabled(true);
            seekBar.setProgress((int) (position * 1000 / duration));
            durationView.setText(formatTime(duration));
        } else {
            seekBar.setEnabled(false);
            durationView.setText("--:--");
        }
        currentTimeView.setText(formatTime(position));
    }

    private void saveProgress(boolean ended) {
        if (player == null || item == null || lines.isEmpty()) {
            return;
        }
        if (!ended && !readyForEpisode) {
            return;
        }
        EpisodeParser.PlayLine line = lines.get(lineIndex);
        EpisodeParser.Episode ep = line.episodes.get(episodeIndex);
        long position = ended ? player.getDuration() : player.getCurrentPosition();
        long duration = player.getDuration();
        if (duration < 0) {
            duration = 0;
        }
        if (position < 0) {
            position = 0;
        }
        boolean watched = ended || (duration > 0 && position * 100 / duration >= 85);
        EpisodeProgress p = new EpisodeProgress();
        p.siteKey = siteKey;
        p.vodId = vodId;
        p.lineName = line.name;
        p.episodeName = ep.name;
        p.positionMs = position;
        p.durationMs = duration;
        p.watched = watched;
        progress.put(p.mapKey(), p);
        WatchEntry history = new WatchEntry();
        history.siteKey = siteKey;
        history.vodId = vodId;
        history.name = item.name;
        history.pic = item.pic;
        history.lineName = line.name;
        history.episodeName = ep.name;
        history.positionMs = position;
        history.durationMs = duration;
        App.io().execute(() -> {
            repository.dao().upsertEpisodeProgress(p);
            repository.dao().upsertHistory(history);
        });
    }

    private void showError(String message) {
        bufferingView.setVisibility(View.GONE);
        errorText.setText(message == null || message.isEmpty() ? "播放失败" : message);
        errorOverlay.setVisibility(View.VISIBLE);
        setBarsVisible(true);
    }

    static String formatTime(long ms) {
        if (ms < 0) {
            ms = 0;
        }
        long totalSeconds = ms / 1000;
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        if (hours > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%02d:%02d", minutes, seconds);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (player != null) {
            wasPlaying = player.getPlayWhenReady();
            saveProgress(false);
            player.pause();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        setupFullscreen();
        if (player != null && wasPlaying) {
            player.play();
        }
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        if (player != null) {
            saveProgress(false);
            player.release();
            player = null;
        }
        super.onDestroy();
    }
}
