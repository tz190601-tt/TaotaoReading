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

import com.taotao.wanxiang.R;
import com.taotao.wanxiang.ui.Design;
import com.taotao.wanxiang.ui.GlassDialog;
import com.taotao.wanxiang.ui.Icons;
import com.taotao.wanxiang.ui.Widgets;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;

import java.util.ArrayList;
import java.util.List;

public class MusicPlayerActivity extends Activity implements MusicPlayer.Listener {

    private static final String[] MODE_LABELS = {"顺序播放", "列表循环", "单曲循环", "随机播放"};

    private MusicDao dao;
    private FrameLayout root;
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
    private TextView lyricView;
    private LinearLayout queueRoot;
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
        ImageView queueButton = MusicUi.iconButton(this, Icons.LIST, "播放队列", 48);
        queueButton.setOnClickListener(v -> {
            queueScroll.setVisibility(queueScroll.getVisibility() == View.VISIBLE
                    ? View.GONE : View.VISIBLE);
            renderQueue();
        });
        header.addView(queueButton);
        content.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        int coverSize = Dimen.dp(this, 280);
        cover = new MusicUi.CoverView(this);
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

        lyricView = Widgets.text(this, "", Design.TEXT_BODY, Design.textSecondary, false);
        lyricView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lyricLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lyricLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        content.addView(lyricView, lyricLp);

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
        controls.addView(modeButton);
        ImageView prev = MusicUi.iconButton(this, Icons.PREV, "上一首", 64);
        prev.setOnClickListener(v -> MusicPlayer.previous(this));
        controls.addView(prev);
        playButton = MusicUi.iconButton(this, Icons.PLAY, "播放", 80);
        playButton.setOnClickListener(v -> MusicPlayer.toggle(this));
        controls.addView(playButton);
        ImageView next = MusicUi.iconButton(this, Icons.NEXT, "下一首", 64);
        next.setOnClickListener(v -> MusicPlayer.next(this));
        controls.addView(next);
        likeButton = MusicUi.iconButton(this, Icons.HEART, "喜欢", 56);
        likeButton.setOnClickListener(v -> toggleLike());
        controls.addView(likeButton);

        LinearLayout extras = new LinearLayout(this);
        extras.setOrientation(LinearLayout.HORIZONTAL);
        extras.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams extrasLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        extrasLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        content.addView(extras, extrasLp);
        TextView sleep = Widgets.ghostButton(this, "定时关闭");
        sleep.setOnClickListener(v -> showSleepMenu());
        extras.addView(sleep);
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

        setContentView(root);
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
        GlassDialog.menu(this, "定时关闭",
                new String[]{"15 分钟", "30 分钟", "60 分钟", "本曲结束", "取消定时"},
                which -> {
                    int[] minutes = {15, 30, 60, -1, 0};
                    MusicPlayer.setSleepMinutes(this, minutes[which]);
                    Widgets.toast(this, which == 4 ? "已取消定时" : "已设定时关闭");
                });
    }

    @Override
    protected void onResume() {
        super.onResume();
        MusicPlayer.addListener(this);
        render();
    }

    @Override
    protected void onPause() {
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
        if (current == null) {
            titleView.setText("没有正在播放的歌曲");
            artistView.setText("");
            return;
        }
        if (current.id != shownTrackId) {
            shownTrackId = current.id;
            cover.setTrack(current);
            lyrics = new ArrayList<>();
            lyricsForUrl = "";
            lyricView.setText("");
        }
        titleView.setText(current.displayTitle());
        artistView.setText(current.displayArtist());
        likeButton.setImageDrawable(Icons.of(this, Icons.HEART,
                current.likedAt > 0 ? Design.accent : Design.textSecondary, 28));
        playButton.setImageDrawable(Icons.of(this,
                state.playing ? Icons.PAUSE : Icons.PLAY, Design.textPrimary, 44));
        playButton.setContentDescription(state.playing ? "暂停" : "播放");
        int modeIcon = state.mode == MusicLogic.MODE_SHUFFLE ? Icons.SHUFFLE : Icons.REPEAT;
        modeButton.setImageDrawable(Icons.of(this, modeIcon,
                state.mode == MusicLogic.MODE_SEQUENCE
                        ? Design.textSecondary : Design.accent, 28));
        modeButton.setContentDescription(MODE_LABELS[state.mode]);
        if (!seeking) {
            long duration = state.durationMs > 0 ? state.durationMs : current.durationMs;
            seekBar.setEnabled(duration > 0);
            seekBar.setProgress(duration > 0
                    ? (int) Math.min(1000, state.positionMs * 1000 / duration) : 0);
            positionView.setText(MusicLogic.formatTime(state.positionMs));
            durationView.setText(MusicLogic.formatTime(duration));
        }
        if (state.error != null && !state.error.isEmpty()) {
            lyricView.setText(state.error);
        } else {
            maybeLoadLyrics(state, current);
            int index = MusicLogic.lrcIndexAt(lyrics, state.positionMs);
            lyricView.setText(index >= 0 ? lyrics.get(index).text : "");
        }
        if (queueScroll.getVisibility() == View.VISIBLE) renderQueue();
    }

    private void maybeLoadLyrics(MusicPlayer.State state, MusicTrack current) {
        String url = state.lyricsUrl == null ? "" : state.lyricsUrl;
        if (url.isEmpty() || url.equals(lyricsForUrl) || !current.isOnline()) return;
        lyricsForUrl = url;
        App.io().execute(() -> {
            try {
                MusicSource source = dao.sourceById(current.sourceId);
                if (source == null || !source.enabled) return;
                String text = MusicProvider.fetchText(url, source);
                List<MusicLogic.LrcLine> parsed = MusicLogic.parseLrc(text);
                App.onMain(() -> {
                    if (!url.equals(lyricsForUrl)) return;
                    MusicTrack now = MusicPlayer.state().current;
                    if (now == null || !now.sourceKey.equals(current.sourceKey)) return;
                    lyrics = parsed;
                    render();
                });
            } catch (Exception ignored) {
            }
        });
    }

    private void renderQueue() {
        MusicPlayer.State state = MusicPlayer.state();
        queueRoot.removeAllViews();
        List<MusicTrack> tracks = state.queueTracks;
        for (int i = 0; i < tracks.size(); i++) {
            final int index = i;
            MusicTrack track = tracks.get(i);
            LinearLayout row = MusicUi.trackRow(this, track, i == state.queueIndex,
                    state.playing, null);
            row.setOnClickListener(v -> MusicPlayer.jumpTo(this, index));
            queueRoot.addView(row);
        }
    }
}
