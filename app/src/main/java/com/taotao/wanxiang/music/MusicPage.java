package com.taotao.wanxiang.music;

import com.taotao.wanxiang.R;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.taotao.wanxiang.MainActivity;
import com.taotao.wanxiang.ui.Design;
import com.taotao.wanxiang.ui.GlassDialog;
import com.taotao.wanxiang.ui.Icons;
import com.taotao.wanxiang.data.BackupStore;
import com.taotao.wanxiang.ui.PageView;
import com.taotao.wanxiang.ui.PaneLayout;
import com.taotao.wanxiang.ui.UndoBar;
import com.taotao.wanxiang.ui.Widgets;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;
import com.taotao.wanxiang.util.Prefs;

import com.taotao.wanxiang.util.UiCopy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class MusicPage extends PageView implements MusicPlayer.Listener {

    private static final String PREF_TREE_URIS = "music_tree_uris";
    private static final String PREF_RG_RESCAN = "music_rg_rescan_v53";
    private static final String[] TABS = {"歌曲", "专辑", "歌手", "歌单"};

    private final MusicDao dao;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AtomicInteger searchGeneration = new AtomicInteger(0);
    private final MusicSearchTasks onlineTasks = new MusicSearchTasks(App.io());
    private Runnable searchTimeout;

    private LinearLayout header;
    private LinearLayout listRoot;
    private EditText searchInput;
    private TextView localChip;
    private TextView onlineChip;
    private final TextView[] tabChips = new TextView[TABS.length];

    private List<MusicTrack> allTracks = new ArrayList<>();
    private List<MusicTrack> likedTracks = new ArrayList<>();
    private List<MusicTrack> recentTracks = new ArrayList<>();
    private List<MusicTrack> mostTracks = new ArrayList<>();
    private final Map<Long, List<MusicTrack>> playlistCovers =
            new LinkedHashMap<>();
    private List<MusicDao.Playlist> playlists = new ArrayList<>();
    private List<MusicSource> sources = new ArrayList<>();
    private List<MusicTrack> onlineResults = new ArrayList<>();
    private boolean onlineMode;
    private boolean onlineLoading;
    private int tabIndex;
    private int sortMode;
    private String groupTitle;
    private List<MusicTrack> groupTracks;
    private Long openPlaylistId;
    private long playlistRenderGeneration;
    private boolean showLiked;
    private boolean showRecent;
    private boolean showMost;
    private Runnable pendingSearch;
    private String lastStateSignature = "";
    private String pendingExportName = "";
    private List<MusicTrack> pendingExportTracks;
    private AtomicBoolean importCancelled;
    private GlassDialog.Handle importDialog;
    private TextView importStatus;
    private int importShownDone = -1;
    private boolean autoRescanRunning;
    private boolean reloadLoading;
    private boolean reloadPending;
    private PaneLayout paneLayout;
    private LinearLayout paneRoot;
    private MusicUi.CoverView paneCover;
    private TextView paneEmpty;
    private TextView paneTitle;
    private TextView paneArtist;
    private TextView paneTime;
    private ImageView panePlayBtn;
    private LinearLayout paneControls;
    private TextView paneOpenBtn;
    private String paneSignature = "";

    public MusicPage(Context context) {
        super(context);
        dao = new MusicDao(context);
        buildUi(context);
    }

    private void buildUi(Context ctx) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);

        header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.VERTICAL);
        int padH = Dimen.dp(ctx, Design.SPACE_PAGE);
        header.setPadding(padH, Dimen.dp(ctx, Design.HEADER_TOP), padH,
                Dimen.dp(ctx, Design.HEADER_BOTTOM));
        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Widgets.pageTitle(ctx, "音乐");
        titleRow.addView(title, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        ImageView sortButton = Widgets.headerAction(ctx, Icons.LIST, "排序");
        sortButton.setOnClickListener(v -> showSortMenu());
        titleRow.addView(sortButton);
        ImageView plusButton = Widgets.headerAction(ctx, Icons.PLUS, "添加音乐");
        plusButton.setOnClickListener(v -> showAddMenu());
        LinearLayout.LayoutParams plusLp = new LinearLayout.LayoutParams(
                Dimen.dp(ctx, Design.HEADER_ACTION), Dimen.dp(ctx, Design.HEADER_ACTION));
        plusLp.leftMargin = Dimen.dp(ctx, Design.HEADER_ACTION_GAP);
        titleRow.addView(plusButton, plusLp);
        header.addView(titleRow);

        LinearLayout searchRow = new LinearLayout(ctx);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams searchRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        searchRowLp.topMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
        header.addView(searchRow, searchRowLp);
        searchInput = Widgets.searchInput(ctx, "搜索歌曲、歌手、专辑");
        searchInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        searchRow.addView(searchInput, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        localChip = Widgets.chip(ctx, "曲库", true);
        localChip.setOnClickListener(v -> setOnlineMode(false));
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        chipLp.leftMargin = Dimen.dp(ctx, Design.SPACE_SM);
        searchRow.addView(localChip, chipLp);
        onlineChip = Widgets.chip(ctx, "在线", false);
        onlineChip.setOnClickListener(v -> setOnlineMode(true));
        LinearLayout.LayoutParams chipLp2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        chipLp2.leftMargin = Dimen.dp(ctx, Design.SPACE_SM);
        searchRow.addView(onlineChip, chipLp2);

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                if (onlineMode) {
                    cancelSearchTasks();
                    onlineLoading = false;
                    onlineResults = new ArrayList<>();
                    render();
                }
                if (pendingSearch != null) handler.removeCallbacks(pendingSearch);
                pendingSearch = () -> {
                    if (!onlineMode) render();
                };
                handler.postDelayed(pendingSearch, 250);
            }
        });
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (onlineMode) runOnlineSearch();
            return true;
        });

        LinearLayout tabRow = new LinearLayout(ctx);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < TABS.length; i++) {
            final int index = i;
            tabChips[i] = Widgets.chip(ctx, TABS[i], i == 0);
            tabChips[i].setOnClickListener(v -> {
                tabIndex = index;
                groupTitle = null;
                groupTracks = null;
                openPlaylistId = null;
                showLiked = false;
                showRecent = false;
                showMost = false;
                render();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = Dimen.dp(ctx, Design.SPACE_SM);
            tabRow.addView(tabChips[i], lp);
        }
        LinearLayout.LayoutParams tabLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        tabLp.topMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
        header.addView(tabRow, tabLp);
        root.addView(header);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setClipToPadding(false);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        listRoot = new LinearLayout(ctx);
        listRoot.setOrientation(LinearLayout.VERTICAL);
        listRoot.setPadding(0, Dimen.dp(ctx, Design.SPACE_SM), 0,
                Dimen.dp(ctx, Design.SPACE_SECTION));
        scroll.addView(listRoot, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));
        paneLayout = new PaneLayout(ctx, root, buildPlayerPane(ctx));
        addView(paneLayout, new LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT));
    }

    private View buildPlayerPane(Context ctx) {
        ScrollView scroll = new ScrollView(ctx);
        scroll.setClipToPadding(false);
        paneRoot = new LinearLayout(ctx);
        paneRoot.setOrientation(LinearLayout.VERTICAL);
        int padH = Dimen.dp(ctx, Design.SPACE_PAGE);
        paneRoot.setPadding(padH, Dimen.dp(ctx, Design.HEADER_TOP), padH,
                Dimen.dp(ctx, Design.SPACE_SECTION));
        scroll.addView(paneRoot, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));
        paneEmpty = Widgets.text(ctx, "暂无正在播放的歌曲",
                Design.TEXT_BODY, Design.textSecondary, false);
        paneEmpty.setGravity(Gravity.CENTER);
        paneRoot.addView(paneEmpty);
        paneCover = new MusicUi.CoverView(ctx);
        LinearLayout.LayoutParams coverLp = new LinearLayout.LayoutParams(
                Dimen.dp(ctx, 220), Dimen.dp(ctx, 220));
        coverLp.gravity = Gravity.CENTER_HORIZONTAL;
        paneRoot.addView(paneCover, coverLp);
        paneTitle = Widgets.text(ctx, "", Design.TEXT_HEADING,
                Design.textPrimary, true);
        paneTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
        paneRoot.addView(paneTitle, titleLp);
        paneArtist = Widgets.text(ctx, "", Design.TEXT_SUB,
                Design.textSecondary, false);
        paneArtist.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams artistLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        artistLp.topMargin = Dimen.dp(ctx, Design.SPACE_XS);
        paneRoot.addView(paneArtist, artistLp);
        paneTime = Widgets.text(ctx, "", Design.TEXT_SUB,
                Design.textTertiary, false);
        paneTime.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams timeLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        timeLp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
        paneRoot.addView(paneTime, timeLp);
        paneControls = new LinearLayout(ctx);
        paneControls.setOrientation(LinearLayout.HORIZONTAL);
        paneControls.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams controlsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        controlsLp.topMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
        paneRoot.addView(paneControls, controlsLp);
        ImageView prevBtn = MusicUi.iconButton(ctx, Icons.PREV, "上一首", 56);
        prevBtn.setOnClickListener(v -> MusicPlayer.previous(getContext()));
        paneControls.addView(prevBtn);
        panePlayBtn = MusicUi.iconButton(ctx, Icons.PLAY, "播放", 64);
        panePlayBtn.setOnClickListener(v -> MusicPlayer.toggle(getContext()));
        paneControls.addView(panePlayBtn);
        ImageView nextBtn = MusicUi.iconButton(ctx, Icons.NEXT, "下一首", 56);
        nextBtn.setOnClickListener(v -> MusicPlayer.next(getContext()));
        paneControls.addView(nextBtn);
        paneOpenBtn = Widgets.ghostButton(ctx, "打开播放页");
        LinearLayout.LayoutParams openLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        openLp.topMargin = Dimen.dp(ctx, Design.SPACE_SECTION);
        paneOpenBtn.setLayoutParams(openLp);
        paneOpenBtn.setOnClickListener(v -> getContext().startActivity(
                new Intent(getContext(), MusicPlayerActivity.class)));
        paneRoot.addView(paneOpenBtn);
        refreshPlayerPane();
        return scroll;
    }

    private void refreshPlayerPane() {
        if (paneRoot == null) return;
        MusicPlayer.State state = MusicPlayer.state();
        MusicTrack track = state.current;
        String signature = (track == null ? "" : track.sourceKey + "|"
                + track.title + "|" + track.artist) + "|" + state.playing
                + "|" + state.positionMs / 1000 + "|" + state.durationMs;
        if (signature.equals(paneSignature)) return;
        paneSignature = signature;
        boolean has = track != null;
        paneEmpty.setVisibility(has ? GONE : VISIBLE);
        paneCover.setVisibility(has ? VISIBLE : GONE);
        paneTitle.setVisibility(has ? VISIBLE : GONE);
        paneArtist.setVisibility(has ? VISIBLE : GONE);
        paneTime.setVisibility(has ? VISIBLE : GONE);
        paneControls.setVisibility(has ? VISIBLE : GONE);
        paneOpenBtn.setVisibility(has ? VISIBLE : GONE);
        if (!has) return;
        paneCover.setTrack(track);
        paneTitle.setText(track.displayTitle());
        paneArtist.setText(track.displayArtist());
        long duration = state.durationMs > 0 ? state.durationMs
                : track.durationMs;
        paneTime.setText(paneTime.getContext().getString(R.string.playback_progress,
                MusicLogic.formatTime(state.positionMs), MusicLogic.formatTime(duration)));
        panePlayBtn.setImageDrawable(Icons.of(getContext(),
                state.playing ? Icons.PAUSE : Icons.PLAY,
                Design.textPrimary, 22));
        panePlayBtn.setContentDescription(state.playing ? "暂停" : "播放");
    }

    @Override
    public void onInsetsChanged(int topInsetPx, int bottomSpacePx) {
        super.onInsetsChanged(topInsetPx, bottomSpacePx);
        if (header != null) {
            header.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE),
                    topInsetPx + Dimen.dp(getContext(), Design.HEADER_TOP),
                    Dimen.dp(getContext(), Design.SPACE_PAGE),
                    Dimen.dp(getContext(), Design.HEADER_BOTTOM));
        }
        if (listRoot != null) {
            listRoot.setPadding(0, Dimen.dp(getContext(), Design.SPACE_SM), 0,
                    bottomSpacePx + Dimen.dp(getContext(), Design.BOTTOM_CLEARANCE));
        }
        if (paneRoot != null) {
            paneRoot.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE),
                    topInsetPx + Dimen.dp(getContext(), Design.HEADER_TOP),
                    Dimen.dp(getContext(), Design.SPACE_PAGE), bottomSpacePx);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        MusicPlayer.addListener(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        stopOnlineSearch();
        onlineTasks.close();
        MusicPlayer.removeListener(this);
        super.onDetachedFromWindow();
    }

    @Override
    public void onShown() {
        refreshPlayerPane();
        reload();
    }

    @Override
    public void onStateChanged() {
        refreshPlayerPane();
        if (!isShown()) return;
        MusicPlayer.State state = MusicPlayer.state();
        String signature = (state.current == null ? "" : state.current.sourceKey)
                + "|" + state.playing + "|" + state.queueIndex + "|" + state.queueRevision;
        if (signature.equals(lastStateSignature)) return;
        lastStateSignature = signature;
        render();
    }

    public boolean isSearchOpen() {
        return searchInput != null && (searchInput.hasFocus()
                || searchInput.getText().length() > 0);
    }

    public void closeSearch() {
        if (searchInput != null) {
            searchInput.setText("");
            searchInput.clearFocus();
        }
        render();
    }

    @Override
    public boolean handleBack() {
        if (isSearchOpen()) {
            closeSearch();
            return true;
        }
        if (openPlaylistId != null || showLiked || showRecent || showMost
                || groupTracks != null) {
            openPlaylistId = null;
            showLiked = false;
            showRecent = false;
            showMost = false;
            groupTitle = null;
            groupTracks = null;
            render();
            return true;
        }
        if (onlineMode) {
            setOnlineMode(false);
            return true;
        }
        return false;
    }

    public void openRecent() {
        onlineMode = false;
        showLiked = false;
        showRecent = true;
        showMost = false;
        groupTitle = null;
        groupTracks = null;
        openPlaylistId = null;
        tabIndex = 0;
        reload();
    }

    public void openPlaylist(long playlistId) {
        onlineMode = false;
        showLiked = false;
        showRecent = false;
        showMost = false;
        groupTitle = null;
        groupTracks = null;
        tabIndex = 3;
        openPlaylistId = playlistId;
        reload();
    }

    private void setOnlineMode(boolean online) {
        if (!online) {
            cancelSearchTasks();
            onlineLoading = false;
        }
        onlineMode = online;
        Widgets.styleFilterChip(localChip, !online);
        Widgets.styleFilterChip(onlineChip, online);
        render();
    }

    private void reload() {
        if (reloadLoading) {
            reloadPending = true;
            return;
        }
        reloadLoading = true;
        App.io().execute(() -> {
            List<MusicTrack> tracks;
            List<MusicTrack> liked;
            List<MusicTrack> recent;
            List<MusicTrack> most;
            List<MusicDao.Playlist> lists;
            Map<Long, List<MusicTrack>> covers;
            List<MusicSource> srcs;
            try {
                tracks = dao.listTracks();
                liked = dao.listLiked();
                recent = dao.listRecentPlayed(50);
                most = dao.listMostPlayed(50);
                lists = dao.listPlaylists();
                covers = dao.playlistCovers(lists, 12);
                srcs = dao.listSources();
            } catch (Exception e) {
                App.onMain(() -> {
                    reloadLoading = false;
                    if (reloadPending) {
                        reloadPending = false;
                        reload();
                    }
                });
                return;
            }
            App.onMain(() -> {
                reloadLoading = false;
                allTracks = tracks;
                likedTracks = liked;
                recentTracks = recent;
                mostTracks = most;
                playlists = lists;
                playlistCovers.clear();
                playlistCovers.putAll(covers);
                sources = srcs;
                render();
                maybeAutoRescan(tracks);
                if (reloadPending) {
                    reloadPending = false;
                    reload();
                }
            });
        });
    }


    private void maybeAutoRescan(List<MusicTrack> tracks) {
        if (autoRescanRunning) return;
        if (Prefs.getBool(getContext(), PREF_RG_RESCAN, false)) return;
        if (!MusicLogic.needsRescan(tracks)) {
            Prefs.putBool(getContext(), PREF_RG_RESCAN, true);
            return;
        }
        autoRescanRunning = true;
        App.io().execute(() -> {
            MusicImporter.ImportResult result = MusicImporter.rescanLibrary(
                    getContext(), new AtomicBoolean(false), null);
            App.onMain(() -> {
                autoRescanRunning = false;
                if (!result.cancelled) {
                    Prefs.putBool(getContext(), PREF_RG_RESCAN, true);
                    reload();
                }
            });
        });
    }

    private String query() {
        return searchInput == null ? "" : searchInput.getText().toString().trim();
    }

    private void render() {
        if (listRoot == null) return;
        playlistRenderGeneration++;
        for (int i = 0; i < tabChips.length; i++) {
            if (tabChips[i] != null) {
                Widgets.styleFilterChip(tabChips[i], i == tabIndex && !onlineMode);
            }
        }
        listRoot.removeAllViews();
        if (onlineMode) {
            renderOnline();
            return;
        }
        if (showLiked) {
            addBackRow("我喜欢的音乐", () -> GlassDialog.menu(getContext(),
                    "我喜欢的音乐", new String[]{"导出歌单"}, which ->
                            startExport("我喜欢的音乐", likedTracks)));
            if (likedTracks.isEmpty()) {
                listRoot.addView(Widgets.emptyState(getContext(),
                        Icons.TAB_MUSIC, "暂无喜欢的歌曲", "在歌曲菜单里点「喜欢」后会汇总到这里"));
            } else {
                addTrackList(likedTracks);
            }
            return;
        }
        if (showRecent) {
            addBackRow("最近播放", () -> GlassDialog.menu(getContext(),
                    "最近播放", new String[]{"清空记录"}, which ->
                            GlassDialog.confirmDanger(getContext(), "清空记录",
                                    "清空最近播放记录？歌曲仍保留在曲库。",
                                    "清空", () -> App.io().execute(() -> {
                                        dao.clearRecentPlayed();
                                        App.onMain(this::reload);
                                    }))));
            if (recentTracks.isEmpty()) {
                listRoot.addView(Widgets.emptyState(getContext(),
                        Icons.TAB_MUSIC, "暂无播放记录", ""));
            } else {
                addTrackList(recentTracks);
            }
            return;
        }
        if (showMost) {
            addBackRow("最常听", () -> GlassDialog.menu(getContext(),
                    "最常听", new String[]{"清空统计"}, which ->
                            GlassDialog.confirmDanger(getContext(), "清空统计",
                                    "清空播放次数统计？歌曲仍保留在曲库。",
                                    "清空", () -> App.io().execute(() -> {
                                        dao.clearPlayCounts();
                                        App.onMain(this::reload);
                                    }))));
            if (mostTracks.isEmpty()) {
                listRoot.addView(Widgets.emptyState(getContext(),
                        Icons.TAB_MUSIC, "暂无播放记录", ""));
            } else {
                addTrackList(mostTracks);
            }
            return;
        }
        if (openPlaylistId != null) {
            String name = "歌单";
            for (MusicDao.Playlist p : playlists) {
                if (p.id == openPlaylistId) name = p.name;
            }
            final long playlistId = openPlaylistId;
            final String playlistName = name;
            final long generation = playlistRenderGeneration;
            addBackRow(playlistName,
                    () -> showPlaylistMenuById(playlistId, playlistName));
            App.io().execute(() -> {
                List<MusicTrack> tracks = dao.playlistTracks(playlistId);
                App.onMain(() -> {
                    if (generation == playlistRenderGeneration
                            && openPlaylistId != null
                            && openPlaylistId == playlistId
                            && !onlineMode) {
                        listRoot.removeAllViews();
                        addBackRow(playlistName,
                                () -> showPlaylistMenuById(playlistId, playlistName));
                        if (tracks.isEmpty()) {
                            listRoot.addView(Widgets.emptyState(getContext(),
                                    Icons.TAB_MUSIC, "歌单暂无歌曲", "在歌曲菜单里点「加入歌单」添加"));
                        } else {
                            addPlaylistTrackList(playlistId, tracks);
                        }
                    }
                });
            });
            return;
        }
        if (groupTracks != null) {
            addBackRow(groupTitle == null ? "" : groupTitle);
            addTrackList(groupTracks);
            return;
        }
        switch (tabIndex) {
            case 1:
                renderGroups(true);
                break;
            case 2:
                renderGroups(false);
                break;
            case 3:
                renderPlaylists();
                break;
            default:
                renderSongs();
                break;
        }
    }

    private void addBackRow(String title) {
        addBackRow(title, null);
    }

    private void addBackRow(String title, Runnable moreAction) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Dimen.dp(getContext(), Design.SPACE_SM), 0,
                Dimen.dp(getContext(), Design.SPACE_PAGE), Dimen.dp(getContext(), 4));
        ImageView back = MusicUi.iconButton(getContext(), Icons.BACK, "返回", 48);
        back.setOnClickListener(v -> {
            groupTitle = null;
            groupTracks = null;
            openPlaylistId = null;
            showLiked = false;
            showRecent = false;
            showMost = false;
            render();
        });
        row.addView(back);
        TextView label = Widgets.text(getContext(), title, Design.TEXT_HEADING,
                Design.textPrimary, true);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(label, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (moreAction != null) {
            ImageView more = MusicUi.iconButton(getContext(), Icons.MORE,
                    title + "更多", 48);
            more.setOnClickListener(v -> moreAction.run());
            row.addView(more);
        }
        listRoot.addView(row);
    }

    private List<MusicTrack> filteredTracks() {
        String q = query();
        List<MusicTrack> out = new ArrayList<>();
        for (MusicTrack t : allTracks) {
            if (q.isEmpty()
                    || MusicLogic.searchRank(t.title, t.artist, t.album, q) >= 0) {
                out.add(t);
            }
        }
        if (!q.isEmpty()) {
            MusicLogic.sortBySearchRank(out, q);
        } else if (sortMode == 1) {
            Collections.sort(out, Comparator.comparing(
                    (MusicTrack t) -> t.displayArtist().toLowerCase(java.util.Locale.ROOT))
                    .thenComparing(t -> t.displayTitle().toLowerCase(java.util.Locale.ROOT)));
        } else if (sortMode == 2) {
            Collections.sort(out, (a, b) -> Long.compare(b.addTime, a.addTime));
        }
        return out;
    }

    private void addEntryRow(String label, List<MusicTrack> tracks,
                             Runnable action) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Dimen.dp(getContext(), 14),
                Dimen.dp(getContext(), 12), Dimen.dp(getContext(), 10),
                Dimen.dp(getContext(), 12));
        row.setBackground(Widgets.pressBg(getContext(),
                Widgets.translucentSurface(), Design.RADIUS_CARD));
        MusicUi.MosaicCoverView mosaic = new MusicUi.MosaicCoverView(getContext());
        mosaic.setTracks(tracks);
        int mosaicSize = Dimen.dp(getContext(), 52);
        row.addView(mosaic, new LinearLayout.LayoutParams(
                mosaicSize, mosaicSize));
        TextView labelView = Widgets.text(getContext(), label,
                Design.TEXT_BODY, Design.textPrimary, true);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        labelLp.leftMargin = Dimen.dp(getContext(), Design.SPACE_ITEM);
        row.addView(labelView, labelLp);
        ImageView chevron = new ImageView(getContext());
        chevron.setImageDrawable(Icons.of(getContext(),
                Icons.CHEVRON_RIGHT, Design.textTertiary, 20));
        int chevronSize = Dimen.dp(getContext(), 32);
        row.addView(chevron, new LinearLayout.LayoutParams(
                chevronSize, chevronSize));
        row.setContentDescription(label);
        row.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Dimen.dp(getContext(), Design.SPACE_PAGE);
        lp.rightMargin = Dimen.dp(getContext(), Design.SPACE_PAGE);
        lp.bottomMargin = Dimen.dp(getContext(), Design.SPACE_ITEM);
        listRoot.addView(row, lp);
    }

    private void renderSongs() {
        if (query().isEmpty()) {
            LinearLayout likedRow = new LinearLayout(getContext());
            likedRow.setOrientation(LinearLayout.HORIZONTAL);
            likedRow.setGravity(Gravity.CENTER_VERTICAL);
            likedRow.setPadding(Dimen.dp(getContext(), 14),
                    Dimen.dp(getContext(), 12), Dimen.dp(getContext(), 10),
                    Dimen.dp(getContext(), 12));
            likedRow.setBackground(Widgets.pressBg(getContext(),
                    Widgets.translucentSurface(), Design.RADIUS_CARD));
            if (likedTracks.isEmpty()) {
                likedRow.addView(Widgets.iconTile(getContext(), Icons.HEART,
                        Design.accent, Design.accentSoft, 52, 26));
            } else {
                MusicUi.MosaicCoverView mosaic =
                        new MusicUi.MosaicCoverView(getContext());
                mosaic.setTracks(likedTracks);
                int mosaicSize = Dimen.dp(getContext(), 52);
                likedRow.addView(mosaic,
                        new LinearLayout.LayoutParams(mosaicSize, mosaicSize));
            }
            TextView label = Widgets.text(getContext(), "我喜欢的音乐",
                    Design.TEXT_BODY, Design.textPrimary, true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = Dimen.dp(getContext(), Design.SPACE_ITEM);
            likedRow.addView(label, lp);
            ImageView likedChevron = new ImageView(getContext());
            likedChevron.setImageDrawable(Icons.of(getContext(),
                    Icons.CHEVRON_RIGHT, Design.textTertiary, 20));
            int likedChevronSize = Dimen.dp(getContext(), 32);
            likedRow.addView(likedChevron,
                    new LinearLayout.LayoutParams(likedChevronSize, likedChevronSize));
            likedRow.setOnClickListener(v -> {
                showLiked = true;
                render();
            });
            LinearLayout.LayoutParams likedLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            likedLp.leftMargin = Dimen.dp(getContext(), Design.SPACE_PAGE);
            likedLp.rightMargin = Dimen.dp(getContext(), Design.SPACE_PAGE);
            likedLp.topMargin = Dimen.dp(getContext(), Design.SPACE_SM);
            likedLp.bottomMargin = Dimen.dp(getContext(), Design.SPACE_ITEM);
            listRoot.addView(likedRow, likedLp);
            if (!recentTracks.isEmpty()) {
                addEntryRow("最近播放", recentTracks, () -> {
                    showRecent = true;
                    render();
                });
            }
            if (!mostTracks.isEmpty()) {
                addEntryRow("最常听", mostTracks, () -> {
                    showMost = true;
                    render();
                });
            }
        }
        List<MusicTrack> tracks = filteredTracks();
        if (tracks.isEmpty()) {
            listRoot.addView(Widgets.emptyState(getContext(), Icons.TAB_MUSIC,
                    query().isEmpty() ? "暂无音乐" : UiCopy.noResult(query()),
                    query().isEmpty() ? "添加本地音乐，或导入音乐源后开始聆听" : null));
            if (query().isEmpty()) {
                TextView add = Widgets.primaryButton(getContext(), "添加音乐");
                add.setOnClickListener(v -> showAddMenu());
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.gravity = Gravity.CENTER_HORIZONTAL;
                listRoot.addView(add, lp);
            }
            return;
        }
        addTrackList(tracks);
    }

    private void addTrackList(List<MusicTrack> tracks) {
        if (tracks.isEmpty()) return;
        MusicPlayer.State state = MusicPlayer.state();
        LinearLayout card = Widgets.groupCard(getContext());
        for (int i = 0; i < tracks.size(); i++) {
            final int index = i;
            final MusicTrack track = tracks.get(i);
            boolean current = state.current != null && state.current.id == track.id
                    && track.id > 0;
            if (i > 0) card.addView(Widgets.insetDivider(getContext(), 78));
            LinearLayout row = MusicUi.trackRow(getContext(), track, current,
                    state.playing, v -> showTrackMenu(track, tracks));
            row.setOnClickListener(v -> playFromList(tracks, index));
            card.addView(row);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Dimen.dp(getContext(), Design.SPACE_PAGE);
        lp.rightMargin = Dimen.dp(getContext(), Design.SPACE_PAGE);
        listRoot.addView(card, lp);
    }

    private void addPlaylistTrackList(long playlistId, List<MusicTrack> tracks) {
        if (tracks.isEmpty()) return;
        MusicPlayer.State state = MusicPlayer.state();
        LinearLayout card = Widgets.groupCard(getContext());
        for (int i = 0; i < tracks.size(); i++) {
            final int index = i;
            final MusicTrack track = tracks.get(i);
            boolean current = state.current != null && state.current.id == track.id
                    && track.id > 0;
            if (i > 0) card.addView(Widgets.insetDivider(getContext(), 78));
            LinearLayout row = MusicUi.trackRow(getContext(), track, current,
                    state.playing,
                    v -> showPlaylistTrackMenu(playlistId, tracks, index));
            row.setOnClickListener(v -> playFromList(tracks, index));
            card.addView(row);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Dimen.dp(getContext(), Design.SPACE_PAGE);
        lp.rightMargin = Dimen.dp(getContext(), Design.SPACE_PAGE);
        listRoot.addView(card, lp);
    }

    private void showPlaylistTrackMenu(long playlistId, List<MusicTrack> tracks,
                                       int index) {
        MusicTrack track = tracks.get(index);
        List<String> items = new ArrayList<>();
        if (index > 0) items.add("上移");
        if (index < tracks.size() - 1) items.add("下移");
        items.add("移出歌单");
        items.add("下一首播放");
        items.add("加入队尾");
        GlassDialog.menu(getContext(), track.displayTitle(),
                items.toArray(new String[0]), which -> {
                    String item = items.get(which);
                    if (item.equals("上移") || item.equals("下移")) {
                        List<Long> ids = new ArrayList<>();
                        for (MusicTrack t : tracks) ids.add(t.id);
                        List<Long> moved = M3uPlaylist.moved(ids, index,
                                item.equals("上移") ? -1 : 1);
                        if (moved == null) return;
                        App.io().execute(() -> {
                            dao.reorderPlaylist(playlistId, moved);
                            App.onMain(this::reload);
                        });
                    } else if (item.equals("移出歌单")) {
                        App.io().execute(() -> {
                            BackupStore.Snapshot snap = BackupStore.snapshot(
                                    getContext(), "music_playlist_items",
                                    "playlist_id=? AND track_id=?",
                                    new String[]{String.valueOf(playlistId),
                                            String.valueOf(track.id)});
                            dao.removeFromPlaylist(playlistId, track.id);
                            App.onMain(() -> {
                                reload();
                                UndoBar.show(getContext(), "已移出歌单",
                                        () -> App.io().execute(() -> {
                                            BackupStore.restore(getContext(), snap);
                                            App.onMain(this::reload);
                                        }),
                                        () -> BackupStore.purge(snap));
                            });
                        });
                    } else if (item.equals("下一首播放")) {
                        ensureId(track, id -> MusicPlayer.insertNext(getContext(), id));
                    } else {
                        ensureId(track, id -> MusicPlayer.appendQueue(getContext(), id));
                    }
                });
    }

    private void playFromList(List<MusicTrack> tracks, int index) {
        if (android.os.Build.VERSION.SDK_INT >= 33
                && getContext() instanceof Activity) {
            Activity activity = (Activity) getContext();
            if (activity.checkSelfPermission(
                    android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                activity.requestPermissions(new String[]{
                        android.Manifest.permission.POST_NOTIFICATIONS}, 4102);
            }
        }
        App.io().execute(() -> {
            List<Long> ids = new ArrayList<>();
            for (MusicTrack t : tracks) {
                long id = t.id > 0 ? t.id : dao.upsertTrack(t);
                ids.add(id);
            }
            App.onMain(() -> MusicPlayer.playQueue(getContext(), ids, index));
        });
    }

    private void renderGroups(boolean byAlbum) {
        List<MusicLogic.TrackGroup> groups =
                MusicLogic.groupTracks(filteredTracks(), byAlbum);
        if (groups.isEmpty()) {
            listRoot.addView(Widgets.emptyState(getContext(), Icons.TAB_MUSIC,
                    query().isEmpty() ? "暂无音乐" : UiCopy.noResult(query()),
                    query().isEmpty() ? "添加本地音乐，或导入音乐源后开始聆听" : null));
            if (query().isEmpty()) {
                TextView add = Widgets.primaryButton(getContext(), "添加音乐");
                add.setOnClickListener(v -> showAddMenu());
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.gravity = Gravity.CENTER_HORIZONTAL;
                listRoot.addView(add, lp);
            }
            return;
        }
        for (MusicLogic.TrackGroup group : groups) {
            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE),
                    Dimen.dp(getContext(), 9), Dimen.dp(getContext(), 10),
                    Dimen.dp(getContext(), 9));
            row.setBackground(Widgets.pressBg(getContext(),
                    android.graphics.Color.TRANSPARENT, 0));
            MusicUi.CoverView cover = new MusicUi.CoverView(getContext());
            int size = Dimen.dp(getContext(), 52);
            row.addView(cover, new LinearLayout.LayoutParams(size, size));
            MusicTrack coverTrack = null;
            for (MusicTrack t : group.tracks) {
                if (!t.isOnline()) {
                    coverTrack = t;
                    break;
                }
                if (coverTrack == null) coverTrack = t;
            }
            if (coverTrack != null) cover.setTrack(coverTrack);
            LinearLayout texts = new LinearLayout(getContext());
            texts.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            textsLp.leftMargin = Dimen.dp(getContext(), Design.SPACE_ITEM);
            row.addView(texts, textsLp);
            TextView label = Widgets.text(getContext(), group.title,
                    Design.TEXT_BODY, Design.textPrimary, false);
            label.setSingleLine(true);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            texts.addView(label);
            if (group.subtitle != null && !group.subtitle.isEmpty()) {
                TextView sub = Widgets.text(getContext(), group.subtitle,
                        Design.TEXT_SUB, Design.textSecondary, false);
                sub.setSingleLine(true);
                sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams subLp =
                        new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT);
                subLp.topMargin = Dimen.dp(getContext(), 3);
                texts.addView(sub, subLp);
            }
            ImageView chevron = new ImageView(getContext());
            chevron.setImageDrawable(Icons.of(getContext(),
                    Icons.CHEVRON_RIGHT, Design.textTertiary, 20));
            int chevronSize = Dimen.dp(getContext(), 32);
            row.addView(chevron, new LinearLayout.LayoutParams(
                    chevronSize, chevronSize));
            final MusicLogic.TrackGroup selected = group;
            row.setOnClickListener(v -> {
                groupTitle = selected.title;
                groupTracks = new ArrayList<>(selected.tracks);
                render();
            });
            listRoot.addView(row);
        }
    }

    private void renderPlaylists() {
        LinearLayout createRow = new LinearLayout(getContext());
        createRow.setOrientation(LinearLayout.HORIZONTAL);
        createRow.setGravity(Gravity.CENTER_VERTICAL);
        createRow.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE),
                Dimen.dp(getContext(), 10), Dimen.dp(getContext(), Design.SPACE_PAGE),
                Dimen.dp(getContext(), 10));
        createRow.setBackground(Widgets.pressBg(getContext(),
                android.graphics.Color.TRANSPARENT, 0));
        int size = Dimen.dp(getContext(), 52);
        createRow.addView(Widgets.iconTile(getContext(), Icons.PLUS,
                Design.accent, Design.accentSoft, 52, 26));
        TextView label = Widgets.text(getContext(), "新建歌单",
                Design.TEXT_BODY, Design.textPrimary, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = Dimen.dp(getContext(), Design.SPACE_ITEM);
        createRow.addView(label, lp);
        createRow.setOnClickListener(v -> promptPlaylistName(null));
        listRoot.addView(createRow);

        for (MusicDao.Playlist playlist : playlists) {
            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE),
                    Dimen.dp(getContext(), 8), Dimen.dp(getContext(), Design.SPACE_SM),
                    Dimen.dp(getContext(), 8));
            row.setBackground(Widgets.pressBg(getContext(),
                    android.graphics.Color.TRANSPARENT, 0));
            List<MusicTrack> covers = playlistCovers.get(playlist.id);
            if (covers == null || covers.isEmpty()) {
                row.addView(Widgets.iconTile(getContext(), Icons.LIST,
                        Design.textSecondary, Design.surfaceAlt, 52, 26));
            } else {
                MusicUi.MosaicCoverView mosaic =
                        new MusicUi.MosaicCoverView(getContext());
                mosaic.setTracks(covers);
                int mosaicSize = Dimen.dp(getContext(), 52);
                row.addView(mosaic,
                        new LinearLayout.LayoutParams(mosaicSize, mosaicSize));
            }
            TextView name = Widgets.text(getContext(), playlist.name,
                    Design.TEXT_BODY, Design.textPrimary, false);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            nameLp.leftMargin = Dimen.dp(getContext(), Design.SPACE_ITEM);
            row.addView(name, nameLp);
            ImageView more = MusicUi.iconButton(getContext(), Icons.MORE,
                    playlist.name + "更多", 48);
            more.setOnClickListener(v -> showPlaylistMenu(playlist));
            row.addView(more);
            row.setOnClickListener(v -> {
                openPlaylistId = playlist.id;
                render();
            });
            listRoot.addView(row);
        }
    }

    private void promptPlaylistName(MusicDao.Playlist existing) {
        EditText edit = new EditText(getContext());
        edit.setHint("歌单名称");
        edit.setSingleLine(true);
        edit.setTextSize(Design.TEXT_BODY);
        edit.setTextColor(Design.textPrimary);
        edit.setHintTextColor(Design.textTertiary);
        if (existing != null) edit.setText(existing.name);
        new GlassDialog.Builder(getContext())
                .title(existing == null ? "新建歌单" : "重命名歌单")
                .content(edit)
                .positive("保存", () -> {
                    String name = edit.getText().toString().trim();
                    if (name.isEmpty()) return;
                    App.io().execute(() -> {
                        if (existing == null) dao.createPlaylist(name);
                        else dao.renamePlaylist(existing.id, name);
                        App.onMain(this::reload);
                    });
                })
                .negative("取消", null)
                .show();
    }

    private void showPlaylistMenuById(long playlistId, String name) {
        MusicDao.Playlist playlist = new MusicDao.Playlist();
        playlist.id = playlistId;
        playlist.name = name;
        showPlaylistMenu(playlist);
    }

    private void showPlaylistMenu(MusicDao.Playlist playlist) {
        GlassDialog.menu(getContext(), playlist.name,
                new String[]{"播放", "导出歌单", "重命名", "删除歌单"}, which -> {
                    if (which == 1) {
                        App.io().execute(() -> {
                            List<MusicTrack> tracks = dao.playlistTracks(playlist.id);
                            App.onMain(() -> startExport(playlist.name, tracks));
                        });
                    } else if (which == 0) {
                        App.io().execute(() -> {
                            List<MusicTrack> tracks = dao.playlistTracks(playlist.id);
                            List<Long> ids = new ArrayList<>();
                            for (MusicTrack t : tracks) ids.add(t.id);
                            App.onMain(() -> {
                                if (ids.isEmpty()) {
                                    Widgets.toast(getContext(), "歌单是空的");
                                } else {
                                    MusicPlayer.playQueue(getContext(), ids, 0);
                                }
                            });
                        });
                    } else if (which == 2) {
                        promptPlaylistName(playlist);
                    } else {
                        GlassDialog.confirmDanger(getContext(), "删除歌单",
                                "删除「" + playlist.name + "」？歌曲仍保留在曲库。",
                                "删除", () -> App.io().execute(() -> {
                                    BackupStore.Snapshot snap =
                                            BackupStore.snapshot(getContext(),
                                                    "music_playlists", "id=?",
                                                    new String[]{String.valueOf(
                                                            playlist.id)});
                                    BackupStore.snapshotInto(getContext(), snap,
                                            "music_playlist_items",
                                            "playlist_id=?",
                                            new String[]{String.valueOf(
                                                    playlist.id)});
                                    dao.deletePlaylist(playlist.id);
                                    App.onMain(() -> {
                                        reload();
                                        UndoBar.show(getContext(),
                                                "已删除歌单「" + playlist.name + "」",
                                                () -> App.io().execute(() -> {
                                                    BackupStore.restore(
                                                            getContext(), snap);
                                                    App.onMain(this::reload);
                                                }),
                                                () -> BackupStore.purge(snap));
                                    });
                                }));
                    }
                });
    }

    private void renderOnline() {
        boolean hasEnabled = false;
        for (MusicSource s : sources) {
            if (s.enabled) hasEnabled = true;
        }
        if (!hasEnabled) {
            listRoot.addView(Widgets.emptyState(getContext(), Icons.TAB_MUSIC,
                    "暂无启用的音乐源", ""));
            TextView go = Widgets.primaryButton(getContext(), "音乐源管理");
            go.setOnClickListener(v -> getContext().startActivity(
                    new Intent(getContext(), MusicSourcesActivity.class)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            listRoot.addView(go, lp);
            return;
        }
        if (onlineLoading) {
            listRoot.addView(Widgets.emptyState(getContext(), Icons.SEARCH,
                    "搜索中…", ""));
            return;
        }
        if (query().isEmpty()) {
            listRoot.addView(Widgets.emptyState(getContext(), Icons.SEARCH,
                    "输入关键词搜索在线歌曲", ""));
            return;
        }
        if (onlineResults.isEmpty()) {
            listRoot.addView(Widgets.emptyState(getContext(), Icons.SEARCH,
                    UiCopy.noResult(query()), null));
            return;
        }
        MusicPlayer.State state = MusicPlayer.state();
        for (int i = 0; i < onlineResults.size(); i++) {
            final int index = i;
            final MusicTrack track = onlineResults.get(i);
            boolean current = state.current != null
                    && state.current.sourceKey.equals(track.sourceKey);
            MusicTrack display = track.copy();
            display.artist = track.displayArtist() + " · " + sourceName(track.sourceId);
            LinearLayout row = MusicUi.trackRow(getContext(), display, current,
                    state.playing, v -> showTrackMenu(track, onlineResults));
            row.setOnClickListener(v -> playFromList(onlineResults, index));
            listRoot.addView(row);
        }
    }

    private String sourceName(String sourceId) {
        for (MusicSource s : sources) {
            if (s.id.equals(sourceId)) return s.name;
        }
        return sourceId;
    }

    private int cancelSearchTasks() {
        int generation = searchGeneration.incrementAndGet();
        if (searchTimeout != null) handler.removeCallbacks(searchTimeout);
        searchTimeout = null;
        onlineTasks.cancel();
        onlineLoading = false;
        return generation;
    }

    public void stopOnlineSearch() {
        cancelSearchTasks();
        if (pendingSearch != null) handler.removeCallbacks(pendingSearch);
    }

    private void runOnlineSearch() {
        String q = query();
        if (q.isEmpty()) {
            cancelSearchTasks();
            onlineLoading = false;
            onlineResults = new ArrayList<>();
            render();
            return;
        }
        final int generation = cancelSearchTasks();
        final MusicV3.SearchSession session = new MusicV3.SearchSession(
                generation, android.os.SystemClock.elapsedRealtime());
        onlineLoading = true;
        onlineResults = new ArrayList<>();
        render();
        List<MusicSource> enabled = new ArrayList<>();
        for (MusicSource source : sources) {
            if (source.enabled) enabled.add(source);
        }
        if (enabled.isEmpty()) {
            onlineLoading = false;
            render();
            return;
        }
        final List<MusicTrack> collected =
                Collections.synchronizedList(new ArrayList<>());
        final AtomicInteger remaining = new AtomicInteger(enabled.size());
        onlineTasks.submit(enabled, () -> session.accept(searchGeneration.get(),
                android.os.SystemClock.elapsedRealtime()), source -> {
            List<MusicTrack> found = new ArrayList<>();
            try {
                found = MusicProvider.search(source, q, 1).tracks;
            } catch (Exception ignored) {
            }
            boolean last = remaining.decrementAndGet() == 0;
            if (!session.accept(searchGeneration.get(), android.os.SystemClock.elapsedRealtime())) {
                return;
            }
            collected.addAll(found);
            App.onMain(() -> {
                if (!session.accept(searchGeneration.get(),
                        android.os.SystemClock.elapsedRealtime()) || !onlineMode) {
                    return;
                }
                List<MusicTrack> snapshot;
                synchronized (collected) {
                    snapshot = new ArrayList<>(collected);
                }
                onlineResults = snapshot;
                if (last || !onlineResults.isEmpty()) {
                    onlineLoading = false;
                }
                render();
            });
        });
        searchTimeout = () -> {
            if (generation == searchGeneration.get()) {
                cancelSearchTasks();
                onlineLoading = false;
                if (onlineMode) render();
            }
        };
        handler.postDelayed(searchTimeout, MusicV3.SEARCH_DEADLINE_MS);
    }

    private void showAlternateSources(MusicTrack original) {
        List<MusicSource> others = new ArrayList<>();
        for (MusicSource source : sources) {
            if (source.enabled && !source.id.equals(original.sourceId)) {
                others.add(source);
            }
        }
        if (others.isEmpty()) {
            Widgets.toast(getContext(), "没有其他已启用音乐源");
            return;
        }
        Widgets.toast(getContext(), "正在其他来源查找…");
        final int generation = cancelSearchTasks();
        final MusicV3.SearchSession session = new MusicV3.SearchSession(
                generation, android.os.SystemClock.elapsedRealtime());
        String q = original.displayTitle();
        final List<MusicTrack> candidates =
                Collections.synchronizedList(new ArrayList<>());
        final AtomicInteger remaining = new AtomicInteger(others.size());
        onlineTasks.submit(others, () -> session.accept(searchGeneration.get(),
                android.os.SystemClock.elapsedRealtime()), source -> {
            try {
                for (MusicTrack candidate
                        : MusicProvider.search(source, q, 1).tracks) {
                    if (MusicV3.classifyMatch(original, candidate)
                            != MusicV3.MATCH_NONE) {
                        candidates.add(candidate);
                    }
                }
            } catch (Exception ignored) {
            }
            if (remaining.decrementAndGet() != 0) return;
            App.onMain(() -> {
                if (!session.accept(searchGeneration.get(),
                        android.os.SystemClock.elapsedRealtime())) {
                    return;
                }
                List<MusicTrack> sorted = new ArrayList<>(candidates);
                MusicV3.sortCandidates(original, sorted);
                if (sorted.size() > 20) {
                    sorted = new ArrayList<>(sorted.subList(0, 20));
                }
                if (sorted.isEmpty()) {
                    Widgets.toast(getContext(), "其他来源未找到同一首");
                    return;
                }
                String[] labels = new String[sorted.size()];
                for (int i = 0; i < sorted.size(); i++) {
                    MusicTrack candidate = sorted.get(i);
                    StringBuilder label = new StringBuilder();
                    label.append(candidate.displayTitle()).append(" · ")
                            .append(candidate.displayArtist());
                    if (candidate.version != null
                            && !candidate.version.isEmpty()) {
                        label.append(" · ").append(candidate.version);
                    }
                    if (candidate.durationMs > 0) {
                        label.append(" · ").append(
                                MusicLogic.formatTime(candidate.durationMs));
                    }
                    label.append(" · ").append(sourceName(candidate.sourceId));
                    if (MusicV3.classifyMatch(original, candidate)
                            != MusicV3.MATCH_EXACT) {
                        label.append(" · 需确认版本");
                    }
                    labels[i] = label.toString();
                }
                final List<MusicTrack> choices = sorted;
                GlassDialog.menu(getContext(), "换个来源（仅本次播放）",
                        labels, which -> {
                            MusicTrack chosen = choices.get(which);
                            List<MusicTrack> single = new ArrayList<>();
                            single.add(chosen);
                            playFromList(single, 0);
                        });
            });
        });
        searchTimeout = () -> {
            if (generation == searchGeneration.get()
                    && remaining.get() > 0) {
                cancelSearchTasks();
                Widgets.toast(getContext(), "查找超时，未切换来源");
            }
        };
        handler.postDelayed(searchTimeout, MusicV3.SEARCH_DEADLINE_MS);
    }

    private void showTrackMenu(MusicTrack track, List<MusicTrack> contextList) {
        boolean liked = track.likedAt > 0;
        String[] items = {"下一首播放", "加入队尾", liked ? "取消喜欢" : "喜欢",
                "加入歌单", "换个来源", "文件信息", "移出曲库", "在 Spotify 搜索"};
        GlassDialog.menu(getContext(), track.displayTitle(), items, which -> {
            switch (which) {
                case 0:
                    ensureId(track, id -> MusicPlayer.insertNext(getContext(), id));
                    break;
                case 1:
                    ensureId(track, id -> MusicPlayer.appendQueue(getContext(), id));
                    break;
                case 2:
                    ensureId(track, id -> App.io().execute(() -> {
                        dao.setLiked(id, !liked);
                        App.onMain(this::reload);
                    }));
                    break;
                case 3:
                    choosePlaylist(track);
                    break;
                case 4:
                    showAlternateSources(track);
                    break;
                case 5: {
                    String info = track.displayTitle() + "\n" + track.playbackArtist()
                            + (track.album == null || track.album.isEmpty()
                                    ? "" : "\n" + track.album)
                            + (track.durationMs > 0
                                    ? "\n" + MusicLogic.formatTime(track.durationMs) : "")
                            + (track.isOnline()
                                    ? "\n" + sourceName(track.sourceId) : "\n本地文件");
                    GlassDialog.info(getContext(), "文件信息", info);
                    break;
                }
                case 7:
                    MusicUi.findOnSpotify(getContext(), track);
                    break;
                case 6:
                    GlassDialog.confirmDanger(getContext(), "移出曲库",
                            "移出「" + track.displayTitle()
                                    + "」？只移除应用索引，不删除原文件。",
                            "移出", () -> ensureId(track, id -> MusicPlaybackService.changeLibrary(
                                    () -> removeLibraryTrack(track, id))));
                    break;
                default:
                    break;
            }
        });
    }

    private void removeLibraryTrack(MusicTrack track, long id) {
        try {
            MusicDao.RemovedTrack removed = dao.removeTrack(id, true);
            App.onMain(() -> {
                if (removed == null) {
                    Widgets.toast(getContext(), "移出失败");
                    return;
                }
                MusicPlaybackService.onTrackRemoved(id);
                reload();
                UndoBar.show(getContext(), "已移出「" + track.displayTitle() + "」",
                        () -> MusicPlaybackService.changeLibrary(() -> restoreLibraryTrack(track, removed)),
                        null);
            });
        } catch (RuntimeException failure) {
            App.onMain(() -> Widgets.toast(getContext(), "移出失败"));
        }
    }

    private void restoreLibraryTrack(MusicTrack track, MusicDao.RemovedTrack removed) {
        try {
            boolean restored = dao.restoreTrack(removed);
            App.onMain(() -> {
                if (restored) MusicPlaybackService.onTrackRestored(track, removed.before.trackIds);
                else Widgets.toast(getContext(), "恢复失败");
                reload();
            });
        } catch (RuntimeException failure) {
            App.onMain(() -> Widgets.toast(getContext(), "恢复失败"));
        }
    }

    private interface IdCallback {
        void onId(long id);
    }

    private void ensureId(MusicTrack track, IdCallback callback) {
        if (track.id > 0) {
            callback.onId(track.id);
            return;
        }
        App.io().execute(() -> {
            long id = dao.upsertTrack(track);
            App.onMain(() -> callback.onId(id));
        });
    }

    private void choosePlaylist(MusicTrack track) {
        if (playlists.isEmpty()) {
            promptPlaylistName(null);
            return;
        }
        String[] names = new String[playlists.size()];
        for (int i = 0; i < playlists.size(); i++) names[i] = playlists.get(i).name;
        GlassDialog.menu(getContext(), "加入歌单", names, which -> {
            MusicDao.Playlist playlist = playlists.get(which);
            ensureId(track, id -> App.io().execute(() -> {
                dao.addToPlaylist(playlist.id, id);
                App.onMain(() -> Widgets.toast(getContext(), "已加入" + playlist.name));
            }));
        });
    }

    private void showSortMenu() {
        GlassDialog.menu(getContext(), "排序",
                new String[]{"按歌名", "按歌手", "最近导入"}, which -> {
                    sortMode = which;
                    render();
                });
    }

    private void showAddMenu() {
        GlassDialog.menu(getContext(), "添加音乐",
                new String[]{"选择音频文件", "添加目录", "导入歌单", "导入音乐源", "重新扫描", "在线缓存"},
                which -> {
                    Activity activity = (Activity) getContext();
                    if (which == 2) {
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("*/*");
                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        activity.startActivityForResult(intent,
                                MainActivity.REQ_MUSIC_PLAYLIST_IMPORT);
                    } else if (which == 0) {
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("audio/*");
                        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                        activity.startActivityForResult(intent,
                                MainActivity.REQ_MUSIC_FILES);
                    } else if (which == 1) {
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                        activity.startActivityForResult(intent,
                                MainActivity.REQ_MUSIC_TREE);
                    } else if (which == 3) {
                        getContext().startActivity(
                                new Intent(getContext(), MusicSourcesActivity.class));
                    } else if (which == 5) {
                        showCacheMenu();
                    } else {
                        rescanLibraryAndTrees();
                    }
                });
    }


    private void showCacheMenu() {
        App.io().execute(() -> {
            long size = MusicCache.sizeBytes(getContext());
            int cap = MusicCache.capMb(getContext());
            App.onMain(() -> {
                String[] items = {"上限 256 MB", "上限 512 MB",
                        "上限 1 GB", "上限 2 GB", "清除缓存"};
                int[] caps = {256, 512, 1024, 2048};
                GlassDialog.menu(getContext(),
                        "在线缓存 " + MusicLogic.formatBytes(size)
                                + " / " + MusicLogic.formatBytes(
                                        cap * 1024L * 1024L),
                        items, which -> {
                            if (which < caps.length) {
                                MusicCache.setCapMb(getContext(), caps[which]);
                                Widgets.toast(getContext(), "缓存上限已更新");
                            } else {
                                App.io().execute(() -> {
                                    MusicCache.ClearResult result = MusicCache.clear(getContext());
                                    App.onMain(() -> Widgets.toast(getContext(),
                                            result == MusicCache.ClearResult.CLEARED ? "缓存已清除"
                                            : result == MusicCache.ClearResult.BUSY ? "缓存使用中，请稍后重试"
                                            : "缓存未能全部清除"));
                                });
                            }
                        });
            });
        });
    }

    public void handleFilesResult(Intent data) {
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                Uri uri = data.getClipData().getItemAt(i).getUri();
                if (uri != null) uris.add(uri);
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        for (Uri uri : uris) MusicImporter.takePersistable(getContext(), uri, false);
        runImport((cancelled, progress) -> MusicImporter.importUris(
                getContext(), uris, cancelled, progress));
    }

    public void handleTreeResult(Intent data) {
        Uri treeUri = data.getData();
        if (treeUri == null) return;
        MusicImporter.takePersistable(getContext(), treeUri, true);
        String saved = Prefs.getString(getContext(), PREF_TREE_URIS, "");
        if (!saved.contains(treeUri.toString())) {
            Prefs.putString(getContext(), PREF_TREE_URIS,
                    saved.isEmpty() ? treeUri.toString()
                            : saved + "\n" + treeUri.toString());
        }
        runImport((cancelled, progress) -> MusicImporter.importTree(
                getContext(), treeUri, cancelled, progress));
    }

    private void rescanLibraryAndTrees() {
        String saved = Prefs.getString(getContext(), PREF_TREE_URIS, "");
        runImport((cancelled, progress) -> {
            MusicImporter.ImportResult total =
                    MusicImporter.rescanLibrary(getContext(), cancelled,
                            progress);
            Prefs.putBool(getContext(), PREF_RG_RESCAN, true);
            int[] offset = {total.addedOrUpdated + total.failed
                    + total.skipped};
            for (String line : saved.split("\n")) {
                if (line.trim().isEmpty()) continue;
                if (cancelled.get()) {
                    total.cancelled = true;
                    break;
                }
                final int base = offset[0];
                MusicImporter.ImportResult part = MusicImporter.importTree(
                        getContext(), Uri.parse(line.trim()), cancelled,
                        (done, all) -> progress.onProgress(base + done, 0));
                total.addedOrUpdated += part.addedOrUpdated;
                total.skipped += part.skipped;
                total.failed += part.failed;
                if (part.cancelled) total.cancelled = true;
            }
            return total;
        }, "重新扫描", "已补扫 ");
    }

    private interface ImportTask {
        MusicImporter.ImportResult run(AtomicBoolean cancelled,
                                       MusicImporter.Progress progress);
    }

    private void runImport(ImportTask task) {
        runImport(task, "导入音乐", "导入 ");
    }

    private void runImport(ImportTask task, String title, String doneVerb) {
        if (importDialog != null && importDialog.isShowing()) {
            Widgets.toast(getContext(), "导入中…");
            return;
        }
        importCancelled = new AtomicBoolean(false);
        importShownDone = -1;
        importStatus = Widgets.text(getContext(), "准备中…",
                Design.TEXT_BODY, Design.textSecondary, false);
        final AtomicBoolean cancelled = importCancelled;
        importDialog = new GlassDialog.Builder(getContext())
                .title(title)
                .content(importStatus)
                .cancelable(false)
                .negative("取消导入", () -> cancelled.set(true))
                .show();
        App.io().execute(() -> {
            MusicImporter.ImportResult result = task.run(cancelled, (done, total) -> {
                if (done == importShownDone) return;
                importShownDone = done;
                App.onMain(() -> {
                    if (importStatus != null) {
                        importStatus.setText(total > 0
                                ? done + " / " + total
                                : "已处理 " + done + " 首");
                    }
                });
            });
            App.onMain(() -> {
                if (importDialog != null) importDialog.dismiss();
                importDialog = null;
                importStatus = null;
                String message = (result.cancelled ? "已取消，" + doneVerb : doneVerb)
                        + result.addedOrUpdated + " 首";
                if (result.failed > 0) message += "，失败 " + result.failed;
                Widgets.toast(getContext(), message);
                reload();
            });
        });
    }

    private void startExport(String name, List<MusicTrack> tracks) {
        if (tracks == null || tracks.isEmpty()) {
            Widgets.toast(getContext(), "歌单是空的");
            return;
        }
        pendingExportName = name == null || name.trim().isEmpty() ? "歌单" : name.trim();
        pendingExportTracks = new ArrayList<>(tracks);
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("audio/x-mpegurl");
        intent.putExtra(Intent.EXTRA_TITLE, pendingExportName + ".m3u8");
        ((Activity) getContext()).startActivityForResult(intent,
                MainActivity.REQ_MUSIC_EXPORT);
    }

    public void handleExportResult(Intent data) {
        Uri uri = data == null ? null : data.getData();
        List<MusicTrack> tracks = pendingExportTracks;
        String name = pendingExportName;
        pendingExportTracks = null;
        if (uri == null || tracks == null) return;
        App.io().execute(() -> {
            M3uPlaylist.RenderResult rendered = M3uPlaylist.render(name, tracks, null);
            String error = null;
            java.io.OutputStream out = null;
            try {
                out = getContext().getContentResolver().openOutputStream(uri, "wt");
                if (out == null) throw new java.io.IOException("无法写入");
                out.write(rendered.text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.flush();
            } catch (Exception e) {
                error = "导出失败";
            } finally {
                if (out != null) {
                    try {
                        out.close();
                    } catch (Exception ignored) {
                    }
                }
            }
            final String failure = error;
            App.onMain(() -> {
                if (failure != null) {
                    Widgets.toast(getContext(), failure);
                } else {
                    String message = "已导出 " + rendered.exported + " 首";
                    if (rendered.skipped > 0) {
                        message += "，跳过 " + rendered.skipped + " 首";
                    }
                    Widgets.toast(getContext(), message);
                }
            });
        });
    }

    public void handlePlaylistImportResult(Intent data) {
        Uri uri = data == null ? null : data.getData();
        if (uri == null) return;
        String fileName = MusicImporter.displayName(getContext(), uri);
        App.io().execute(() -> {
            String text = readPlaylistText(uri);
            if (text == null) {
                App.onMain(() -> Widgets.toast(getContext(), "歌单读取失败"));
                return;
            }
            List<M3uPlaylist.Entry> entries = M3uPlaylist.parse(text);
            M3uPlaylist.MatchResult matched =
                    M3uPlaylist.match(entries, dao.listTracks());
            String name = M3uPlaylist.playlistName(text);
            if (name.isEmpty()) {
                name = fileName.replaceAll("(?i)\\.m3u8?$", "").trim();
            }
            if (name.isEmpty()) name = "导入歌单";
            final String playlistName = name;
            App.onMain(() -> showPlaylistImportSummary(playlistName, entries, matched));
        });
    }

    private String readPlaylistText(Uri uri) {
        java.io.InputStream in = null;
        try {
            in = getContext().getContentResolver().openInputStream(uri);
            if (in == null) return null;
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
                if (out.size() > 5 * 1024 * 1024) return null;
            }
            byte[] bytes = out.toByteArray();
            String utf8 = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
            if (utf8.indexOf('\uFFFD') >= 0) {
                try {
                    return new String(bytes, "GB18030");
                } catch (Exception ignored) {
                }
            }
            return utf8;
        } catch (Exception e) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void showPlaylistImportSummary(String name,
                                           List<M3uPlaylist.Entry> entries,
                                           M3uPlaylist.MatchResult matched) {
        if (entries.isEmpty()) {
            GlassDialog.info(getContext(), "导入歌单", "没有可导入的曲目");
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("匹配 ").append(matched.matchedIds.size()).append(" 首");
        if (matched.duplicates > 0) {
            sb.append("，重复 ").append(matched.duplicates).append(" 首");
        }
        if (!matched.unmatched.isEmpty()) {
            sb.append("\n未匹配 ").append(matched.unmatched.size()).append(" 首：");
            int shown = Math.min(10, matched.unmatched.size());
            for (int i = 0; i < shown; i++) {
                sb.append("\n").append(matched.unmatched.get(i).label());
            }
            if (matched.unmatched.size() > shown) sb.append("\n…");
        }
        if (matched.matchedIds.isEmpty()) {
            GlassDialog.info(getContext(), "导入歌单", sb.toString());
            return;
        }
        new GlassDialog.Builder(getContext())
                .title("导入「" + name + "」")
                .message(sb.toString())
                .positive("导入为新歌单", () -> App.io().execute(() -> {
                    long id = dao.createPlaylistWithTracks(name, matched.matchedIds);
                    App.onMain(() -> {
                        Widgets.toast(getContext(),
                                id > 0 ? "已导入歌单" : "导入失败");
                        tabIndex = 3;
                        openPlaylistId = null;
                        showLiked = false;
                        showRecent = false;
                        showMost = false;
                        reload();
                    });
                }))
                .negative("取消", null)
                .show();
    }
}
