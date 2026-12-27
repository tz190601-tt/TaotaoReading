package com.taotao.wanxiang.video;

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

import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.VideoSize;
import androidx.media3.datasource.DataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;

import com.taotao.wanxiang.R;
import com.taotao.wanxiang.glass.GlassBar;
import com.taotao.wanxiang.glass.blur.BlurTarget;
import com.taotao.wanxiang.ui.Design;
import com.taotao.wanxiang.ui.GlassDialog;
import com.taotao.wanxiang.ui.Icons;
import com.taotao.wanxiang.ui.Widgets;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;
import com.taotao.wanxiang.util.Http;
import com.taotao.wanxiang.util.Prefs;

import com.taotao.wanxiang.util.UiCopy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class VideoPlayerActivity extends Activity {

    public static final String EXTRA_CONTINUE = "continueHistory";
    private final com.taotao.wanxiang.data.PlaybackTime watching =
            new com.taotao.wanxiang.data.PlaybackTime("video");
    public static final String EXTRA_SITE_KEY = "siteKey";
    public static final String EXTRA_VOD_ID = "vodId";
    public static final String EXTRA_LINE_INDEX = "lineIndex";
    public static final String EXTRA_EPISODE_INDEX = "episodeIndex";

    private static final float[] SPEEDS = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f};
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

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
    private final PlaybackSession session = new PlaybackSession();
    private ResumeResolver.Snapshot faultSnapshot;
    private ResumeResolver.Snapshot requestedResume;
    private ResumeResolver.Decision resumeDecision;
    private final java.util.concurrent.ExecutorService progressWriter =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private int speedIndex = 2;
    private int qualityHeight;
    private boolean barsVisible = true;
    private boolean destroyed;
    private int videoWidth;
    private int videoHeight;
    private float videoPixelRatio = 1f;
    private FrameLayout videoRoot;
    private android.view.GestureDetector detector;
    private android.view.ScaleGestureDetector scaleDetector;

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
    private boolean probeExhausted;
    private boolean locked;
    private int aspectMode;
    private float pinchScale = 1f;
    private TextView gestureLabel;
    private ImageView lockButton;
    private TextView subtitleView;
    private LinearLayout countdownCard;
    private TextView countdownTitle;
    private TextView countdownSeconds;
    private final VideoPlaybackLogic.Countdown countdown =
            new VideoPlaybackLogic.Countdown();
    private boolean autoNextEnabled = true;
    private Map<String, VideoPlaybackLogic.SkipMemory> skipMemoryMap =
            new LinkedHashMap<>();
    private boolean introAutoDone;
    private boolean outroAutoDone;
    private long lastPositionMs = -1;
    private String skipEpisodeKey = "";
    private List<SrtParser.Cue> externalCues = new ArrayList<>();
    private long subtitleOffsetMs;
    private Map<String, Long> subtitleOffsetMap = new LinkedHashMap<>();
    private String externalCueEpisodeKey = "";
    private boolean subtitleOffExplicit;
    private String lastSubtitleText = "";
    private static final int REQUEST_SUBTITLE = 7301;
    private static final String PREF_AUTO_NEXT = "video_auto_next";
    private static final String PREF_SKIP_MEMORY = "video_skip_memory";
    private static final String PREF_SUBTITLE_OFFSET = "video_subtitle_offset_ms";
    private static final String PREF_SUBTITLE_OFFSETS = "video_subtitle_offsets";
    private static final String PREF_SPEED_INDEX = "video_speed_index";
    private static final String PREF_QUALITY_HEIGHT = "video_quality_height";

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
        if (getResources().getConfiguration().smallestScreenWidthDp < 600 && !isInMultiWindowMode()) {
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        repository = new VideoRepository(this);
        autoNextEnabled = Prefs.getBool(this, PREF_AUTO_NEXT, true);
        skipMemoryMap = VideoPlaybackLogic.decodeSkipMemory(
                Prefs.getString(this, PREF_SKIP_MEMORY, ""));
        subtitleOffsetMap = VideoPlaybackLogic.decodeSubtitleOffsets(
                Prefs.getString(this, PREF_SUBTITLE_OFFSETS, ""));
        speedIndex = VideoPlaybackLogic.sanitizeSpeedIndex(
                Prefs.getInt(this, PREF_SPEED_INDEX, 2), SPEEDS.length);
        qualityHeight = VideoPlaybackLogic.sanitizeQualityHeight(
                Prefs.getInt(this, PREF_QUALITY_HEIGHT, 0));
        Intent intent = getIntent();
        siteKey = nn(intent.getStringExtra(EXTRA_SITE_KEY));
        vodId = nn(intent.getStringExtra(EXTRA_VOD_ID));
        lineIndex = intent.getIntExtra(EXTRA_LINE_INDEX, -1);
        episodeIndex = intent.getIntExtra(EXTRA_EPISODE_INDEX, -1);
        subtitleOffsetMs = VideoPlaybackLogic.subtitleOffsetFor(
                subtitleOffsetMap, siteKey, vodId,
                Prefs.getLong(this, PREF_SUBTITLE_OFFSET, 0));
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

        BlurTarget blurTarget = new BlurTarget(this) {
            @Override
            public boolean dispatchTouchEvent(android.view.MotionEvent event) {
                if (locked) return true;
                scaleDetector.onTouchEvent(event);
                detector.onTouchEvent(event);
                handleDrag(event);
                return true;
            }
        };
        root.addView(blurTarget, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        surfaceView = new TextureView(this);
        surfaceView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> updatePip());
        FrameLayout.LayoutParams surfaceLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER);
        blurTarget.addView(surfaceView, surfaceLp);
        videoRoot = blurTarget;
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
        back.setContentDescription("返回");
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
        currentTimeView.setGravity(Gravity.CENTER);
        currentTimeView.setMinWidth(Dimen.dp(this, 44));
        seekRow.addView(currentTimeView);
        seekBar = new SeekBar(this);
        seekBar.setMax(1000);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser && player != null && player.getDuration() > 0) {
                    currentTimeView.setText(formatTime(VideoPlaybackLogic.seekTargetMs(player.getDuration(), p)));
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
                cancelCountdown(false);
                if (player != null && player.getDuration() > 0) {
                    seekByUser(VideoPlaybackLogic.seekTargetMs(
                            player.getDuration(), s.getProgress()));
                    saveProgress(false);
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
        durationView.setGravity(Gravity.CENTER);
        durationView.setMinWidth(Dimen.dp(this, 44));
        seekRow.addView(durationView);
        botIn.addView(seekRow);

        LinearLayout controlRow = new LinearLayout(this);
        controlRow.setOrientation(LinearLayout.HORIZONTAL);
        controlRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView prevButton = barIcon(Icons.PREV);
        prevButton.setContentDescription("上一集");
        prevButton.setOnClickListener(v -> playEpisode(lineIndex, episodeIndex - 1, false));
        controlRow.addView(prevButton);
        playPauseButton = barIcon(Icons.PAUSE);
        playPauseButton.setContentDescription("播放或暂停");
        playPauseButton.setOnClickListener(v -> togglePlayPause());
        controlRow.addView(playPauseButton);
        ImageView nextButton = barIcon(Icons.NEXT);
        nextButton.setContentDescription("下一集");
        nextButton.setOnClickListener(v -> playEpisode(lineIndex, episodeIndex + 1, false));
        controlRow.addView(nextButton);
        View spacer = new View(this);
        controlRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        speedButton = barText(speedLabel(SPEEDS[speedIndex]));
        speedButton.setOnClickListener(v -> cycleSpeed());
        controlRow.addView(speedButton);
        TextView skipIntroButton = barText("片头");
        skipIntroButton.setOnClickListener(v -> skipIntro());
        controlRow.addView(skipIntroButton);
        TextView skipOutroButton = barText("片尾");
        skipOutroButton.setOnClickListener(v -> skipOutro());
        controlRow.addView(skipOutroButton);
        TextView settingsButton = barText("设置");
        settingsButton.setOnClickListener(v -> showPlaybackSettings());
        controlRow.addView(settingsButton);
        TextView aspectButton = barText("画幅");
        aspectButton.setOnClickListener(v -> cycleAspect());
        controlRow.addView(aspectButton);
        TextView episodesButton = barText("选集");
        episodesButton.setOnClickListener(v -> showEpisodePanel());
        controlRow.addView(episodesButton);
        TextView lockBarButton = barText("锁定");
        lockBarButton.setOnClickListener(v -> setLocked(true));
        controlRow.addView(lockBarButton);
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
        errorOverlay.setClickable(true);
        errorOverlay.setBackgroundColor(0xCC000000);
        errorOverlay.setVisibility(View.GONE);
        errorText = Widgets.text(this, "播放失败", Design.TEXT_BODY, Color.WHITE, true);
        errorText.setGravity(Gravity.CENTER);
        errorText.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        int errPad = Dimen.dp(this, Design.SPACE_PAGE);
        errorText.setPadding(errPad, 0, errPad, 0);
        LinearLayout.LayoutParams errorTextLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        errorOverlay.addView(errorText, errorTextLp);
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
        pickButton.setTextColor(Color.WHITE);
        pickButton.setBackground(Widgets.roundedBg(0x33FFFFFF, Design.RADIUS_PILL, this));
        LinearLayout.LayoutParams pickLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pickLp.leftMargin = Dimen.dp(this, Design.SPACE_ITEM);
        pickButton.setLayoutParams(pickLp);
        pickButton.setOnClickListener(v -> showEpisodePanel());
        errorButtons.addView(pickButton);
        errorOverlay.addView(errorButtons, errorButtonsLp);
        root.addView(errorOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        gestureLabel = Widgets.text(this, "", Design.TEXT_HEADING, Color.WHITE, true);
        gestureLabel.setGravity(Gravity.CENTER);
        gestureLabel.setBackground(Widgets.roundedBg(0x66000000, Design.RADIUS_PILL, this));
        gestureLabel.setPadding(Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_SM),
                Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_SM));
        gestureLabel.setVisibility(View.GONE);
        root.addView(gestureLabel, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));

        lockButton = barIcon(Icons.LOCK);
        lockButton.setContentDescription("解锁");
        lockButton.setBackground(Widgets.roundedBg(0x66000000, Design.RADIUS_PILL, this));
        lockButton.setVisibility(View.GONE);
        lockButton.setOnClickListener(v -> setLocked(false));
        FrameLayout.LayoutParams lockLp = new FrameLayout.LayoutParams(
                Dimen.dp(this, 48), Dimen.dp(this, 48), Gravity.BOTTOM | Gravity.END);
        lockLp.setMargins(0, 0, Dimen.dp(this, Design.SPACE_ITEM),
                Dimen.dp(this, Design.SPACE_SECTION));
        root.addView(lockButton, lockLp);

        subtitleView = Widgets.text(this, "", Design.TEXT_HEADING, Color.WHITE, true);
        subtitleView.setGravity(Gravity.CENTER);
        subtitleView.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        subtitleView.setBackground(Widgets.roundedBg(0x66000000, Design.RADIUS_BUTTON, this));
        subtitleView.setPadding(Dimen.dp(this, Design.SPACE_ITEM),
                Dimen.dp(this, Design.SPACE_SM), Dimen.dp(this, Design.SPACE_ITEM),
                Dimen.dp(this, Design.SPACE_SM));
        subtitleView.setVisibility(View.GONE);
        FrameLayout.LayoutParams subtitleLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        subtitleLp.setMargins(Dimen.dp(this, Design.SPACE_SECTION), 0,
                Dimen.dp(this, Design.SPACE_SECTION), Dimen.dp(this, 96));
        root.addView(subtitleView, subtitleLp);

        countdownCard = new LinearLayout(this);
        countdownCard.setOrientation(LinearLayout.VERTICAL);
        countdownCard.setBackground(Widgets.roundedBg(0xCC000000, Design.RADIUS_CARD, this));
        countdownCard.setPadding(Dimen.dp(this, Design.SPACE_ITEM),
                Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_ITEM),
                Dimen.dp(this, Design.SPACE_ITEM));
        countdownCard.setVisibility(View.GONE);
        countdownTitle = Widgets.text(this, "", Design.TEXT_BODY, Color.WHITE, true);
        countdownTitle.setSingleLine(true);
        countdownTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        countdownCard.addView(countdownTitle);
        LinearLayout countdownRow = new LinearLayout(this);
        countdownRow.setOrientation(LinearLayout.HORIZONTAL);
        countdownRow.setGravity(Gravity.CENTER_VERTICAL);
        countdownSeconds = Widgets.text(this, "", Design.TEXT_SUB, 0xCCFFFFFF, false);
        countdownRow.addView(countdownSeconds);
        View countdownSpacer = new View(this);
        countdownRow.addView(countdownSpacer, new LinearLayout.LayoutParams(0, 1, 1f));
        TextView cancelNext = barText("取消");
        cancelNext.setOnClickListener(v -> cancelCountdown(true));
        countdownRow.addView(cancelNext);
        TextView playNextNow = barText("立即播放");
        playNextNow.setOnClickListener(v -> fireCountdown());
        countdownRow.addView(playNextNow);
        LinearLayout.LayoutParams countdownRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        countdownRowLp.topMargin = Dimen.dp(this, Design.SPACE_SM);
        countdownCard.addView(countdownRow, countdownRowLp);
        FrameLayout.LayoutParams countdownLp = new FrameLayout.LayoutParams(
                Dimen.dp(this, 320), FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        countdownLp.setMargins(0, 0, Dimen.dp(this, Design.SPACE_ITEM),
                Dimen.dp(this, 96));
        root.addView(countdownCard, countdownLp);

        installGestures();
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
        t.setSingleLine(true);
        t.setPadding(Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_SM),
                Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_SM));
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    private final com.taotao.wanxiang.music.AudioOwnership.Listener ownershipListener =
            newOwner -> {
                if (newOwner == com.taotao.wanxiang.music.AudioOwnership.OWNER_MUSIC
                        && player != null && player.isPlaying()) {
                    runOnUiThread(() -> {
                        if (player != null && player.isPlaying()) player.pause();
                    });
                }
            };

    @OptIn(markerClass = UnstableApi.class)
    private void initPlayer() {
        com.taotao.wanxiang.music.AudioOwnership.addListener(ownershipListener);
        DefaultTrackSelector trackSelector = new DefaultTrackSelector(this);
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(15000, 50000, 2500, 5000)
                .build();
        player = new ExoPlayer.Builder(this)
                .setTrackSelector(trackSelector)
                .setLoadControl(loadControl)
                .build();
        player.setVideoTextureView(surfaceView);
        applyQualityHeight();
        player.setPlaybackSpeed(SPEEDS[speedIndex]);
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
                    if (session.onReady()) {
                        errorOverlay.setVisibility(View.GONE);
                        long resume = session.consumeResume();
                        if (resume > 0 && ResumeResolver.acceptsDuration(
                                resumeDecision, player.getDuration())) {
                            player.seekTo(resume);
                        }
                        scheduleHideBars();
                    }
                }
                if (state == Player.STATE_ENDED) {
                    if (session.onEnded()
                            == PlaybackSession.EndedDecision.SAVE_AND_ADVANCE) {
                        saveProgress(true);
                        onEpisodeEnded();
                    }
                }
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                watching.update(VideoPlayerActivity.this, isPlaying && !destroyed);
                updatePip();
                playPauseButton.setImageDrawable(Icons.of(VideoPlayerActivity.this,
                        isPlaying ? Icons.PAUSE : Icons.PLAY, Color.WHITE, 24));
                if (isPlaying) {
                    com.taotao.wanxiang.music.MusicPlayer.pauseForExternal(
                            VideoPlayerActivity.this,
                            com.taotao.wanxiang.music.AudioOwnership.OWNER_VIDEO);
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
                if (session.onError() == PlaybackSession.ErrorDecision.HANDLE) {
                    handlePlayError(error);
                }
            }

            @Override
            public void onVideoSizeChanged(VideoSize videoSize) {
                videoWidth = videoSize.width;
                videoHeight = videoSize.height;
                videoPixelRatio = videoSize.pixelWidthHeightRatio;
                fitSurface();
                updatePip();
            }

            @Override
            public void onCues(CueGroup cueGroup) {
                if (!externalCues.isEmpty()) {
                    return;
                }
                StringBuilder text = new StringBuilder();
                for (Cue cue : cueGroup.cues) {
                    if (cue.text != null && cue.text.length() > 0) {
                        if (text.length() > 0) {
                            text.append('\n');
                        }
                        text.append(cue.text);
                    }
                }
                setSubtitleText(text.toString());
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
        if (aspectMode == 2) {
            w = rootW;
            h = rootH;
        } else if (aspectMode == 1) {
            if (h < rootH) {
                h = rootH;
                w = (int) (rootH * aspect);
            }
        } else if (h > rootH) {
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
                    App.onMain(() -> showError(UiCopy.fail("加载", e)));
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
                if (getIntent().getBooleanExtra(EXTRA_CONTINUE, false)) {
                    ContinueTarget target = ContinueTarget.resolve(history, lines);
                    if (target == null) {
                        Widgets.toast(this, "请重新选择剧集");
                        startActivity(new Intent(this, VideoDetailActivity.class)
                                .putExtra(EXTRA_SITE_KEY, siteKey).putExtra(EXTRA_VOD_ID, vodId));
                        finish();
                        return;
                    }
                    lineIndex = target.line;
                    episodeIndex = target.episode;
                    requestedResume = target.resume;
                } else {
                    resolveStartPosition(history);
                }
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
                int byName = -1;
                for (int i = 0; i < lines.size(); i++) {
                    if (lines.get(i).name.equals(history.lineName)) {
                        byName = i;
                        break;
                    }
                }
                if (byName >= 0) {
                    lineIndex = byName;
                } else {
                    for (int i = 0; i < lines.size(); i++) {
                        EpisodeParser.PlayLine candidate = lines.get(i);
                        if (EpisodeMatcher.match(history.episodeName,
                                candidate.episodes.size(), candidate.episodes) >= 0) {
                            lineIndex = i;
                            break;
                        }
                    }
                }
            }
        }
        EpisodeParser.PlayLine line = lines.get(lineIndex);
        if (episodeIndex < 0 || episodeIndex >= line.episodes.size()) {
            episodeIndex = 0;
            if (history != null) {
                int idx = EpisodeMatcher.match(history.episodeName,
                        line.episodes.size(), line.episodes);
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
            probeExhausted = false;
        }
        beginEpisodeRequest(targetLine, targetEpisode, fromFailover);
        if (!fromFailover && !manualLineLock) {
            startProbing(targetLine, targetEpisode);
            return;
        }
        playEpisodeDirect(targetLine, targetEpisode, fromFailover, null, null);
    }

    private void beginEpisodeRequest(int targetLine, int targetEpisode,
                                     boolean fromFailover) {
        cancelCountdown(false);
        faultSnapshot = null;
        if (session.canSaveProgress()) {
            if (fromFailover) {
                faultSnapshot = new ResumeResolver.Snapshot(
                        Math.max(0, player.getCurrentPosition()),
                        Math.max(0, player.getDuration()));
            }
            saveProgress(false);
        }
        session.requestSwitch();
        player.stop();
        lineIndex = targetLine;
        episodeIndex = targetEpisode;
        EpisodeParser.PlayLine line = lines.get(targetLine);
        episodeView.setText(episodeView.getContext().getString(R.string.episode_title,
                line.name, line.episodes.get(targetEpisode).name));
        errorOverlay.setVisibility(View.GONE);
        bufferingView.setVisibility(View.VISIBLE);
    }

    private static class ProbeHit {
        final String url;
        final Map<String, String> headers;

        ProbeHit(String url, Map<String, String> headers) {
            this.url = url;
            this.headers = headers;
        }
    }

    private static class HeaderVariant {
        final Map<String, String> headers;
        final String referer;
        final String userAgent;

        HeaderVariant(Map<String, String> headers, String referer, String userAgent) {
            this.headers = headers;
            this.referer = referer;
            this.userAgent = userAgent;
        }
    }

    private class ProbeSession {
        int targetLine;
        int targetEpisode;
        int reqGeneration;
        String episodeName = "";
        String siblingPageUrl = "";
        List<Integer> candidates = new ArrayList<>();
        List<Integer> directCandidates = new ArrayList<>();
        List<Integer> parseCandidates = new ArrayList<>();
        Map<Integer, Integer> episodeIndexByCandidate = new LinkedHashMap<>();
        long deadline;
        java.util.concurrent.atomic.AtomicBoolean decided =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        java.util.concurrent.ExecutorService pool;
    }

    private void startProbing(int targetLine, int targetEpisode) {
        final String episodeName = lines.get(targetLine).episodes.get(targetEpisode).name;
        final List<Integer> candidates = LineProber.orderCandidates(
                lines, targetLine, episodeName, null);
        if (candidates.isEmpty()) {
            playEpisodeDirect(targetLine, targetEpisode, false, null, null);
            return;
        }
        ProbeSession probe = new ProbeSession();
        probe.targetLine = targetLine;
        probe.targetEpisode = targetEpisode;
        probe.reqGeneration = session.generation();
        probe.episodeName = episodeName;
        probe.candidates = candidates;
        probe.deadline = System.currentTimeMillis() + LineProber.TOTAL_TIMEOUT_MS;
        probe.pool = java.util.concurrent.Executors.newFixedThreadPool(
                LineProber.MAX_PARALLEL);
        int targetSize = lines.get(targetLine).episodes.size();
        for (int candidate : candidates) {
            int epIdx = candidate == targetLine ? targetEpisode
                    : EpisodeMatcher.match(episodeName, targetSize,
                            lines.get(candidate).episodes);
            if (epIdx < 0) {
                continue;
            }
            probe.episodeIndexByCandidate.put(candidate, epIdx);
            EpisodeParser.Episode ep = lines.get(candidate).episodes.get(epIdx);
            if (ep.direct) {
                probe.directCandidates.add(candidate);
            } else {
                probe.parseCandidates.add(candidate);
                if (probe.siblingPageUrl.isEmpty()) {
                    probe.siblingPageUrl = ep.url;
                }
            }
        }
        if (probe.directCandidates.isEmpty() && probe.parseCandidates.isEmpty()) {
            probe.pool.shutdownNow();
            playEpisodeDirect(targetLine, targetEpisode, false, null, null);
            return;
        }
        handler.postDelayed(() -> failProbing(probe), LineProber.TOTAL_TIMEOUT_MS);
        launchDirectPhase(probe);
    }

    private void launchDirectPhase(ProbeSession session) {
        if (session.decided.get()) {
            return;
        }
        if (session.directCandidates.isEmpty()) {
            launchParseStaticPhase(session);
            return;
        }
        java.util.concurrent.atomic.AtomicInteger remaining =
                new java.util.concurrent.atomic.AtomicInteger(
                        session.directCandidates.size());
        for (final int candidate : session.directCandidates) {
            session.pool.execute(() -> {
                ProbeHit hit = null;
                try {
                    if (!session.decided.get()
                            && System.currentTimeMillis() < session.deadline) {
                        hit = probeDirect(session, candidate);
                    }
                } catch (Exception ignored) {

                }
                if (hit != null && decideHit(session, candidate, hit)) {
                    return;
                }
                if (remaining.decrementAndGet() == 0 && !session.decided.get()) {
                    launchParseStaticPhase(session);
                }
            });
        }
    }

    private void launchParseStaticPhase(ProbeSession session) {
        if (session.decided.get()) {
            return;
        }
        if (session.parseCandidates.isEmpty()) {
            failProbing(session);
            return;
        }
        java.util.concurrent.atomic.AtomicInteger remaining =
                new java.util.concurrent.atomic.AtomicInteger(
                        session.parseCandidates.size());
        for (final int candidate : session.parseCandidates) {
            session.pool.execute(() -> {
                ProbeHit hit = null;
                try {
                    if (!session.decided.get()
                            && System.currentTimeMillis() < session.deadline) {
                        hit = probeParseStatic(session, candidate);
                    }
                } catch (Exception ignored) {

                }
                if (hit != null && decideHit(session, candidate, hit)) {
                    return;
                }
                if (remaining.decrementAndGet() == 0 && !session.decided.get()) {
                    launchSniffPhase(session);
                }
            });
        }
    }

    private void launchSniffPhase(ProbeSession session) {
        if (session.decided.get()) {
            return;
        }
        if (session.parseCandidates.isEmpty()) {
            failProbing(session);
            return;
        }
        session.pool.execute(() -> {
            for (int candidate : session.parseCandidates) {
                if (session.decided.get()
                        || System.currentTimeMillis() >= session.deadline) {
                    return;
                }
                ProbeHit hit = null;
                try {
                    hit = probeParseSniff(session, candidate);
                } catch (Exception ignored) {

                }
                if (hit != null && decideHit(session, candidate, hit)) {
                    return;
                }
            }
            failProbing(session);
        });
    }

    private boolean decideHit(ProbeSession probe, int candidate, ProbeHit hit) {
        if (System.currentTimeMillis() >= probe.deadline) {
            return false;
        }
        if (!probe.decided.compareAndSet(false, true)) {
            return false;
        }
        final int epIdx = probe.episodeIndexByCandidate.get(candidate);
        App.onMain(() -> {
            probe.pool.shutdownNow();
            if (destroyed || !session.isCurrent(probe.reqGeneration)) {
                return;
            }
            playEpisodeDirect(candidate, epIdx, true, hit.url, hit.headers);
        });
        return true;
    }

    private void failProbing(ProbeSession probe) {
        if (!probe.decided.compareAndSet(false, true)) {
            return;
        }
        App.onMain(() -> {
            probe.pool.shutdownNow();
            if (destroyed || !session.isCurrent(probe.reqGeneration)) {
                return;
            }
            probeExhausted = true;
            for (int c : probe.candidates) {
                triedLines.add(c);
            }
            playEpisodeDirect(probe.targetLine, probe.targetEpisode, true,
                    null, null);
        });
    }

    private ProbeHit probeDirect(ProbeSession session, int candidate) {
        int epIdx = session.episodeIndexByCandidate.get(candidate);
        EpisodeParser.Episode ep = lines.get(candidate).episodes.get(epIdx);
        String key = LineProber.cacheKey(siteKey, vodId, session.episodeName,
                lines.get(candidate).name);
        String[] cached = LineProber.cachedValue(key, System.currentTimeMillis());
        if (cached != null && !cached[0].isEmpty()) {
            return new ProbeHit(cached[0], headersFromCache(cached));
        }
        String https = GuardedHttpLogic.enforceHttps(ep.url);
        if (https == null) {
            return null;
        }
        for (HeaderVariant variant : headerLadder(https, "", session.siblingPageUrl)) {
            if (System.currentTimeMillis() >= session.deadline) {
                return null;
            }
            if (LineProber.probe(https, variant.headers, LineProber.guardedFetcher())) {
                LineProber.markOk(key, System.currentTimeMillis(), https,
                        variant.referer, variant.userAgent);
                return new ProbeHit(https, variant.headers);
            }
        }
        return null;
    }

    private ProbeHit probeParseStatic(ProbeSession session, int candidate) {
        int epIdx = session.episodeIndexByCandidate.get(candidate);
        EpisodeParser.Episode ep = lines.get(candidate).episodes.get(epIdx);
        String key = LineProber.cacheKey(siteKey, vodId, session.episodeName,
                lines.get(candidate).name);
        String[] cached = LineProber.cachedValue(key, System.currentTimeMillis());
        if (cached != null && !cached[0].isEmpty()) {
            return new ProbeHit(cached[0], headersFromCache(cached));
        }
        List<ParseFallback.Resolved> resolvedCandidates =
                ParseFallback.resolveStaticCandidates(ep.url,
                        repository.parsesFor(site), CmsClient.headersOf(site));
        for (ParseFallback.Resolved resolved : resolvedCandidates) {
            String https = GuardedHttpLogic.enforceHttps(resolved.mediaUrl);
            if (https == null) {
                continue;
            }
            for (HeaderVariant variant : headerLadder(https, resolved.referer, ep.url)) {
                if (System.currentTimeMillis() >= session.deadline) {
                    return null;
                }
                if (LineProber.probe(https, variant.headers,
                        LineProber.guardedFetcher())) {
                    LineProber.markOk(key, System.currentTimeMillis(), https,
                            variant.referer, variant.userAgent);
                    return new ProbeHit(https, variant.headers);
                }
            }
        }
        return null;
    }

    private ProbeHit probeParseSniff(ProbeSession session, int candidate) {
        int epIdx = session.episodeIndexByCandidate.get(candidate);
        EpisodeParser.Episode ep = lines.get(candidate).episodes.get(epIdx);
        long remaining = session.deadline - System.currentTimeMillis();
        if (remaining <= 0) {
            return null;
        }
        ParseFallback.Resolved resolved = ParseFallback.resolveSniff(ep.url,
                CmsClient.headersOf(site), (int) Math.min(8000, remaining));
        if (resolved == null || resolved.mediaUrl == null) {
            return null;
        }
        String https = GuardedHttpLogic.enforceHttps(resolved.mediaUrl);
        if (https == null) {
            return null;
        }
        String key = LineProber.cacheKey(siteKey, vodId, session.episodeName,
                lines.get(candidate).name);
        for (HeaderVariant variant : headerLadder(https, resolved.referer, ep.url)) {
            if (System.currentTimeMillis() >= session.deadline) {
                return null;
            }
            if (LineProber.probe(https, variant.headers, LineProber.guardedFetcher())) {
                LineProber.markOk(key, System.currentTimeMillis(), https,
                        variant.referer, variant.userAgent);
                return new ProbeHit(https, variant.headers);
            }
        }
        return null;
    }

    private Map<String, String> headersFromCache(String[] cached) {
        Map<String, String> headers = buildHeaders(cached[0], cached[1]);
        if (cached[2] != null && !cached[2].isEmpty()) {
            headers.put("User-Agent", cached[2]);
        }
        return headers;
    }

    private List<HeaderVariant> headerLadder(String url, String pageReferer,
                                             String siblingPageUrl) {
        List<HeaderVariant> out = new ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        Map<String, String> base = buildHeaders(url, "");
        addVariant(out, seen, withoutReferer(base), "",
                headerValue(base, "User-Agent"));
        String apiRef = site.effectiveApi != null && !site.effectiveApi.isEmpty()
                ? site.effectiveApi : site.api;
        String siteReferer = originOf(apiRef);
        if (!siteReferer.isEmpty()) {
            addVariant(out, seen, withReferer(base, siteReferer + "/"),
                    siteReferer + "/", headerValue(base, "User-Agent"));
        }
        String manifestReferer = originOf(url);
        if (!manifestReferer.isEmpty()) {
            addVariant(out, seen, withReferer(base, manifestReferer + "/"),
                    manifestReferer + "/", headerValue(base, "User-Agent"));
        }
        if (pageReferer != null && !pageReferer.isEmpty()) {
            addVariant(out, seen, withReferer(base, pageReferer), pageReferer,
                    headerValue(base, "User-Agent"));
        }
        if (siblingPageUrl != null && !siblingPageUrl.isEmpty()) {
            addVariant(out, seen, withReferer(base, siblingPageUrl), siblingPageUrl,
                    headerValue(base, "User-Agent"));
        }
        String genericReferer = pageReferer != null && !pageReferer.isEmpty()
                ? pageReferer : siteReferer.isEmpty() ? "" : siteReferer + "/";
        Map<String, String> generic = genericReferer.isEmpty()
                ? new LinkedHashMap<>(base) : withReferer(base, genericReferer);
        generic.put("User-Agent", DESKTOP_UA);
        addVariant(out, seen, generic, genericReferer, DESKTOP_UA);
        return out;
    }

    private void addVariant(List<HeaderVariant> out, java.util.HashSet<String> seen,
                            Map<String, String> headers, String referer,
                            String userAgent) {
        String key = (referer == null ? "" : referer) + "\u0001"
                + (userAgent == null ? "" : userAgent);
        if (seen.add(key)) {
            out.add(new HeaderVariant(headers, referer == null ? "" : referer,
                    userAgent == null ? "" : userAgent));
        }
    }

    private Map<String, String> withoutReferer(Map<String, String> headers) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (!e.getKey().equalsIgnoreCase("Referer")) {
                out.put(e.getKey(), e.getValue());
            }
        }
        return out;
    }

    private Map<String, String> withReferer(Map<String, String> headers, String referer) {
        Map<String, String> out = withoutReferer(headers);
        out.put("Referer", referer);
        return out;
    }

    private String headerValue(Map<String, String> headers, String name) {
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey().equalsIgnoreCase(name)) {
                return e.getValue() == null ? "" : e.getValue();
            }
        }
        return "";
    }

    private String originOf(String url) {
        try {
            java.net.URL parsed = new java.net.URL(url);
            String origin = parsed.getProtocol() + "://" + parsed.getHost();
            if (parsed.getPort() > 0) {
                origin += ":" + parsed.getPort();
            }
            return origin;
        } catch (Exception e) {
            return "";
        }
    }

    private void playEpisodeDirect(int targetLine, int targetEpisode, boolean fromFailover,
                                   String resolvedUrl, Map<String, String> resolvedHeaders) {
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
        EpisodeParser.Episode ep = line.episodes.get(targetEpisode);
        episodeView.setText(episodeView.getContext().getString(R.string.episode_title,
                line.name, ep.name));
        errorOverlay.setVisibility(View.GONE);
        bufferingView.setVisibility(View.VISIBLE);
        String episodeKey = VideoPlaybackLogic.showKey(siteKey, vodId)
                + "\u0001" + ep.name;
        if (!episodeKey.equals(skipEpisodeKey)) {
            skipEpisodeKey = episodeKey;
            introAutoDone = false;
            outroAutoDone = false;
            lastPositionMs = -1;
            if (!externalCueEpisodeKey.equals(episodeKey)) {
                if (!externalCues.isEmpty()) {
                    externalCues = new ArrayList<>();
                    setSubtitleText("");
                    if (!subtitleOffExplicit) {
                        setTextTrackDisabled(false);
                    }
                }
            }
        }
        ResumeResolver.Snapshot snapshot = faultSnapshot != null ? faultSnapshot : requestedResume;
        requestedResume = null;
        faultSnapshot = null;
        resumeDecision = ResumeResolver.resolve(new ArrayList<>(progress.values()),
                siteKey, vodId, ep.name, line.name, snapshot);
        session.setResume(resumeDecision.positionMs);
        if (resolvedUrl != null) {
            prepareMedia(resolvedUrl, resolvedHeaders, targetLine, targetEpisode);
        } else if (ep.direct) {
            String url = GuardedHttpLogic.enforceHttps(ep.url);
            if (url == null) {
                handleLineUnavailable("该线路地址不是 https");
                return;
            }
            prepareMedia(url, "", targetLine, targetEpisode);
        } else {
            resolvePageEpisode(ep, targetLine, targetEpisode);
        }
    }

    private void resolvePageEpisode(EpisodeParser.Episode ep, int targetLine,
                                    int targetEpisode) {
        final String pageUrl = ep.url;
        final int reqGeneration = session.generation();
        App.io().execute(() -> {
            List<ParseService> parses = repository.parsesFor(site);
            ParseFallback.Resolved resolved = ParseFallback.resolve(pageUrl, parses,
                    CmsClient.headersOf(site));
            App.onMain(() -> {
                if (destroyed || !session.isCurrent(reqGeneration)) {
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
                prepareMedia(url, resolved.referer, targetLine, targetEpisode);
            });
        });
    }

    private Map<String, String> buildHeaders(String url, String referer) {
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
        return headers;
    }

    private void prepareMedia(String url, String referer, int loadLine, int loadEpisode) {
        prepareMedia(url, buildHeaders(url, referer), loadLine, loadEpisode);
    }

    @OptIn(markerClass = UnstableApi.class)
    private void prepareMedia(String url, Map<String, String> resolvedHeaders,
                              int loadLine, int loadEpisode) {
        Map<String, String> headers = resolvedHeaders == null
                ? buildHeaders(url, "") : new LinkedHashMap<>(resolvedHeaders);
        DataSource.Factory factory = new GuardedHttpDataSource.Factory(headers);
        MediaItem mediaItem = MediaItem.fromUri(url);
        MediaSource source;
        if (EpisodeParser.isHlsUrl(url)) {
            source = new HlsMediaSource.Factory(factory).createMediaSource(mediaItem);
        } else {
            source = new ProgressiveMediaSource.Factory(factory).createMediaSource(mediaItem);
        }
        EpisodeParser.PlayLine line = lines.get(loadLine);
        session.beginLoad(loadLine, loadEpisode, line.name,
                line.episodes.get(loadEpisode).name);
        player.setMediaSource(source);
        player.prepare();
        player.setPlaybackSpeed(SPEEDS[speedIndex]);
        player.setPlayWhenReady(session.shouldPlay());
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
        if (probeExhausted) {
            showError("所有线路均不可用，请稍后再试");
            return;
        }
        showError(manualLineLock ? reason : reason + "，可切换线路重试");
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
                resolvePageEpisode(ep, lineIndex, episodeIndex);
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
        final int reqGeneration = session.generation();
        App.io().execute(() -> {
            try {
                VodItem fresh = repository.client().detail(site, vodId);
                App.onMain(() -> {
                    if (destroyed || !session.isCurrent(reqGeneration)) {
                        return;
                    }
                    item = fresh;
                    VideoItemCache.put(siteKey, item);
                    lines = item.lines();
                    if (lines.isEmpty()) {
                        showError("该片暂无播放线路");
                        return;
                    }
                    int[] target = findRefetchedTarget(currentLineName,
                            currentEpisodeName);
                    if (target == null) {
                        showError("该线路无此集");
                        return;
                    }
                    playEpisode(target[0], target[1], true);
                });
            } catch (Exception e) {
                App.onMain(() -> {
                    if (destroyed || !session.isCurrent(reqGeneration)) {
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

    private int[] findRefetchedTarget(String lineName, String episodeName) {
        for (int i = 0; i < lines.size(); i++) {
            EpisodeParser.PlayLine candidate = lines.get(i);
            if (candidate.name.equals(lineName)) {
                int idx = EpisodeMatcher.match(episodeName,
                        candidate.episodes.size(), candidate.episodes);
                if (idx >= 0) {
                    return new int[]{i, idx};
                }
                break;
            }
        }
        if (manualLineLock) {
            return null;
        }
        for (int i = 0; i < lines.size(); i++) {
            EpisodeParser.PlayLine candidate = lines.get(i);
            int idx = EpisodeMatcher.match(episodeName,
                    candidate.episodes.size(), candidate.episodes);
            if (idx >= 0) {
                return new int[]{i, idx};
            }
        }
        return null;
    }

    private boolean tryNextDirectLine() {
        EpisodeParser.PlayLine current = lines.get(lineIndex);
        String episodeName = current.episodes.get(episodeIndex).name;
        int targetSize = current.episodes.size();
        triedLines.add(lineIndex);
        for (int i = 0; i < lines.size(); i++) {
            if (i == lineIndex || triedLines.contains(i)) {
                continue;
            }
            EpisodeParser.PlayLine candidate = lines.get(i);
            if (!candidate.hasDirect()) {
                continue;
            }
            int idx = EpisodeMatcher.match(episodeName, targetSize, candidate.episodes);
            if (idx < 0) {
                continue;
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
        int line = session.loadedLine();
        int episode = session.loadedEpisode();
        if (line < 0 || line >= lines.size()) {
            setBarsVisible(true);
            return;
        }
        if (episode + 1 < lines.get(line).episodes.size()) {
            playEpisode(line, episode + 1, false);
        } else {
            setBarsVisible(true);
        }
    }

    private void togglePlayPause() {
        if (player == null) {
            return;
        }
        cancelCountdown(false);
        session.setUserIntent(!session.userIntent());
        applyPlayIntent();
        if (!session.userIntent()) {
            saveProgress(false);
        }
    }

    private void applyPlayIntent() {
        if (player != null) {
            player.setPlayWhenReady(session.shouldPlay());
        }
    }

    private static String speedLabel(float speed) {
        return String.format(Locale.US, "%.2gx", speed).replace(".00", ".0");
    }

    private void cycleSpeed() {
        speedIndex = (speedIndex + 1) % SPEEDS.length;
        float speed = SPEEDS[speedIndex];
        speedButton.setText(speedLabel(speed));
        Prefs.putInt(this, PREF_SPEED_INDEX, speedIndex);
        if (player != null) {
            player.setPlaybackSpeed(speed);
        }
    }

    private void applyQualityHeight() {
        if (player == null) {
            return;
        }
        androidx.media3.common.TrackSelectionParameters.Builder builder =
                player.getTrackSelectionParameters().buildUpon();
        if (qualityHeight > 0) {
            builder.setMaxVideoSize(Integer.MAX_VALUE, qualityHeight);
        } else {
            builder.clearVideoSizeConstraints();
        }
        player.setTrackSelectionParameters(builder.build());
    }

    private void showEpisodePanel() {
        EpisodeGridView gridView = new EpisodeGridView(this, 8);
        int gridLine = session.hasLoadedMedia() ? session.loadedLine() : lineIndex;
        int gridEpisode = session.hasLoadedMedia() ? session.loadedEpisode() : episodeIndex;
        gridView.setLines(lines, progress, gridLine, gridEpisode);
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
        if (locked) {
            return;
        }
        setBarsVisible(!barsVisible);
        if (barsVisible) {
            scheduleHideBars();
        }
    }

    private void setBarsVisible(boolean visible) {
        if (locked && visible) {
            return;
        }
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
        if (player == null) {
            return;
        }
        long duration = player.getDuration();
        long position = player.getCurrentPosition();
        if (!seeking) {
            maybeAutoSkip(position, duration);
            if (!externalCues.isEmpty()) {
                setSubtitleText(SrtParser.cueTextAt(
                        externalCues, position, subtitleOffsetMs));
            }
        }
        lastPositionMs = position;
        if (seeking) {
            return;
        }
        if (duration > 0) {
            seekBar.setEnabled(true);
            seekBar.setProgress(VideoPlaybackLogic.progressPermille(position, duration));
            durationView.setText(formatTime(duration));
        } else {
            seekBar.setEnabled(false);
            durationView.setText("--:--");
        }
        currentTimeView.setText(formatTime(position));
    }

    private void saveProgress(boolean ended) {
        watching.update(this, !destroyed && !ended && player != null && player.isPlaying());
        if (player == null || item == null) {
            return;
        }
        if (!session.canSaveProgress()) {
            return;
        }
        long duration = Math.max(0, player.getDuration());
        long position = ended ? duration : Math.max(0, player.getCurrentPosition());
        boolean watched = ended || (duration > 0 && position * 100 / duration >= 85);
        EpisodeProgress p = new EpisodeProgress();
        p.siteKey = siteKey;
        p.vodId = vodId;
        p.lineName = session.loadedLineName();
        p.episodeName = session.loadedEpisodeName();
        p.positionMs = position;
        p.durationMs = duration;
        p.watched = watched;
        p.updateTime = System.currentTimeMillis();
        progress.put(p.mapKey(), p);
        WatchEntry history = new WatchEntry();
        history.siteKey = siteKey;
        history.vodId = vodId;
        history.name = item.name;
        history.pic = item.pic;
        history.lineName = session.loadedLineName();
        history.episodeName = session.loadedEpisodeName();
        history.positionMs = position;
        history.durationMs = duration;
        history.updateTime = p.updateTime;
        int line = session.loadedLine();
        int next = session.loadedEpisode() + 1;
        String nextName = line >= 0 && line < lines.size() && next > 0
                && next < lines.get(line).episodes.size()
                ? lines.get(line).episodes.get(next).name : "";
        progressWriter.execute(() -> {
            repository.dao().upsertEpisodeProgress(p);
            repository.dao().upsertHistory(history);
            com.taotao.wanxiang.data.ResumeState.rememberNext(this, history, nextName);
        });
    }

    private void showError(String message) {
        bufferingView.setVisibility(View.GONE);
        errorText.setText(message == null || message.isEmpty() ? "播放失败" : message);
        errorOverlay.setVisibility(View.VISIBLE);
        setBarsVisible(true);
    }


    private void showGestureLabel(String text) {
        gestureLabel.setText(text);
        gestureLabel.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideGestureLabel);
        handler.postDelayed(hideGestureLabel, 900);
    }

    private final Runnable hideGestureLabel = () -> gestureLabel.setVisibility(View.GONE);

    private void setLocked(boolean value) {
        locked = value;
        if (value) {
            handler.removeCallbacks(hideBarsRunnable);
            barsVisible = false;
            topBar.setVisibility(View.GONE);
            bottomBar.setVisibility(View.GONE);
            lockButton.setVisibility(View.VISIBLE);
            showGestureLabel("已锁定");
        } else {
            lockButton.setVisibility(View.GONE);
            setBarsVisible(true);
            scheduleHideBars();
            showGestureLabel("已解锁");
        }
    }

    private void cycleAspect() {
        aspectMode = (aspectMode + 1) % 3;
        pinchScale = 1f;
        applyPinchTransform();
        fitSurface();
        showGestureLabel(aspectMode == 0 ? "适应" : aspectMode == 1 ? "填充" : "拉伸");
    }

    private void applyPinchTransform() {
        if (surfaceView == null) {
            return;
        }
        android.graphics.Matrix matrix = new android.graphics.Matrix();
        int w = surfaceView.getWidth();
        int h = surfaceView.getHeight();
        if (w > 0 && h > 0 && pinchScale != 1f) {
            matrix.setScale(pinchScale, pinchScale, w / 2f, h / 2f);
        }
        surfaceView.setTransform(matrix);
    }

    private VideoPlaybackLogic.SkipMemory skipMemory() {
        return VideoPlaybackLogic.memoryFor(skipMemoryMap, siteKey, vodId);
    }

    private void saveSkipMemory(long introMs, long outroMs) {
        VideoPlaybackLogic.SkipMemory current = skipMemory();
        long intro = introMs > 0 ? introMs : current.introMs;
        long outro = outroMs > 0 ? outroMs : current.outroMs;
        skipMemoryMap.put(VideoPlaybackLogic.showKey(siteKey, vodId),
                new VideoPlaybackLogic.SkipMemory(intro, outro));
        Prefs.putString(this, PREF_SKIP_MEMORY,
                VideoPlaybackLogic.encodeSkipMemory(skipMemoryMap));
    }

    private void skipIntro() {
        if (player == null) {
            return;
        }
        cancelCountdown(false);
        long pos = player.getCurrentPosition();
        long duration = player.getDuration();
        long target = VideoPlaybackLogic.manualIntroTarget(
                pos, duration, skipMemory().introMs);
        player.seekTo(target);
        introAutoDone = true;
        long learned = skipMemory().introMs > 0 ? 0
                : VideoPlaybackLogic.learnIntro(pos, target);
        if (learned > 0) {
            saveSkipMemory(learned, 0);
        }
        showGestureLabel("跳过片头");
    }

    private void skipOutro() {
        if (player == null) {
            return;
        }
        cancelCountdown(false);
        long duration = player.getDuration();
        long target = VideoPlaybackLogic.manualOutroTarget(
                duration, skipMemory().outroMs);
        if (target < 0) {
            return;
        }
        player.seekTo(target);
        outroAutoDone = true;
        long learned = skipMemory().outroMs > 0 ? 0
                : VideoPlaybackLogic.learnOutro(duration, target);
        if (learned > 0) {
            saveSkipMemory(0, learned);
        }
        showGestureLabel("跳过片尾");
    }

    private void maybeAutoSkip(long position, long duration) {
        if (player == null || !player.isPlaying() || duration <= 0) {
            return;
        }
        VideoPlaybackLogic.SkipMemory memory = skipMemory();
        if (lastPositionMs >= 0 && memory.introMs > 0
                && lastPositionMs >= memory.introMs
                && position < memory.introMs) {
            introAutoDone = true;
        }
        if (lastPositionMs >= 0 && memory.outroMs > 0
                && position - lastPositionMs > 3000
                && position >= duration - memory.outroMs) {
            outroAutoDone = true;
        }
        long introTarget = VideoPlaybackLogic.autoIntroTarget(
                position, duration, memory.introMs, introAutoDone);
        if (introTarget >= 0) {
            introAutoDone = true;
            player.seekTo(introTarget);
            showGestureLabel("跳过片头");
            return;
        }
        long outroTarget = VideoPlaybackLogic.autoOutroTarget(
                lastPositionMs, position, duration, memory.introMs,
                memory.outroMs, outroAutoDone);
        if (outroTarget >= 0) {
            outroAutoDone = true;
            player.seekTo(outroTarget);
            showGestureLabel("跳过片尾");
        }
    }

    private boolean hasNextEpisode() {
        int line = session.loadedLine();
        int episode = session.loadedEpisode();
        return line >= 0 && line < lines.size()
                && episode + 1 < lines.get(line).episodes.size();
    }

    private void onEpisodeEnded() {
        if (!hasNextEpisode()) {
            setBarsVisible(true);
            return;
        }
        if (!countdown.start(autoNextEnabled, true,
                VideoPlaybackLogic.COUNTDOWN_SECONDS)) {
            setBarsVisible(true);
            return;
        }
        int line = session.loadedLine();
        int episode = session.loadedEpisode();
        countdownTitle.setText(countdownTitle.getContext().getString(R.string.next_episode,
                lines.get(line).episodes.get(episode + 1).name));
        countdownSeconds.setText(countdownSeconds.getContext().getString(R.string.episode_countdown,
                countdown.remainingSeconds()));
        countdownCard.setVisibility(View.VISIBLE);
        handler.removeCallbacks(countdownTick);
        handler.postDelayed(countdownTick, 1000);
    }

    private final Runnable countdownTick = new Runnable() {
        @Override
        public void run() {
            if (destroyed || !countdown.counting()) {
                return;
            }
            if (countdown.tick() == VideoPlaybackLogic.Countdown.State.FIRED) {
                fireCountdown();
                return;
            }
            countdownSeconds.setText(countdownSeconds.getContext().getString(R.string.episode_countdown,
                    countdown.remainingSeconds()));
            handler.postDelayed(this, 1000);
        }
    };

    private void fireCountdown() {
        handler.removeCallbacks(countdownTick);
        countdown.reset();
        if (countdownCard != null) {
            countdownCard.setVisibility(View.GONE);
        }
        playNextEpisode();
    }

    private void cancelCountdown(boolean showBars) {
        handler.removeCallbacks(countdownTick);
        countdown.cancel();
        if (countdownCard != null) {
            countdownCard.setVisibility(View.GONE);
        }
        if (showBars) {
            setBarsVisible(true);
        }
    }

    private void setSubtitleText(String text) {
        String value = text == null ? "" : text;
        if (value.equals(lastSubtitleText)) {
            return;
        }
        lastSubtitleText = value;
        if (subtitleView == null) {
            return;
        }
        subtitleView.setText(value);
        subtitleView.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private LinearLayout settingsRow(String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Dimen.dp(this, Design.SPACE_SM), 0,
                Dimen.dp(this, Design.SPACE_SM));
        row.setClickable(true);
        row.setFocusable(true);
        TextView labelView = Widgets.text(this, label, Design.TEXT_BODY,
                Design.textPrimary, false);
        row.addView(labelView, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView valueView = Widgets.text(this, value, Design.TEXT_BODY,
                Design.textSecondary, false);
        row.addView(valueView);
        return row;
    }

    private void showPlaybackSettings() {
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(root);
        fillPlaybackSettings(root);
        new GlassDialog.Builder(this)
                .title("播放设置")
                .content(scroll)
                .positive("完成", null)
                .show();
    }

    private void fillPlaybackSettings(LinearLayout root) {
        root.removeAllViews();
        LinearLayout autoNextRow = settingsRow("自动连播",
                autoNextEnabled ? "开" : "关");
        autoNextRow.setOnClickListener(v -> {
            autoNextEnabled = !autoNextEnabled;
            Prefs.putBool(this, PREF_AUTO_NEXT, autoNextEnabled);
            if (!autoNextEnabled) {
                cancelCountdown(true);
            }
            fillPlaybackSettings(root);
        });
        root.addView(autoNextRow);
        LinearLayout qualityRow = settingsRow("清晰度上限",
                VideoPlaybackLogic.qualityLabel(qualityHeight));
        qualityRow.setOnClickListener(v -> {
            qualityHeight = VideoPlaybackLogic.nextQualityHeight(qualityHeight);
            Prefs.putInt(this, PREF_QUALITY_HEIGHT, qualityHeight);
            applyQualityHeight();
            fillPlaybackSettings(root);
        });
        root.addView(qualityRow);
        VideoPlaybackLogic.SkipMemory memory = skipMemory();
        if (memory.introMs > 0 || memory.outroMs > 0) {
            LinearLayout clearRow = settingsRow("清除片头片尾记忆", "");
            clearRow.setOnClickListener(v -> {
                skipMemoryMap.remove(VideoPlaybackLogic.showKey(siteKey, vodId));
                Prefs.putString(this, PREF_SKIP_MEMORY,
                        VideoPlaybackLogic.encodeSkipMemory(skipMemoryMap));
                fillPlaybackSettings(root);
            });
            root.addView(clearRow);
        }
        TextView subtitleTitle = Widgets.sectionTitle(this, "字幕");
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        root.addView(subtitleTitle, titleLp);
        boolean textDisabled = player != null
                && player.getTrackSelectionParameters().disabledTrackTypes
                .contains(C.TRACK_TYPE_TEXT);
        LinearLayout offRow = settingsRow("关闭字幕",
                externalCues.isEmpty() && textDisabled ? "已选" : "");
        offRow.setOnClickListener(v -> {
            externalCues = new ArrayList<>();
            externalCueEpisodeKey = "";
            subtitleOffExplicit = true;
            setSubtitleText("");
            setTextTrackDisabled(true);
            fillPlaybackSettings(root);
        });
        root.addView(offRow);
        if (player != null) {
            for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
                if (group.getType() != C.TRACK_TYPE_TEXT) {
                    continue;
                }
                for (int i = 0; i < group.length; i++) {
                    if (!group.isTrackSupported(i)) {
                        continue;
                    }
                    androidx.media3.common.Format format = group.getTrackFormat(i);
                    String label = format.label != null && !format.label.isEmpty()
                            ? format.label
                            : format.language != null && !format.language.isEmpty()
                            ? format.language : "内嵌字幕";
                    boolean selected = externalCues.isEmpty() && !textDisabled
                            && group.isTrackSelected(i);
                    LinearLayout trackRow = settingsRow(label,
                            selected ? "已选" : "");
                    final Tracks.Group trackGroup = group;
                    final int trackIndex = i;
                    trackRow.setOnClickListener(v -> {
                        externalCues = new ArrayList<>();
                        externalCueEpisodeKey = "";
                        subtitleOffExplicit = false;
                        setSubtitleText("");
                        selectTextTrack(trackGroup, trackIndex);
                        fillPlaybackSettings(root);
                    });
                    root.addView(trackRow);
                }
            }
        }
        LinearLayout importRow = settingsRow("导入外挂字幕",
                externalCues.isEmpty() ? "" : "已选");
        importRow.setOnClickListener(v -> pickSubtitleFile());
        root.addView(importRow);
        if (!externalCues.isEmpty()) {
            String offsetLabel = String.format(Locale.US, "%+.1f 秒",
                    subtitleOffsetMs / 1000f);
            LinearLayout offsetRow = settingsRow("字幕偏移", offsetLabel);
            root.addView(offsetRow);
            LinearLayout offsetButtons = new LinearLayout(this);
            offsetButtons.setOrientation(LinearLayout.HORIZONTAL);
            TextView earlier = Widgets.chip(this, "提前 0.5 秒", false);
            earlier.setOnClickListener(v -> adjustSubtitleOffset(-500, root));
            offsetButtons.addView(earlier);
            TextView later = Widgets.chip(this, "延后 0.5 秒", false);
            LinearLayout.LayoutParams laterLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            laterLp.leftMargin = Dimen.dp(this, Design.SPACE_SM);
            later.setLayoutParams(laterLp);
            later.setOnClickListener(v -> adjustSubtitleOffset(500, root));
            offsetButtons.addView(later);
            root.addView(offsetButtons);
        }
    }

    private void adjustSubtitleOffset(long deltaMs, LinearLayout root) {
        subtitleOffsetMs = VideoPlaybackLogic.clampSubtitleOffset(
                subtitleOffsetMs + deltaMs);
        String key = VideoPlaybackLogic.showKey(siteKey, vodId);
        subtitleOffsetMap.remove(key);
        subtitleOffsetMap.put(key, subtitleOffsetMs);
        Prefs.putString(this, PREF_SUBTITLE_OFFSETS,
                VideoPlaybackLogic.encodeSubtitleOffsets(subtitleOffsetMap));
        fillPlaybackSettings(root);
    }

    private void seekByUser(long targetMs) {
        if (player == null) {
            return;
        }
        long target = Math.max(0L, targetMs);
        outroAutoDone = VideoPlaybackLogic.outroDoneAfterUserSeek(
                target, player.getDuration(), skipMemory().outroMs,
                outroAutoDone);
        player.seekTo(target);
    }

    private void setTextTrackDisabled(boolean disabled) {
        if (player == null) {
            return;
        }
        player.setTrackSelectionParameters(player.getTrackSelectionParameters()
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, disabled)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .build());
    }

    private void selectTextTrack(Tracks.Group group, int trackIndex) {
        if (player == null) {
            return;
        }
        player.setTrackSelectionParameters(player.getTrackSelectionParameters()
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(new TrackSelectionOverride(
                        group.getMediaTrackGroup(), trackIndex))
                .build());
    }

    private void pickSubtitleFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/x-subrip", "text/plain", "application/octet-stream"});
        try {
            startActivityForResult(intent, REQUEST_SUBTITLE);
        } catch (Exception e) {
            showGestureLabel("无法打开文件选择");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_SUBTITLE || resultCode != RESULT_OK
                || data == null || data.getData() == null) {
            return;
        }
        final android.net.Uri uri = data.getData();
        final String importEpisodeKey = skipEpisodeKey;
        App.io().execute(() -> {
            List<SrtParser.Cue> cues = new ArrayList<>();
            try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                if (in != null) {
                    java.io.ByteArrayOutputStream buffer =
                            new java.io.ByteArrayOutputStream();
                    byte[] chunk = new byte[8192];
                    int read;
                    while ((read = in.read(chunk)) > 0
                            && buffer.size() <= 2 * 1024 * 1024) {
                        buffer.write(chunk, 0, read);
                    }
                    byte[] bytes = buffer.toByteArray();
                    String content = new String(bytes,
                            java.nio.charset.StandardCharsets.UTF_8);
                    if (content.contains("\uFFFD")) {
                        content = new String(bytes,
                                java.nio.charset.Charset.forName("GB18030"));
                    }
                    cues = SrtParser.parse(content);
                }
            } catch (Exception ignored) {
            }
            final List<SrtParser.Cue> loaded = cues;
            App.onMain(() -> {
                if (destroyed) {
                    return;
                }
                if (loaded.isEmpty()) {
                    showGestureLabel("字幕解析失败");
                    return;
                }
                if (!importEpisodeKey.equals(skipEpisodeKey)) {
                    return;
                }
                externalCues = loaded;
                externalCueEpisodeKey = importEpisodeKey;
                subtitleOffExplicit = false;
                setTextTrackDisabled(true);
                showGestureLabel("字幕已导入");
            });
        });
    }

    private void installGestures() {
        detector = new android.view.GestureDetector(this,
                new android.view.GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onDown(android.view.MotionEvent e) {
                        return true;
                    }

                    @Override
                    public boolean onSingleTapConfirmed(android.view.MotionEvent e) {
                        return videoRoot.performClick();
                    }

                    @Override
                    public boolean onDoubleTap(android.view.MotionEvent e) {
                        if (player == null || videoRoot.getWidth() <= 0) {
                            return true;
                        }
                        cancelCountdown(false);
                        float x = e.getRawX() / Math.max(1, videoRoot.getWidth());
                        long duration = player.getDuration();
                        if (x < 0.4f) {
                            seekByUser(Math.max(0, player.getCurrentPosition() - 10000));
                            showGestureLabel("快退 10 秒");
                        } else if (x > 0.6f) {
                            long target = player.getCurrentPosition() + 10000;
                            if (duration > 0) {
                                target = Math.min(target, duration);
                            }
                            seekByUser(target);
                            showGestureLabel("快进 10 秒");
                        } else {
                            togglePlayPause();
                            showGestureLabel(session.userIntent() ? "播放" : "暂停");
                        }
                        return true;
                    }

                    @Override
                    public void onLongPress(android.view.MotionEvent e) {
                        if (player == null) {
                            return;
                        }
                        longPressing = true;
                        longPressSpeed = 2f;
                        player.setPlaybackSpeed(longPressSpeed);
                        showGestureLabel("2.0x");
                    }
                });
        scaleDetector =
                new android.view.ScaleGestureDetector(this,
                        new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                            @Override
                            public boolean onScale(android.view.ScaleGestureDetector d) {
                                pinchScale = Math.max(1f, Math.min(3f,
                                        pinchScale * d.getScaleFactor()));
                                applyPinchTransform();
                                return true;
                            }
                        });
        videoRoot.setContentDescription(getString(R.string.playback_controls));
        videoRoot.setOnClickListener(v -> {
            if (!locked) toggleBars();
        });
    }

    private boolean longPressing;
    private float longPressSpeed = 2f;
    private float dragDownX;
    private float dragDownY;
    private int dragMode;
    private long dragStartPositionMs;
    private float dragStartBrightness;
    private int dragStartVolume;
    private long dragSeekTargetMs = -1;

    private void handleDrag(android.view.MotionEvent event) {
        int action = event.getActionMasked();
        if (event.getPointerCount() > 1) {
            dragMode = 0;
            dragSeekTargetMs = -1;
            return;
        }
        if (action == android.view.MotionEvent.ACTION_DOWN) {
            dragDownX = event.getRawX();
            dragDownY = event.getRawY();
            dragMode = 0;
            dragSeekTargetMs = -1;
            dragStartPositionMs = player == null ? 0 : player.getCurrentPosition();
            android.view.WindowManager.LayoutParams attrs = getWindow().getAttributes();
            dragStartBrightness = attrs.screenBrightness < 0 ? 0.5f : attrs.screenBrightness;
            android.media.AudioManager am = (android.media.AudioManager)
                    getSystemService(AUDIO_SERVICE);
            dragStartVolume = am == null ? 0 : am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
            return;
        }
        if (action == android.view.MotionEvent.ACTION_MOVE) {
            float dx = event.getRawX() - dragDownX;
            float dy = event.getRawY() - dragDownY;
            int w = Math.max(1, videoRoot.getWidth());
            int h = Math.max(1, videoRoot.getHeight());
            if (longPressing) {
                longPressSpeed = Math.max(1.5f, Math.min(3f, 2f - dy / h * 2f));
                if (player != null) {
                    player.setPlaybackSpeed(longPressSpeed);
                }
                showGestureLabel(String.format(Locale.US, "%.1fx", longPressSpeed));
                return;
            }
            if (dragMode == 0) {
                if (Math.abs(dx) > Dimen.dp(this, 24) && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                    dragMode = 1;
                } else if (Math.abs(dy) > Dimen.dp(this, 24)
                        && Math.abs(dy) > Math.abs(dx) * 1.5f) {
                    dragMode = dragDownX < w / 2f ? 2 : 3;
                } else {
                    return;
                }
            }
            if (dragMode == 1 && player != null) {
                long duration = player.getDuration();
                long delta = (long) (dx / w * 150000f);
                dragSeekTargetMs = Math.max(0, dragStartPositionMs + delta);
                if (duration > 0) {
                    dragSeekTargetMs = Math.min(dragSeekTargetMs, duration);
                }
                showGestureLabel(formatTime(dragSeekTargetMs)
                        + (delta >= 0 ? " +" : " ") + (delta / 1000) + "s");
            } else if (dragMode == 2) {
                float brightness = Math.max(0.01f, Math.min(1f,
                        dragStartBrightness - dy / h));
                android.view.WindowManager.LayoutParams attrs = getWindow().getAttributes();
                attrs.screenBrightness = brightness;
                getWindow().setAttributes(attrs);
                showGestureLabel("亮度 " + (int) (brightness * 100) + "%");
            } else if (dragMode == 3) {
                android.media.AudioManager am = (android.media.AudioManager)
                        getSystemService(AUDIO_SERVICE);
                if (am != null) {
                    int max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
                    int target = Math.max(0, Math.min(max,
                            dragStartVolume + (int) (-dy / h * max)));
                    am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, target, 0);
                    showGestureLabel("音量 " + (max <= 0 ? 0 : target * 100 / max) + "%");
                }
            }
            return;
        }
        if (action == android.view.MotionEvent.ACTION_UP
                || action == android.view.MotionEvent.ACTION_CANCEL) {
            if (longPressing) {
                longPressing = false;
                if (player != null) {
                    player.setPlaybackSpeed(SPEEDS[speedIndex]);
                }
                gestureLabel.setVisibility(View.GONE);
            }
            if (dragMode == 1 && dragSeekTargetMs >= 0 && player != null) {
                cancelCountdown(false);
                seekByUser(dragSeekTargetMs);
            }
            dragMode = 0;
            dragSeekTargetMs = -1;
        }
    }

    private android.app.PictureInPictureParams pipParams() {
        android.app.PictureInPictureParams.Builder builder = new android.app.PictureInPictureParams.Builder();
        android.graphics.Rect bounds = new android.graphics.Rect();
        if (surfaceView != null && surfaceView.getGlobalVisibleRect(bounds) && !bounds.isEmpty()) {
            builder.setSourceRectHint(bounds);
        }
        if (videoWidth > 0 && videoHeight > 0 && videoWidth <= 2.39 * videoHeight
                && videoHeight <= 2.39 * videoWidth) {
            builder.setAspectRatio(new android.util.Rational(videoWidth, videoHeight));
        }
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setAutoEnterEnabled(player != null && player.isPlaying());
        }
        return builder.build();
    }

    private void updatePip() {
        if (Build.VERSION.SDK_INT < 31 || destroyed || !getPackageManager().hasSystemFeature(
                android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) return;
        try {
            setPictureInPictureParams(pipParams());
        } catch (IllegalArgumentException | IllegalStateException ignored) {
        }
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (Build.VERSION.SDK_INT < 31 && player != null && player.isPlaying()
                && getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            try {
                enterPictureInPictureMode(pipParams());
            } catch (IllegalArgumentException | IllegalStateException ignored) {
            }
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode);
        if (isInPictureInPictureMode) {
            session.setPagePlayable(true);
            applyPlayIntent();
            topBar.setVisibility(View.GONE);
            bottomBar.setVisibility(View.GONE);
        } else {
            setBarsVisible(true);
            scheduleHideBars();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        cancelCountdown(false);
        if (!isInPictureInPictureMode()) {
            session.setPagePlayable(false);
            saveProgress(false);
            applyPlayIntent();
        }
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
            boolean inPip = isInPictureInPictureMode();
            if (!inPip) {
                cancelCountdown(false);
            }
            session.setPagePlayable(inPip);
            saveProgress(false);
            applyPlayIntent();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        setupFullscreen();
        session.setPagePlayable(true);
        applyPlayIntent();
    }

    @Override
    protected void onDestroy() {
        watching.update(this, false);
        destroyed = true;
        com.taotao.wanxiang.music.AudioOwnership.removeListener(ownershipListener);
        handler.removeCallbacksAndMessages(null);
        if (player != null) {
            saveProgress(false);
            player.release();
            player = null;
        }
        progressWriter.shutdown();
        super.onDestroy();
    }
}
