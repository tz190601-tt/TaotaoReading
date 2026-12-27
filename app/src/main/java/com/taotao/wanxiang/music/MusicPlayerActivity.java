package com.taotao.wanxiang.music;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.content.Intent;
import android.net.Uri;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import java.util.concurrent.atomic.AtomicBoolean;

import com.taotao.wanxiang.R;
import com.taotao.wanxiang.ui.Design;
import com.taotao.wanxiang.ui.GlassDialog;
import com.taotao.wanxiang.ui.Icons;
import com.taotao.wanxiang.ui.Widgets;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;
import com.taotao.wanxiang.util.Prefs;

import java.util.ArrayList;
import java.util.List;

public class MusicPlayerActivity extends Activity implements MusicPlayer.Listener {

    private static final String[] MODE_LABELS = {"顺序播放", "列表循环", "单曲循环", "随机播放"};

    private MusicDao dao;
    private FrameLayout root;
    private View backdrop;
    private int backdropColor;
    private android.animation.ValueAnimator backdropAnimator;
    private LinearLayout header;
    private MusicUi.CoverView cover;
    private TextView titleView;
    private TextView artistView;
    private ImageView likeButton;
    private ImageView playButton;
    private ImageView modeButton;
    private SeekBar seekBar;
    private TextView positionView;
    private TextView durationView;
    private ScrollView lyricScroll;
    private TextView lyricMode;
    private boolean expandedLyrics;
    private LinearLayout lyricRoot;
    private LinearLayout lyricEmpty;
    private TextView lyricEmptyButton;
    private TextView errorView;
    private final List<TextView> lyricRows = new ArrayList<>();
    private int shownLyricIndex = -2;
    private int shownLyricChars = -1;
    private boolean lyricsLoaded;
    private String lyricsForKey = "";
    private final android.os.Handler lyricHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private long lyricAnchorPos;
    private long lyricAnchorElapsed;
    private final Runnable lyricTick = new Runnable() {
        @Override
        public void run() {
            MusicPlayer.State state = MusicPlayer.state();
            if (state.current != null && state.playing && !lyrics.isEmpty()) {
                renderLyrics(state, state.current);
            }
            lyricHandler.postDelayed(this, 200);
        }
    };
    private LinearLayout queueRoot;
    private TextView sleepButton;
    private long queueSignature = Long.MIN_VALUE;
    private ScrollView queueScroll;
    private boolean seeking;
    private long shownTrackId = -1;
    private List<MusicLogic.LrcLine> lyrics = new ArrayList<>();
    private String lyricsForUrl = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Design.apply(this);
        setTheme(Design.dark ? R.style.AppTheme_Dark : R.style.AppTheme);
        super.onCreate(savedInstanceState);
        dao = new MusicDao(this);
        buildUi();
        setupEdgeToEdge();
        MusicPlayer.ensureRestored(this);
    }

    private void setupEdgeToEdge() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            if (w.getInsetsController() != null) {
                int light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                w.getInsetsController().setSystemBarsAppearance(
                        Design.dark ? 0 : light, light);
            }
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (!Design.dark) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            w.getDecorView().setSystemUiVisibility(flags);
        }
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackground(Widgets.fogBackground(this, "音乐"));
        backdropColor = Design.bg;
        backdrop = new View(this);
        backdrop.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        root.addView(backdrop, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        root.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        int padH = Dimen.dp(this, Design.SPACE_PAGE);
        content.setPadding(padH, 0, padH, Dimen.dp(this, Design.SPACE_SECTION));
        scroll.addView(content, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));

        header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, Dimen.dp(this, Design.HEADER_TOP), 0,
                Dimen.dp(this, Design.HEADER_BOTTOM));
        ImageView collapse = MusicUi.iconButton(this, Icons.BACK, "收起", 48);
        collapse.setOnClickListener(v -> finish());
        header.addView(collapse);
        TextView headerTitle = Widgets.text(this, "正在播放", Design.TEXT_HEADING,
                Design.textPrimary, true);
        header.addView(headerTitle, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        ImageView fxButton = MusicUi.iconButton(this, Icons.GEAR, "播放设置", 48);
        fxButton.setOnClickListener(v -> showFxSettings());
        header.addView(fxButton);
        ImageView queueButton = MusicUi.iconButton(this, Icons.LIST, "播放队列", 48);
        queueButton.setOnClickListener(v -> {
            queueScroll.setVisibility(queueScroll.getVisibility() == View.VISIBLE
                    ? View.GONE : View.VISIBLE);
            queueSignature = Long.MIN_VALUE;
            renderQueue();
            if (queueScroll.getVisibility() == View.VISIBLE) {
                queueScroll.post(() -> scroll.smoothScrollTo(0, queueScroll.getTop()));
            }
        });
        header.addView(queueButton);
        content.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        int coverSize = Math.min(Dimen.dp(this, 280), Math.max(Dimen.dp(this, 168),
                getResources().getDisplayMetrics().widthPixels - padH * 2));
        cover = new MusicUi.CoverView(this);
        cover.setBitmapListener(this::applyCoverBackdrop);
        cover.setOnClickListener(v -> {
            if (!lyrics.isEmpty()) setExpandedLyrics(true);
        });
        LinearLayout.LayoutParams coverLp = new LinearLayout.LayoutParams(coverSize, coverSize);
        coverLp.topMargin = Dimen.dp(this, Design.SPACE_SECTION);
        content.addView(cover, coverLp);

        titleView = Widgets.text(this, "", Design.TEXT_TITLE, Design.textPrimary, true);
        titleView.setGravity(Gravity.CENTER);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = Dimen.dp(this, Design.SPACE_SECTION);
        content.addView(titleView, titleLp);
        artistView = Widgets.text(this, "", Design.TEXT_BODY, Design.textSecondary, false);
        artistView.setGravity(Gravity.CENTER);
        artistView.setSingleLine(true);
        artistView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        content.addView(artistView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        errorView = Widgets.text(this, "", Design.TEXT_BODY, Design.textSecondary, false);
        errorView.setGravity(Gravity.CENTER);
        errorView.setVisibility(View.GONE);
        content.addView(errorView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER);
        actions.setPadding(0, Dimen.dp(this, 8), 0, 0);
        lyricMode = Widgets.chip(this, "展开歌词", false);
        lyricMode.setVisibility(View.GONE);
        lyricMode.setOnClickListener(v -> setExpandedLyrics(!expandedLyrics));
        actions.addView(lyricMode);
        TextView spotify = Widgets.chip(this, "在 Spotify 搜索", false);
        spotify.setOnClickListener(v -> {
            MusicTrack current = MusicPlayer.state().current;
            if (current != null) MusicUi.findOnSpotify(this, current);
        });
        LinearLayout.LayoutParams spotifyLp = new LinearLayout.LayoutParams(-2, -2);
        spotifyLp.leftMargin = Dimen.dp(this, 8);
        actions.addView(spotify, spotifyLp);
        content.addView(actions);
        lyricScroll = new ScrollView(this);
        lyricScroll.setClipToPadding(false);
        lyricScroll.setVerticalScrollBarEnabled(false);
        lyricRoot = new LinearLayout(this);
        lyricRoot.setOrientation(LinearLayout.VERTICAL);
        lyricRoot.setPadding(0, Dimen.dp(this, 88), 0, Dimen.dp(this, 88));
        lyricScroll.addView(lyricRoot, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lyricLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Dimen.dp(this, 220));
        lyricLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        content.addView(lyricScroll, lyricLp);

        lyricEmpty = new LinearLayout(this);
        lyricEmpty.setOrientation(LinearLayout.VERTICAL);
        lyricEmpty.setGravity(Gravity.CENTER_HORIZONTAL);
        lyricEmpty.setVisibility(View.GONE);
        TextView emptyTitle = Widgets.text(this, "暂无歌词", Design.TEXT_BODY,
                Design.textSecondary, false);
        emptyTitle.setGravity(Gravity.CENTER);
        lyricEmpty.addView(emptyTitle);
        lyricEmptyButton = Widgets.ghostButton(this, "添加目录");
        lyricEmptyButton.setOnClickListener(v -> onLyricEmptyAction());
        LinearLayout.LayoutParams emptyBtnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        emptyBtnLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        lyricEmpty.addView(lyricEmptyButton, emptyBtnLp);
        LinearLayout.LayoutParams emptyLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        emptyLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        content.addView(lyricEmpty, emptyLp);

        seekBar = new SeekBar(this);
        seekBar.setMax(1000);
        seekBar.setContentDescription("播放进度");
        LinearLayout.LayoutParams seekLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        seekLp.topMargin = Dimen.dp(this, Design.SPACE_SECTION);
        content.addView(seekBar, seekLp);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) {
                    long duration = MusicPlayer.state().durationMs;
                    positionView.setText(MusicLogic.formatTime(duration * progress / 1000));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                seeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                seeking = false;
                long duration = MusicPlayer.state().durationMs;
                if (duration > 0) {
                    MusicPlayer.seekTo(MusicPlayerActivity.this,
                            duration * bar.getProgress() / 1000);
                }
            }
        });

        LinearLayout times = new LinearLayout(this);
        times.setOrientation(LinearLayout.HORIZONTAL);
        positionView = Widgets.text(this, "0:00", Design.TEXT_SUB,
                Design.textSecondary, false);
        times.addView(positionView, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        durationView = Widgets.text(this, "0:00", Design.TEXT_SUB,
                Design.textSecondary, false);
        durationView.setGravity(Gravity.END);
        times.addView(durationView, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        content.addView(times, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL | Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams controlsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        controlsLp.topMargin = Dimen.dp(this, Design.SPACE_SECTION);
        content.addView(controls, controlsLp);
        modeButton = MusicUi.iconButton(this, Icons.REPEAT, "播放模式", 56);
        modeButton.setOnClickListener(v -> {
            int next = (MusicPlayer.state().mode + 1) % MODE_LABELS.length;
            MusicPlayer.setMode(this, next);
            Widgets.toast(this, MODE_LABELS[next]);
        });
        controls.addView(modeButton, new LinearLayout.LayoutParams(0, Dimen.dp(this, 56), 1f));
        ImageView prev = MusicUi.iconButton(this, Icons.PREV, "上一首", 64);
        prev.setOnClickListener(v -> MusicPlayer.previous(this));
        controls.addView(prev, new LinearLayout.LayoutParams(0, Dimen.dp(this, 56), 1f));
        playButton = MusicUi.iconButton(this, Icons.PLAY, "播放", 64);
        playButton.setBackground(MusicUi.controlBackground(true));
        playButton.setOnClickListener(v -> MusicPlayer.toggle(this));
        controls.addView(playButton);
        ImageView next = MusicUi.iconButton(this, Icons.NEXT, "下一首", 64);
        next.setOnClickListener(v -> MusicPlayer.next(this));
        controls.addView(next, new LinearLayout.LayoutParams(0, Dimen.dp(this, 56), 1f));
        likeButton = MusicUi.iconButton(this, Icons.HEART, "喜欢", 56);
        likeButton.setOnClickListener(v -> toggleLike());
        controls.addView(likeButton, new LinearLayout.LayoutParams(0, Dimen.dp(this, 56), 1f));

        LinearLayout extras = new LinearLayout(this);
        extras.setOrientation(LinearLayout.HORIZONTAL);
        extras.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams extrasLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        extrasLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        content.addView(extras, extrasLp);
        sleepButton = Widgets.ghostButton(this, "定时关闭");
        sleepButton.setOnClickListener(v -> showSleepMenu());
        extras.addView(sleepButton);
        TextView stop = Widgets.ghostButton(this, "停止并清空");
        stop.setOnClickListener(v -> {
            MusicPlayer.stopAndClear(this);
            finish();
        });
        LinearLayout.LayoutParams stopLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        stopLp.leftMargin = Dimen.dp(this, Design.SPACE_ITEM);
        extras.addView(stop, stopLp);

        queueScroll = new ScrollView(this);
        queueScroll.setVisibility(View.GONE);
        queueRoot = new LinearLayout(this);
        queueRoot.setOrientation(LinearLayout.VERTICAL);
        queueScroll.addView(queueRoot, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams queueLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Dimen.dp(this, 320));
        queueLp.topMargin = Dimen.dp(this, Design.SPACE_SECTION);
        content.addView(queueScroll, queueLp);

        com.taotao.wanxiang.ui.WideContent.setContentView(this, root, 640);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top;
            if (Build.VERSION.SDK_INT >= 30) {
                top = insets.getInsets(WindowInsets.Type.statusBars()).top;
            } else {
                top = insets.getSystemWindowInsetTop();
            }
            header.setPadding(0, top + Dimen.dp(this, Design.HEADER_TOP), 0,
                    Dimen.dp(this, Design.HEADER_BOTTOM));
            return insets;
        });
        root.requestApplyInsets();
    }

    private void toggleLike() {
        MusicTrack current = MusicPlayer.state().current;
        if (current == null || current.id <= 0) return;
        boolean liked = current.likedAt > 0;
        App.io().execute(() -> {
            dao.setLiked(current.id, !liked);
            current.likedAt = liked ? 0 : System.currentTimeMillis();
            App.onMain(this::render);
        });
    }

    private void showSleepMenu() {
        MusicPlayer.State state = MusicPlayer.state();
        GlassDialog.menu(this, MusicLogic.sleepLabel(state.sleepRemainingMs,
                        state.sleepAtTrackEnd),
                new String[]{"15 分钟", "30 分钟", "60 分钟", "本曲结束", "取消定时"},
                which -> {
                    int[] minutes = {15, 30, 60, -1, 0};
                    MusicPlayer.setSleepMinutes(this, minutes[which]);
                    Widgets.toast(this, which == 4 ? "已取消定时" : "已设定时关闭");
                });
    }


    private LinearLayout fxRow(String label, TextView valueView) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Dimen.dp(this, 10), 0, Dimen.dp(this, 10));
        TextView labelView = Widgets.text(this, label, Design.TEXT_BODY,
                Design.textPrimary, false);
        row.addView(labelView, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(valueView);
        return row;
    }

    private SeekBar fxSlider(int max, int progress) {
        SeekBar bar = new SeekBar(this);
        bar.setMax(max);
        bar.setProgress(progress);
        return bar;
    }

    private void showFxSettings() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, Dimen.dp(this, Design.SPACE_ITEM), 0, 0);
        scroll.addView(root, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));
        int screenH = getResources().getDisplayMetrics().heightPixels;
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (int) (screenH * 0.62f)));

        TextView crossfadeValue = Widgets.text(this, "", Design.TEXT_BODY,
                Design.textSecondary, false);
        int crossfadeSec = PlaybackFx.clampCrossfadeSec(Prefs.getInt(this,
                PlaybackFx.PREF_CROSSFADE_SEC, 0));
        crossfadeValue.setText(crossfadeSec == 0 ? "关闭" : crossfadeSec + " 秒");
        root.addView(fxRow("交叉淡化", crossfadeValue));
        SeekBar crossfadeBar = fxSlider(PlaybackFx.CROSSFADE_MAX_SEC,
                crossfadeSec);
        crossfadeBar.setContentDescription("交叉淡化");
        crossfadeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress,
                                          boolean fromUser) {
                if (!fromUser) return;
                crossfadeValue.setText(progress == 0 ? "关闭" : progress + " 秒");
                Prefs.putInt(MusicPlayerActivity.this,
                        PlaybackFx.PREF_CROSSFADE_SEC, progress);
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                MusicPlayer.applyFx(MusicPlayerActivity.this);
            }
        });
        root.addView(crossfadeBar);

        addRateRow(root, "播放速度", PlaybackFx.PREF_SPEED_X100);
        addRateRow(root, "音调", PlaybackFx.PREF_PITCH_X100);
        addLyricOffsetRow(root);

        boolean rgOn = Prefs.getBool(this, PlaybackFx.PREF_RG_ENABLED, true);
        TextView rgValue = Widgets.text(this, rgOn ? "开" : "关",
                Design.TEXT_BODY, Design.textSecondary, false);
        LinearLayout rgRow = fxRow("响度均衡", rgValue);
        rgRow.setOnClickListener(v -> {
            boolean next = !Prefs.getBool(this,
                    PlaybackFx.PREF_RG_ENABLED, true);
            Prefs.putBool(this, PlaybackFx.PREF_RG_ENABLED, next);
            rgValue.setText(next ? "开" : "关");
            MusicPlayer.applyFx(this);
        });
        root.addView(rgRow);

        MusicPlayer.State state = MusicPlayer.state();
        if (state.eqSupported && state.eqBandFreqHz.length > 0) {
            addEqualizerSection(root, state);
        }

        new GlassDialog.Builder(this)
                .title("播放设置")
                .content(scroll)
                .positive("完成", null)
                .show();
    }

    private void addLyricOffsetRow(LinearLayout root) {
        MusicTrack current = MusicPlayer.state().current;
        if (current == null || current.id <= 0) {
            return;
        }
        final long trackId = current.id;
        TextView value = Widgets.text(this,
                LyricOffset.label(current.lyricOffsetMs),
                Design.TEXT_BODY, Design.textSecondary, false);
        root.addView(fxRow("歌词偏移", value));
        SeekBar bar = fxSlider(LyricOffset.SLIDER_MAX,
                LyricOffset.msToSlider(current.lyricOffsetMs));
        bar.setContentDescription("歌词偏移");
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress,
                                          boolean fromUser) {
                if (!fromUser) return;
                int ms = LyricOffset.sliderToMs(progress);
                value.setText(LyricOffset.label(ms));
                MusicTrack now = MusicPlayer.state().current;
                if (now != null && now.id == trackId) {
                    now.lyricOffsetMs = ms;
                    shownLyricIndex = -2;
                    shownLyricChars = -1;
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                int ms = LyricOffset.sliderToMs(seekBar.getProgress());
                App.io().execute(() -> dao.setLyricOffset(trackId, ms));
            }
        });
        root.addView(bar);
    }

    private void addRateRow(LinearLayout root, String label, String prefKey) {
        int x100 = Math.max(50, Math.min(200, Prefs.getInt(this, prefKey, 100)));
        TextView value = Widgets.text(this,
                String.format(java.util.Locale.ROOT, "%.2fx", x100 / 100f),
                Design.TEXT_BODY, Design.textSecondary, false);
        root.addView(fxRow(label, value));
        SeekBar bar = fxSlider(150, x100 - 50);
        bar.setContentDescription(label);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress,
                                          boolean fromUser) {
                if (!fromUser) return;
                int next = progress + 50;
                value.setText(String.format(java.util.Locale.ROOT,
                        "%.2fx", next / 100f));
                Prefs.putInt(MusicPlayerActivity.this, prefKey, next);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                MusicPlayer.applyFx(MusicPlayerActivity.this);
            }
        });
        root.addView(bar);
    }

    private void addEqualizerSection(LinearLayout root,
                                     MusicPlayer.State state) {
        boolean eqOn = Prefs.getBool(this, PlaybackFx.PREF_EQ_ENABLED, false);
        TextView eqValue = Widgets.text(this, eqOn ? "开" : "关",
                Design.TEXT_BODY, Design.textSecondary, false);
        LinearLayout eqRow = fxRow("均衡器", eqValue);
        eqRow.setOnClickListener(v -> {
            boolean next = !Prefs.getBool(this,
                    PlaybackFx.PREF_EQ_ENABLED, false);
            Prefs.putBool(this, PlaybackFx.PREF_EQ_ENABLED, next);
            eqValue.setText(next ? "开" : "关");
            MusicPlayer.applyFx(this);
        });
        LinearLayout.LayoutParams eqLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        eqLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        root.addView(eqRow, eqLp);

        int bands = state.eqBandFreqHz.length;
        int minMb = state.eqMinMb;
        int maxMb = state.eqMaxMb;
        int[] levels = eqLevelsFromPrefs(state);
        List<SeekBar> bandBars = new ArrayList<>();
        List<TextView> bandValues = new ArrayList<>();

        if (state.eqPresets.length > 0) {
            LinearLayout presetWrap = new LinearLayout(this);
            presetWrap.setOrientation(LinearLayout.VERTICAL);
            LinearLayout presetRow = null;
            int currentPreset = Prefs.getInt(this,
                    PlaybackFx.PREF_EQ_PRESET, -1);
            List<TextView> presetChips = new ArrayList<>();
            for (int i = 0; i < state.eqPresets.length; i++) {
                if (i % 3 == 0) {
                    presetRow = new LinearLayout(this);
                    presetRow.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
                    if (i > 0) rowLp.topMargin = Dimen.dp(this,
                            Design.SPACE_ITEM);
                    presetWrap.addView(presetRow, rowLp);
                }
                final int preset = i;
                TextView chip = Widgets.chip(this, state.eqPresets[i],
                        preset == currentPreset);
                presetChips.add(chip);
                chip.setOnClickListener(v -> {
                    for (int c = 0; c < presetChips.size(); c++) {
                        Widgets.styleFilterChip(presetChips.get(c),
                                c == preset);
                    }
                    Prefs.putBool(this, PlaybackFx.PREF_EQ_ENABLED, true);
                    Prefs.putInt(this, PlaybackFx.PREF_EQ_PRESET, preset);
                    eqValue.setText("开");
                    MusicPlayer.applyFx(this);
                    root.postDelayed(() -> {
                        int[] fresh = MusicPlayer.state().eqBandLevelsMb;
                        for (int b = 0; b < Math.min(bands, fresh.length)
                                && b < bandBars.size(); b++) {
                            bandBars.get(b).setProgress(fresh[b] - minMb);
                            bandValues.get(b).setText(formatDb(fresh[b]));
                        }
                    }, 300);
                });
                LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                if (i % 3 > 0) chipLp.leftMargin = Dimen.dp(this, Design.SPACE_ITEM);
                presetRow.addView(chip, chipLp);
            }
            LinearLayout.LayoutParams presetLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            presetLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
            root.addView(presetWrap, presetLp);
        }

        for (int i = 0; i < bands; i++) {
            final int band = i;
            TextView value = Widgets.text(this, formatDb(levels[i]),
                    Design.TEXT_BODY, Design.textSecondary, false);
            bandValues.add(value);
            root.addView(fxRow(formatFreq(state.eqBandFreqHz[i]), value));
            SeekBar bar = fxSlider(Math.max(1, maxMb - minMb),
                    Math.max(0, Math.min(maxMb - minMb, levels[i] - minMb)));
            bar.setContentDescription(formatFreq(state.eqBandFreqHz[i]));
            bandBars.add(bar);
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress,
                                              boolean fromUser) {
                    if (!fromUser) return;
                    value.setText(formatDb(progress + minMb));
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                    StringBuilder sb = new StringBuilder();
                    for (int b = 0; b < bandBars.size(); b++) {
                        if (b > 0) sb.append(',');
                        sb.append(bandBars.get(b).getProgress() + minMb);
                    }
                    Prefs.putBool(MusicPlayerActivity.this,
                            PlaybackFx.PREF_EQ_ENABLED, true);
                    Prefs.putInt(MusicPlayerActivity.this,
                            PlaybackFx.PREF_EQ_PRESET, -1);
                    Prefs.putString(MusicPlayerActivity.this,
                            PlaybackFx.PREF_EQ_BANDS, sb.toString());
                    eqValue.setText("开");
                    MusicPlayer.applyFx(MusicPlayerActivity.this);
                }
            });
            root.addView(bar);
        }
    }

    private int[] eqLevelsFromPrefs(MusicPlayer.State state) {
        int bands = state.eqBandFreqHz.length;
        int[] levels = new int[bands];
        String raw = Prefs.getString(this, PlaybackFx.PREF_EQ_BANDS, "");
        if (raw != null && !raw.isEmpty()) {
            String[] parts = raw.split(",");
            for (int i = 0; i < Math.min(bands, parts.length); i++) {
                try {
                    levels[i] = Integer.parseInt(parts[i].trim());
                } catch (Exception ignored) {
                }
            }
            return levels;
        }
        for (int i = 0; i < Math.min(bands,
                state.eqBandLevelsMb.length); i++) {
            levels[i] = state.eqBandLevelsMb[i];
        }
        return levels;
    }

    private String formatDb(int millibel) {
        return String.format(java.util.Locale.ROOT, "%+.1f dB",
                millibel / 100f);
    }

    private String formatFreq(int hz) {
        if (hz >= 1000) {
            return String.format(java.util.Locale.ROOT, "%.1f kHz", hz / 1000f);
        }
        return hz + " Hz";
    }

    private void applyCoverBackdrop(android.graphics.Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled()) return;
        final long trackId = shownTrackId;
        App.io().execute(() -> {
            int color = 0;
            try {
                android.graphics.Bitmap small = android.graphics.Bitmap
                        .createScaledBitmap(bitmap, 16, 16, true);
                int[] pixels = new int[16 * 16];
                small.getPixels(pixels, 0, 16, 0, 0, 16, 16);
                if (small != bitmap) small.recycle();
                color = MusicLogic.averageColor(pixels);
            } catch (Exception ignored) {
            }
            final int target = MusicLogic.backdropColor(Design.bg, color,
                    Design.dark);
            App.onMain(() -> {
                if (trackId != shownTrackId || isFinishing()) return;
                animateBackdrop(target);
            });
        });
    }

    private void animateBackdrop(int target) {
        if (backdrop == null || target == backdropColor) return;
        if (backdropAnimator != null) backdropAnimator.cancel();
        final int from = backdropColor;
        backdropColor = target;
        backdropAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f);
        backdropAnimator.setDuration(300);
        android.graphics.drawable.GradientDrawable glow = new android.graphics.drawable.GradientDrawable();
        glow.setOrientation(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM);
        backdrop.setBackground(glow);
        backdropAnimator.addUpdateListener(animator -> {
            float ratio = (Float) animator.getAnimatedValue();
            int color = MusicLogic.blendColor(from, target, ratio);
            int top = (color & 0x00FFFFFF)
                    | ((Design.dark ? 0xD9 : 0xB3) << 24);
            glow.setColors(new int[]{top, (color & 0x00FFFFFF) | 0x66000000, Design.bg & 0x00FFFFFF});
        });
        backdropAnimator.start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        MusicPlayer.addListener(this);
        render();
        lyricHandler.removeCallbacks(lyricTick);
        lyricHandler.postDelayed(lyricTick, 200);
    }

    @Override
    protected void onPause() {
        if (backdropAnimator != null) backdropAnimator.cancel();
        lyricHandler.removeCallbacks(lyricTick);
        MusicPlayer.removeListener(this);
        super.onPause();
    }

    @Override
    public void onStateChanged() {
        render();
    }

    private void render() {
        MusicPlayer.State state = MusicPlayer.state();
        MusicTrack current = state.current;
        if (sleepButton != null) {
            String label = MusicLogic.sleepLabel(state.sleepRemainingMs,
                    state.sleepAtTrackEnd);
            if (!label.equals(sleepButton.getText().toString())) {
                sleepButton.setText(label);
            }
            sleepButton.setContentDescription(label);
        }
        if (current == null) {
            shownTrackId = -1;
            titleView.setText("没有正在播放的歌曲");
            artistView.setText("");
            if (expandedLyrics) setExpandedLyrics(false);
            animateBackdrop(Design.bg);
            cover.setTrack(null);
            cover.setClickable(false);
            cover.setContentDescription("专辑封面");
            lyrics = new ArrayList<>();
            lyricsForUrl = "";
            lyricsForKey = "";
            lyricsLoaded = false;
            rebuildLyricRows();
            lyricMode.setVisibility(View.GONE);
            lyricScroll.setVisibility(View.GONE);
            lyricEmpty.setVisibility(View.GONE);
            seeking = false;
            seekBar.setEnabled(false);
            seekBar.setProgress(0);
            positionView.setText(MusicLogic.formatTime(0));
            durationView.setText("–:––");
            playButton.setImageDrawable(Icons.of(this, Icons.PLAY,
                    Widgets.onAccentColor(), 36));
            playButton.setContentDescription("播放");
            likeButton.setImageDrawable(Icons.of(this, Icons.HEART,
                    Design.textSecondary, 28));
            int modeIcon = state.mode == MusicLogic.MODE_SHUFFLE
                    ? Icons.SHUFFLE : Icons.REPEAT;
            modeButton.setImageDrawable(Icons.of(this, modeIcon,
                    state.mode == MusicLogic.MODE_SEQUENCE
                            ? Design.textSecondary : Design.accent, 28));
            if (state.mode >= 0 && state.mode < MODE_LABELS.length) {
                modeButton.setContentDescription(MODE_LABELS[state.mode]);
            }
            errorView.setText("");
            errorView.setVisibility(View.GONE);
            queueRoot.removeAllViews();
            queueSignature = Long.MIN_VALUE;
            queueScroll.setVisibility(View.GONE);
            return;
        }
        if (current.id != shownTrackId) {
            shownTrackId = current.id;
            if (expandedLyrics) setExpandedLyrics(false);
            com.taotao.wanxiang.ui.GlassMotion.enter(cover, 1);
            animateBackdrop(Design.bg);
            cover.setTrack(current);
            lyrics = new ArrayList<>();
            lyricsForUrl = "";
            lyricsForKey = "";
            lyricsLoaded = false;
            rebuildLyricRows();
        }
        titleView.setText(current.displayTitle());
        artistView.setText(current.playbackArtist());
        likeButton.setImageDrawable(Icons.of(this, Icons.HEART,
                current.likedAt > 0 ? Design.accent : Design.textSecondary, 28));
        playButton.setImageDrawable(Icons.of(this,
                state.playing ? Icons.PAUSE : Icons.PLAY,
                Widgets.onAccentColor(), 36));
        playButton.setContentDescription(state.playing ? "暂停" : "播放");
        int modeIcon = state.mode == MusicLogic.MODE_SHUFFLE ? Icons.SHUFFLE : Icons.REPEAT;
        modeButton.setImageDrawable(Icons.of(this, modeIcon,
                state.mode == MusicLogic.MODE_SEQUENCE
                        ? Design.textSecondary : Design.accent, 28));
        modeButton.setContentDescription(MODE_LABELS[state.mode]);
        if (!seeking) {
            long duration = state.durationMs > 0 ? state.durationMs : current.isOnline() ? 0 : current.durationMs;
            seekBar.setEnabled(duration > 0);
            seekBar.setProgress(duration > 0
                    ? (int) Math.min(1000, state.positionMs * 1000 / duration) : 0);
            positionView.setText(MusicLogic.formatTime(state.positionMs));
            durationView.setText(duration > 0 ? MusicLogic.formatTime(duration) : "–:––");
        }
        if (state.error != null && !state.error.isEmpty()) {
            errorView.setText(state.error);
            errorView.setVisibility(View.VISIBLE);
        } else {
            errorView.setVisibility(View.GONE);
        }
        maybeLoadLyrics(state, current);
        renderLyrics(state, current);
        if (queueScroll.getVisibility() == View.VISIBLE) renderQueue();
    }

    private void maybeLoadLyrics(MusicPlayer.State state, MusicTrack current) {
        if (current.isOnline()) {
            String url = state.lyricsUrl == null || state.lyricsUrl.isEmpty()
                    ? current.lyricsUrl : state.lyricsUrl;
            if (url == null || url.isEmpty() || url.equals(lyricsForUrl)) {
                if ((url == null || url.isEmpty()) && !lyricsLoaded) {
                    lyricsLoaded = true;
                    renderLyrics(state, current);
                }
                return;
            }
            lyricsForUrl = url;
            String key = current.sourceKey;
            App.io().execute(() -> {
                try {
                    MusicSource source = dao.sourceById(current.sourceId);
                    if (source == null || !source.enabled) return;
                    String text = MusicProvider.fetchText(url, source);
                    List<MusicLogic.LrcLine> parsed = MusicLogic.parseLrc(text);
                    App.onMain(() -> {
                        if (!url.equals(lyricsForUrl)) return;
                        MusicTrack now = MusicPlayer.state().current;
                        if (now == null || !now.sourceKey.equals(key)) return;
                        lyrics = parsed;
                        lyricsLoaded = true;
                        rebuildLyricRows();
                        render();
                    });
                } catch (Exception ignored) {
                    App.onMain(() -> {
                        MusicTrack now = MusicPlayer.state().current;
                        if (now != null && now.sourceKey.equals(key)) {
                            lyricsLoaded = true;
                            render();
                        }
                    });
                }
            });
            return;
        }
        String uri = current.lyricsUri == null ? "" : current.lyricsUri;
        String key = current.sourceKey + "|" + uri;
        if (key.equals(lyricsForKey)) return;
        lyricsForKey = key;
        if (uri.isEmpty()) {
            lyricsLoaded = true;
            renderLyrics(state, current);
            return;
        }
        App.io().execute(() -> {
            String text = MusicImporter.readLyricsText(this, uri);
            List<MusicLogic.LrcLine> parsed = MusicLogic.parseLrc(text);
            App.onMain(() -> {
                if (!key.equals(lyricsForKey)) return;
                MusicTrack now = MusicPlayer.state().current;
                if (now == null || !now.sourceKey.equals(current.sourceKey)) return;
                lyrics = parsed;
                lyricsLoaded = true;
                rebuildLyricRows();
                render();
            });
        });
    }

    private void rebuildLyricRows() {
        lyricRows.clear();
        lyricRoot.removeAllViews();
        shownLyricIndex = -2;
        shownLyricChars = -1;
        for (int i = 0; i < lyrics.size(); i++) {
            final int index = i;
            TextView row = Widgets.text(this, lyrics.get(i).text,
                    Design.TEXT_BODY, Design.textSecondary, false);
            row.setGravity(Gravity.CENTER);
            row.setPadding(Dimen.dp(this, 12), Dimen.dp(this, 7),
                    Dimen.dp(this, 12), Dimen.dp(this, 7));
            row.setOnClickListener(v -> {
                MusicTrack now = MusicPlayer.state().current;
                int offset = now == null ? 0 : now.lyricOffsetMs;
                MusicPlayer.seekTo(this, LyricOffset.seekTargetMs(
                        lyrics.get(index).timeMs, offset));
            });
            lyricRows.add(row);
            lyricRoot.addView(row, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
        }
    }

    private void setExpandedLyrics(boolean expand) {
        expandedLyrics = expand;
        cover.setVisibility(expand ? View.GONE : View.VISIBLE);
        lyricMode.setText(expand ? "显示封面" : "展开歌词");
        int height = expand ? Math.max(Dimen.dp(this, 260),
                (int) (getResources().getDisplayMetrics().heightPixels * 0.48f)) : Dimen.dp(this, 220);
        lyricScroll.getLayoutParams().height = height;
        int inset = Math.max(0, height / 2 - Dimen.dp(this, 22));
        lyricRoot.setPadding(0, inset, 0, inset);
        lyricScroll.requestLayout();
        com.taotao.wanxiang.ui.GlassMotion.enter(expand ? lyricScroll : cover, 0);
        shownLyricChars = -1;
        int selected = MusicLogic.lrcIndexAt(lyrics, MusicPlayer.state().positionMs);
        if (selected >= 0 && selected < lyricRows.size()) {
            View line = lyricRows.get(selected);
            lyricScroll.post(() -> lyricScroll.scrollTo(0, Math.max(0,
                    line.getTop() + (line.getHeight() - lyricScroll.getHeight()) / 2)));
        }
    }

    private void renderLyrics(MusicPlayer.State state, MusicTrack current) {
        boolean has = !lyrics.isEmpty();
        if (!has && expandedLyrics) setExpandedLyrics(false);
        lyricMode.setVisibility(has ? View.VISIBLE : View.GONE);
        cover.setClickable(has);
        cover.setContentDescription(has ? "展开歌词" : "专辑封面");
        lyricScroll.setVisibility(has ? View.VISIBLE : View.GONE);
        lyricEmpty.setVisibility(!has && lyricsLoaded ? View.VISIBLE : View.GONE);
        if (!has) {
            lyricEmptyButton.setText(current.isOnline() ? "音乐源" : "添加目录");
            return;
        }
        long positionMs = state.positionMs;
        long nowElapsed = android.os.SystemClock.elapsedRealtime();
        if (state.playing && lyricAnchorElapsed > 0
                && Math.abs(positionMs - lyricAnchorPos) < 1500) {
            positionMs = Math.max(positionMs, MusicLogic.lyricExtrapolate(
                    lyricAnchorPos, nowElapsed - lyricAnchorElapsed,
                    state.speedRate));
        } else {
            lyricAnchorPos = positionMs;
            lyricAnchorElapsed = nowElapsed;
        }
        if (positionMs - lyricAnchorPos > 1500) {
            lyricAnchorPos = state.positionMs;
            lyricAnchorElapsed = nowElapsed;
            positionMs = state.positionMs;
        }
        long lyricPositionMs = Math.max(0L,
                positionMs + current.lyricOffsetMs);
        int index = MusicLogic.lrcIndexAt(lyrics, lyricPositionMs);
        long nextMs = index + 1 < lyrics.size()
                ? lyrics.get(index + 1).timeMs : -1;
        int chars = index >= 0 ? MusicLogic.lrcHighlightedChars(
                lyrics.get(index), nextMs, lyricPositionMs) : 0;
        if (index == shownLyricIndex && chars == shownLyricChars) return;
        int previous = shownLyricIndex;
        shownLyricIndex = index;
        shownLyricChars = chars;
        if (previous >= 0 && previous < lyricRows.size()
                && previous != index) {
            TextView old = lyricRows.get(previous);
            old.setText(lyrics.get(previous).text);
            old.setTextColor(Design.textSecondary);
            old.setTextSize(Design.TEXT_BODY);
        }
        if (index < 0 || index >= lyricRows.size()) return;
        TextView row = lyricRows.get(index);
        String text = lyrics.get(index).text;
        SpannableString span = new SpannableString(text);
        int lit = Math.min(chars, text.length());
        if (lit > 0) {
            span.setSpan(new ForegroundColorSpan(Design.accent), 0, lit,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (lit < text.length()) {
            span.setSpan(new ForegroundColorSpan(Design.textPrimary), lit,
                    text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        row.setText(span);
        row.setTextSize(Design.TEXT_HEADING);
        if (previous != index) {
            lyricScroll.post(() -> {
                int target = row.getTop() + row.getHeight() / 2
                        - lyricScroll.getHeight() / 2;
                lyricScroll.smoothScrollTo(0, Math.max(0, target));
            });
        }
    }

    private void onLyricEmptyAction() {
        MusicTrack current = MusicPlayer.state().current;
        if (current != null && current.isOnline()) {
            startActivity(new Intent(this, MusicSourcesActivity.class));
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, 4711);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != 4711 || resultCode != RESULT_OK
                || data == null || data.getData() == null) return;
        Uri treeUri = data.getData();
        MusicImporter.takePersistable(this, treeUri, true);
        Widgets.toast(this, "导入中\u2026");
        App.io().execute(() -> {
            MusicImporter.importTree(this, treeUri, new AtomicBoolean(false), null);
            MusicTrack current = MusicPlayer.state().current;
            MusicTrack fresh = current == null ? null : dao.trackById(current.id);
            App.onMain(() -> {
                if (fresh != null && current != null
                        && fresh.sourceKey.equals(current.sourceKey)) {
                    current.lyricsUri = fresh.lyricsUri;
                    lyricsForKey = "";
                    lyricsLoaded = false;
                }
                render();
            });
        });
    }

    private void renderQueue() {
        MusicPlayer.State state = MusicPlayer.state();
        List<MusicTrack> tracks = state.queueTracks;
        List<Long> ids = new ArrayList<>();
        for (MusicTrack track : tracks) ids.add(track.id);
        long signature = MusicLogic.queueRenderSignature(ids,
                state.queueIndex, state.playing);
        if (signature == queueSignature && queueRoot.getChildCount() > 0) {
            return;
        }
        queueSignature = signature;
        queueRoot.removeAllViews();
        for (int i = 0; i < tracks.size(); i++) {
            final int index = i;
            MusicTrack track = tracks.get(i);
            LinearLayout row = MusicUi.trackRow(this, track, i == state.queueIndex,
                    state.playing, v -> showQueueMenu(index));
            row.setOnClickListener(v -> MusicPlayer.jumpTo(this, index));
            row.setOnLongClickListener(v -> {
                showQueueMenu(index);
                return true;
            });
            queueRoot.addView(row);
        }
    }

    private void showQueueMenu(int index) {
        MusicPlayer.State state = MusicPlayer.state();
        List<MusicTrack> tracks = state.queueTracks;
        if (index < 0 || index >= tracks.size()) return;
        MusicTrack track = tracks.get(index);
        List<String> items = new ArrayList<>();
        if (index > 0) items.add("上移");
        if (index < tracks.size() - 1) items.add("下移");
        if (index != state.queueIndex && index != state.queueIndex + 1) {
            items.add("下一首播放");
        }
        items.add("移出队列");
        GlassDialog.menu(this, track.displayTitle(),
                items.toArray(new String[0]), which -> {
                    String item = items.get(which);
                    if ("上移".equals(item)) {
                        MusicPlayer.moveQueueItem(this, index, -1);
                    } else if ("下移".equals(item)) {
                        MusicPlayer.moveQueueItem(this, index, 1);
                    } else if ("下一首播放".equals(item)) {
                        MusicPlayer.moveQueueItemToNext(this, index);
                        Widgets.toast(this, "下一首播放");
                    } else {
                        MusicPlayer.removeQueueItem(this, index);
                        Widgets.toast(this, "已移出队列");
                    }
                });
    }
}
