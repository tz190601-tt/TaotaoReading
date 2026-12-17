package com.taotao.reading.video;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.taotao.reading.R;
import com.taotao.reading.ui.Design;
import com.taotao.reading.ui.Icons;
import com.taotao.reading.ui.Widgets;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Dimen;

import java.util.List;
import java.util.Map;

public class VideoDetailActivity extends Activity {

    public static final String EXTRA_SITE_KEY = "siteKey";
    public static final String EXTRA_VOD_ID = "vodId";
    public static final String EXTRA_NAME = "name";
    public static final String EXTRA_PIC = "pic";

    private VideoRepository repository;
    private VideoSite site;
    private String siteKey = "";
    private String vodId = "";
    private VodItem item;
    private WatchEntry history;
    private Map<String, EpisodeProgress> progress;
    private boolean favorite;
    private boolean introExpanded;

    private VideoPosterView poster;
    private TextView nameView;
    private TextView metaView;
    private TextView remarksView;
    private TextView actorView;
    private TextView introView;
    private TextView introToggle;
    private TextView playButton;
    private TextView favoriteButton;
    private EpisodeGridView episodeGrid;
    private FrameLayout stateView;
    private LinearLayout contentRoot;
    private int topInset;
    private int bottomInset;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Design.apply(this);
        setTheme(Design.dark ? R.style.AppTheme_Dark : R.style.AppTheme);
        super.onCreate(savedInstanceState);
        repository = new VideoRepository(this);
        Intent intent = getIntent();
        siteKey = nn(intent.getStringExtra(EXTRA_SITE_KEY));
        vodId = nn(intent.getStringExtra(EXTRA_VOD_ID));
        String name = nn(intent.getStringExtra(EXTRA_NAME));
        String pic = nn(intent.getStringExtra(EXTRA_PIC));
        item = VideoItemCache.get(siteKey, vodId);
        if (item == null) {
            item = new VodItem();
            item.id = vodId;
            item.name = name;
            item.pic = pic;
        }
        buildUi();
        setupEdgeToEdge();
        renderHeader();
        loadDetail();
    }

    private static String nn(String s) {
        return s == null ? "" : s;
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
            if (!Design.dark) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            w.getDecorView().setSystemUiVisibility(flags);
        }
        w.setStatusBarColor(android.graphics.Color.TRANSPARENT);
        w.setNavigationBarColor(android.graphics.Color.TRANSPARENT);
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackground(Widgets.fogBackground(this, item.name.isEmpty() ? "影视" : item.name));

        contentRoot = new LinearLayout(this);
        contentRoot.setOrientation(LinearLayout.VERTICAL);
        root.addView(contentRoot, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        int padH = Dimen.dp(this, Design.SPACE_PAGE);
        header.setPadding(padH, Dimen.dp(this, Design.HEADER_TOP), padH,
                Dimen.dp(this, Design.HEADER_BOTTOM));
        ImageView back = new ImageView(this);
        back.setImageDrawable(Icons.of(this, Icons.BACK, Design.textPrimary, 24));
        int backSize = Dimen.dp(this, 40);
        back.setLayoutParams(new LinearLayout.LayoutParams(backSize, backSize));
        back.setPadding(Dimen.dp(this, 8), Dimen.dp(this, 8), Dimen.dp(this, 8), Dimen.dp(this, 8));
        back.setBackground(Widgets.glassPillBg(this));
        back.setClickable(true);
        back.setFocusable(true);
        back.setOnClickListener(v -> finish());
        header.addView(back);
        TextView title = Widgets.text(this, "详情", Design.TEXT_HEADING, Design.textPrimary, true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        titleLp.leftMargin = Dimen.dp(this, Design.SPACE_ITEM);
        header.addView(title, titleLp);
        contentRoot.addView(header);

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        contentRoot.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(padH, Dimen.dp(this, Design.SPACE_SM), padH,
                Dimen.dp(this, Design.SPACE_SECTION));
        scroll.addView(body, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        poster = new VideoPosterView(this);
        top.addView(poster, new LinearLayout.LayoutParams(
                Dimen.dp(this, 104), Dimen.dp(this, 156)));
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        infoLp.leftMargin = Dimen.dp(this, Design.SPACE_ITEM);
        info.setLayoutParams(infoLp);
        nameView = Widgets.text(this, "", Design.TEXT_HEADING, Design.textPrimary, true);
        nameView.setMaxLines(2);
        nameView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(nameView);
        metaView = Widgets.text(this, "", Design.TEXT_SUB, Design.textSecondary, false);
        info.addView(metaView);
        remarksView = Widgets.chip(this, "", true);
        remarksView.setVisibility(View.GONE);
        LinearLayout.LayoutParams remarksLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        remarksLp.topMargin = Dimen.dp(this, Design.SPACE_SM);
        info.addView(remarksView, remarksLp);
        actorView = Widgets.text(this, "", Design.TEXT_META, Design.textTertiary, false);
        actorView.setMaxLines(2);
        actorView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams actorLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        actorLp.topMargin = Dimen.dp(this, Design.SPACE_SM);
        info.addView(actorView, actorLp);
        top.addView(info);
        body.addView(top);

        introView = Widgets.text(this, "", Design.TEXT_BODY, Design.textSecondary, false);
        introView.setLineSpacing(0, 1.35f);
        LinearLayout.LayoutParams introLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        introLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        body.addView(introView, introLp);
        introToggle = Widgets.text(this, "展开", Design.TEXT_SUB, Design.accent, true);
        introToggle.setClickable(true);
        introToggle.setFocusable(true);
        introToggle.setOnClickListener(v -> {
            introExpanded = !introExpanded;
            applyIntroState();
        });
        body.addView(introToggle);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        actionsLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        body.addView(actions, actionsLp);
        playButton = Widgets.primaryButton(this, "播放");
        playButton.setOnClickListener(v -> openPlayer(
                episodeGrid.getSelectedLine(),
                Math.max(0, episodeGrid.getSelectedEpisode())));
        actions.addView(playButton, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        favoriteButton = Widgets.ghostButton(this, "收藏");
        LinearLayout.LayoutParams favLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        favLp.leftMargin = Dimen.dp(this, Design.SPACE_ITEM);
        favoriteButton.setLayoutParams(favLp);
        favoriteButton.setOnClickListener(v -> toggleFavorite());
        actions.addView(favoriteButton);

        TextView episodesTitle = Widgets.sectionTitle(this, "选集");
        LinearLayout.LayoutParams epTitleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        epTitleLp.topMargin = Dimen.dp(this, Design.SPACE_SECTION);
        body.addView(episodesTitle, epTitleLp);
        episodeGrid = new EpisodeGridView(this, 4);
        episodeGrid.setExpandedHeight(true);
        episodeGrid.setListener(new EpisodeGridView.Listener() {
            @Override
            public void onEpisodeSelected(int lineIndex, int episodeIndex) {
                openPlayer(lineIndex, episodeIndex);
            }

            @Override
            public void onLineSelected(int lineIndex) {
            }
        });
        body.addView(episodeGrid, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        stateView = new FrameLayout(this);
        stateView.setClickable(true);
        stateView.setVisibility(View.GONE);
        root.addView(stateView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                topInset = insets.getInsets(WindowInsets.Type.statusBars()).top;
                bottomInset = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            } else {
                topInset = insets.getSystemWindowInsetTop();
                bottomInset = insets.getSystemWindowInsetBottom();
            }
            contentRoot.setPadding(0, topInset, 0, bottomInset);
            return insets;
        });
        setContentView(root);
        root.requestApplyInsets();
    }

    private void renderHeader() {
        poster.setPoster(item.pic, item.name);
        nameView.setText(item.name);
        String meta = item.metaLine();
        metaView.setText(meta);
        metaView.setVisibility(meta.isEmpty() ? View.GONE : View.VISIBLE);
        if (item.remarks.isEmpty()) {
            remarksView.setVisibility(View.GONE);
        } else {
            remarksView.setText(item.remarks);
            remarksView.setVisibility(View.VISIBLE);
        }
        StringBuilder actor = new StringBuilder();
        if (!item.actor.isEmpty()) {
            actor.append("主演：").append(item.actor);
        }
        if (!item.director.isEmpty()) {
            if (actor.length() > 0) {
                actor.append("\n");
            }
            actor.append("导演：").append(item.director);
        }
        actorView.setText(actor.toString());
        actorView.setVisibility(actor.length() == 0 ? View.GONE : View.VISIBLE);
        applyIntroState();
        updateFavoriteButton();
        updatePlayButton();
    }

    private void applyIntroState() {
        String content = item.content == null ? "" : item.content.trim();
        introView.setText(content);
        introView.setVisibility(content.isEmpty() ? View.GONE : View.VISIBLE);
        if (content.length() > 120) {
            introToggle.setVisibility(View.VISIBLE);
            introToggle.setText(introExpanded ? "收起" : "展开");
            introView.setMaxLines(introExpanded ? Integer.MAX_VALUE : 3);
            introView.setEllipsize(introExpanded ? null
                    : android.text.TextUtils.TruncateAt.END);
        } else {
            introToggle.setVisibility(View.GONE);
            introView.setMaxLines(Integer.MAX_VALUE);
        }
    }

    private int advancePastWatched(List<EpisodeParser.PlayLine> lines, int lineIdx, int epIdx) {
        if (lineIdx < 0 || lineIdx >= lines.size() || progress == null) {
            return epIdx;
        }
        EpisodeParser.PlayLine line = lines.get(lineIdx);
        int idx = epIdx;
        while (idx >= 0 && idx + 1 < line.episodes.size()) {
            EpisodeProgress p = progress.get(EpisodeProgress.mapKey(
                    line.name, line.episodes.get(idx).name));
            if (p == null || !p.watched) {
                break;
            }
            idx++;
        }
        return idx;
    }

    private void updateFavoriteButton() {
        favoriteButton.setText(favorite ? "已收藏" : "收藏");
    }

    private void updatePlayButton() {
        if (history != null && history.positionMs > 0
                && !history.episodeName.isEmpty()) {
            playButton.setText("继续播放");
        } else {
            playButton.setText("播放");
        }
    }

    private void toggleFavorite() {
        App.io().execute(() -> {
            boolean now = repository.dao().toggleFavorite(siteKey, item);
            App.onMain(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                favorite = now;
                updateFavoriteButton();
                Widgets.toast(this, now ? "已收藏" : "已取消收藏");
            });
        });
    }

    private void loadDetail() {
        showLoading();
        App.io().execute(() -> {
            site = repository.dao().getSite(siteKey);
            history = repository.dao().getHistory(siteKey, vodId);
            progress = repository.dao().getEpisodeProgress(siteKey, vodId);
            favorite = repository.dao().isFavorite(siteKey, vodId);
            if (site == null) {
                App.onMain(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showError("站点不存在");
                    }
                });
                return;
            }
            try {
                VodItem detail = repository.client().detail(site, vodId);
                App.onMain(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    item = detail;
                    VideoItemCache.put(siteKey, item);
                    renderHeader();
                    List<EpisodeParser.PlayLine> lines = item.lines();
                    int lineIndex = 0;
                    int episodeIndex = lines.isEmpty() ? -1 : 0;
                    if (history != null) {
                        for (int i = 0; i < lines.size(); i++) {
                            if (lines.get(i).name.equals(history.lineName)) {
                                lineIndex = i;
                                int idx = lines.get(i).indexOfEpisode(history.episodeName);
                                if (idx >= 0) {
                                    episodeIndex = idx;
                                }
                                break;
                            }
                        }
                    }
                    episodeIndex = advancePastWatched(lines, lineIndex, episodeIndex);
                    episodeGrid.setLines(lines, progress, lineIndex, episodeIndex);
                    hideState();
                    if (lines.isEmpty()) {
                        showError("该片暂无播放线路");
                    }
                });
            } catch (VideoException e) {
                App.onMain(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showError(e.getMessage());
                    }
                });
            } catch (Exception e) {
                App.onMain(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showError(e.getMessage() == null ? "加载失败" : e.getMessage());
                    }
                });
            }
        });
    }

    private void openPlayer(int lineIndex, int episodeIndex) {
        Intent intent = new Intent(this, VideoPlayerActivity.class);
        intent.putExtra(VideoPlayerActivity.EXTRA_SITE_KEY, siteKey);
        intent.putExtra(VideoPlayerActivity.EXTRA_VOD_ID, vodId);
        intent.putExtra(VideoPlayerActivity.EXTRA_LINE_INDEX, lineIndex);
        intent.putExtra(VideoPlayerActivity.EXTRA_EPISODE_INDEX, episodeIndex);
        startActivity(intent);
    }

    private void showLoading() {
        stateView.removeAllViews();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.addView(new ProgressBar(this));
        stateView.addView(box, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        stateView.setVisibility(View.VISIBLE);
    }

    private void showError(String message) {
        stateView.removeAllViews();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.addView(Widgets.emptyState(this, Icons.INFO, "加载失败",
                message == null ? "" : message));
        TextView retry = Widgets.primaryButton(this, "重试");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        retry.setLayoutParams(lp);
        retry.setOnClickListener(v -> loadDetail());
        box.addView(retry);
        stateView.addView(box, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        stateView.setVisibility(View.VISIBLE);
    }

    private void hideState() {
        stateView.setVisibility(View.GONE);
    }

    @Override
    protected void onResume() {
        super.onResume();
        App.io().execute(() -> {
            WatchEntry h = repository.dao().getHistory(siteKey, vodId);
            Map<String, EpisodeProgress> p =
                    repository.dao().getEpisodeProgress(siteKey, vodId);
            App.onMain(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                history = h;
                progress = p;
                updatePlayButton();
                if (item != null && item.hasPlayData()) {
                    List<EpisodeParser.PlayLine> lines = item.lines();
                    int selLine = episodeGrid.getSelectedLine();
                    int selEp = episodeGrid.getSelectedEpisode();
                    if (history != null) {
                        for (int i = 0; i < lines.size(); i++) {
                            if (lines.get(i).name.equals(history.lineName)) {
                                selLine = i;
                                int idx = lines.get(i).indexOfEpisode(history.episodeName);
                                if (idx >= 0) {
                                    selEp = idx;
                                }
                                break;
                            }
                        }
                        selEp = advancePastWatched(lines, selLine, selEp);
                    }
                    episodeGrid.setLines(lines, progress, selLine, selEp);
                }
            });
        });
    }
}
