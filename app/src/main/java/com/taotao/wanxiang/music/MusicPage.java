package com.taotao.wanxiang.music;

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
import com.taotao.wanxiang.ui.PageView;
import com.taotao.wanxiang.ui.Widgets;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;
import com.taotao.wanxiang.util.Prefs;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class MusicPage extends PageView implements MusicPlayer.Listener {

    private static final String PREF_TREE_URIS = "music_tree_uris";
    private static final String[] TABS = {"歌曲", "专辑", "歌手", "歌单"};

    private final MusicDao dao;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AtomicInteger searchGeneration = new AtomicInteger(0);
    private final ExecutorService onlineExecutor = Executors.newFixedThreadPool(3);

    private LinearLayout header;
    private LinearLayout listRoot;
    private EditText searchInput;
    private TextView localChip;
    private TextView onlineChip;
    private final TextView[] tabChips = new TextView[TABS.length];

    private List<MusicTrack> allTracks = new ArrayList<>();
    private List<MusicTrack> likedTracks = new ArrayList<>();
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
    private boolean showLiked;
    private Runnable pendingSearch;
    private String lastStateSignature = "";

    public MusicPage(Context context) {
        super(context);
        dao = new MusicDao(context);
        buildUi(context);
    }

    private void buildUi(Context ctx) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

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
        ImageView sortButton = MusicUi.iconButton(ctx, Icons.LIST, "排序", 48);
        sortButton.setOnClickListener(v -> showSortMenu());
        titleRow.addView(sortButton);
        ImageView plusButton = MusicUi.iconButton(ctx, Icons.PLUS, "添加音乐", 48);
        plusButton.setOnClickListener(v -> showAddMenu());
        titleRow.addView(plusButton);
        header.addView(titleRow);

        LinearLayout searchRow = new LinearLayout(ctx);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams searchRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        searchRowLp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
        header.addView(searchRow, searchRowLp);
        searchInput = new EditText(ctx);
        searchInput.setHint("搜索歌曲、歌手、专辑");
        searchInput.setSingleLine(true);
        searchInput.setTextSize(Design.TEXT_BODY);
        searchInput.setTextColor(Design.textPrimary);
        searchInput.setHintTextColor(Design.textTertiary);
        searchInput.setBackground(Widgets.chipBg(ctx, false));
        searchInput.setPadding(Dimen.dp(ctx, Design.SPACE_ITEM), Dimen.dp(ctx, 10),
                Dimen.dp(ctx, Design.SPACE_ITEM), Dimen.dp(ctx, 10));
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
        chipLp2.leftMargin = Dimen.dp(ctx, Design.SPACE_XS);
        searchRow.addView(onlineChip, chipLp2);

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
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
        tabLp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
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
                    bottomSpacePx);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        MusicPlayer.addListener(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        MusicPlayer.removeListener(this);
        super.onDetachedFromWindow();
    }

    @Override
    public void onShown() {
        reload();
    }

    @Override
    public void onStateChanged() {
        if (!isShown()) return;
        MusicPlayer.State state = MusicPlayer.state();
        String signature = (state.current == null ? "" : state.current.sourceKey)
                + "|" + state.playing + "|" + state.queueIndex;
        if (signature.equals(lastStateSignature)) return;
        lastStateSignature = signature;
        render();
    }

    public boolean isSearchOpen() {
        return searchInput != null && searchInput.hasFocus()
                && searchInput.getText().length() > 0;
    }

    public void closeSearch() {
        if (searchInput != null) {
            searchInput.setText("");
            searchInput.clearFocus();
        }
    }

    private void setOnlineMode(boolean online) {
        onlineMode = online;
        Widgets.styleFilterChip(localChip, !online);
        Widgets.styleFilterChip(onlineChip, online);
        render();
    }

    private void reload() {
        App.io().execute(() -> {
            List<MusicTrack> tracks = dao.listTracks();
            List<MusicTrack> liked = dao.listLiked();
            List<MusicDao.Playlist> lists = dao.listPlaylists();
            List<MusicSource> srcs = dao.listSources();
            App.onMain(() -> {
                allTracks = tracks;
                likedTracks = liked;
                playlists = lists;
                sources = srcs;
                render();
            });
        });
    }

    private String query() {
        return searchInput == null ? "" : searchInput.getText().toString().trim();
    }

    private void render() {
        if (listRoot == null) return;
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
            addBackRow("我喜欢的音乐");
            addTrackList(likedTracks);
            return;
        }
        if (openPlaylistId != null) {
            String name = "歌单";
            for (MusicDao.Playlist p : playlists) {
                if (p.id == openPlaylistId) name = p.name;
            }
            addBackRow(name);
            final String playlistName = name;
            App.io().execute(() -> {
                List<MusicTrack> tracks = dao.playlistTracks(openPlaylistId);
                App.onMain(() -> {
                    if (openPlaylistId != null && !onlineMode) {
                        listRoot.removeAllViews();
                        addBackRow(playlistName);
                        addTrackList(tracks);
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
            render();
        });
        row.addView(back);
        TextView label = Widgets.text(getContext(), title, Design.TEXT_HEADING,
                Design.textPrimary, true);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(label, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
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

    private void renderSongs() {
        if (query().isEmpty()) {
            LinearLayout likedRow = new LinearLayout(getContext());
            likedRow.setOrientation(LinearLayout.HORIZONTAL);
            likedRow.setGravity(Gravity.CENTER_VERTICAL);
            likedRow.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE),
                    Dimen.dp(getContext(), 10), Dimen.dp(getContext(), Design.SPACE_PAGE),
                    Dimen.dp(getContext(), 10));
            likedRow.setBackground(Widgets.pressBg(getContext(),
                    android.graphics.Color.TRANSPARENT, 0));
            ImageView heart = new ImageView(getContext());
            heart.setImageDrawable(Icons.of(getContext(), Icons.HEART, Design.accent, 24));
            int size = Dimen.dp(getContext(), 48);
            likedRow.addView(heart, new LinearLayout.LayoutParams(size, size));
            TextView label = Widgets.text(getContext(), "我喜欢的音乐",
                    Design.TEXT_BODY, Design.textPrimary, true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = Dimen.dp(getContext(), Design.SPACE_ITEM);
            likedRow.addView(label, lp);
            likedRow.setOnClickListener(v -> {
                showLiked = true;
                render();
            });
            listRoot.addView(likedRow);
        }
        List<MusicTrack> tracks = filteredTracks();
        if (tracks.isEmpty()) {
            listRoot.addView(Widgets.emptyState(getContext(), Icons.TAB_MUSIC,
                    query().isEmpty() ? "还没有音乐" : "没有找到", ""));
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
        MusicPlayer.State state = MusicPlayer.state();
        for (int i = 0; i < tracks.size(); i++) {
            final int index = i;
            final MusicTrack track = tracks.get(i);
            boolean current = state.current != null && state.current.id == track.id
                    && track.id > 0;
            LinearLayout row = MusicUi.trackRow(getContext(), track, current,
                    state.playing, v -> showTrackMenu(track, tracks));
            row.setOnClickListener(v -> playFromList(tracks, index));
            listRoot.addView(row);
        }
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
        Map<String, List<MusicTrack>> groups = new LinkedHashMap<>();
        for (MusicTrack t : filteredTracks()) {
            String key = byAlbum
                    ? (t.album == null || t.album.trim().isEmpty() ? "未知专辑" : t.album.trim())
                    : t.displayArtist();
            List<MusicTrack> list = groups.get(key);
            if (list == null) {
                list = new ArrayList<>();
                groups.put(key, list);
            }
            list.add(t);
        }
        if (groups.isEmpty()) {
            listRoot.addView(Widgets.emptyState(getContext(), Icons.TAB_MUSIC,
                    "还没有音乐", ""));
            return;
        }
        for (Map.Entry<String, List<MusicTrack>> entry : groups.entrySet()) {
            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE),
                    Dimen.dp(getContext(), 8), Dimen.dp(getContext(), Design.SPACE_PAGE),
                    Dimen.dp(getContext(), 8));
            row.setBackground(Widgets.pressBg(getContext(),
                    android.graphics.Color.TRANSPARENT, 0));
            MusicUi.CoverView cover = new MusicUi.CoverView(getContext());
            int size = Dimen.dp(getContext(), 48);
            row.addView(cover, new LinearLayout.LayoutParams(size, size));
            if (!entry.getValue().isEmpty()) cover.setTrack(entry.getValue().get(0));
            TextView label = Widgets.text(getContext(), entry.getKey(),
                    Design.TEXT_BODY, Design.textPrimary, false);
            label.setSingleLine(true);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = Dimen.dp(getContext(), Design.SPACE_ITEM);
            row.addView(label, lp);
            ImageView chevron = new ImageView(getContext());
            chevron.setImageDrawable(Icons.of(getContext(), Icons.CHEVRON_RIGHT,
                    Design.textTertiary, 20));
            int chevronSize = Dimen.dp(getContext(), 32);
            row.addView(chevron, new LinearLayout.LayoutParams(chevronSize, chevronSize));
            row.setOnClickListener(v -> {
                groupTitle = entry.getKey();
                groupTracks = new ArrayList<>(entry.getValue());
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
        ImageView plus = new ImageView(getContext());
        plus.setImageDrawable(Icons.of(getContext(), Icons.PLUS, Design.accent, 24));
        int size = Dimen.dp(getContext(), 48);
        createRow.addView(plus, new LinearLayout.LayoutParams(size, size));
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
            ImageView icon = new ImageView(getContext());
            icon.setImageDrawable(Icons.of(getContext(), Icons.LIST,
                    Design.textSecondary, 24));
            row.addView(icon, new LinearLayout.LayoutParams(size, size));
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

    private void showPlaylistMenu(MusicDao.Playlist playlist) {
        GlassDialog.menu(getContext(), playlist.name,
                new String[]{"播放", "重命名", "删除歌单"}, which -> {
                    if (which == 0) {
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
                    } else if (which == 1) {
                        promptPlaylistName(playlist);
                    } else {
                        GlassDialog.confirmDanger(getContext(), "删除歌单",
                                "删除「" + playlist.name + "」？歌曲仍保留在曲库。",
                                "删除", () -> App.io().execute(() -> {
                                    dao.deletePlaylist(playlist.id);
                                    App.onMain(this::reload);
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
                    "还没有启用的音乐源", ""));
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
                    "没有找到", ""));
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

    private void runOnlineSearch() {
        String q = query();
        if (q.isEmpty()) {
            onlineResults = new ArrayList<>();
            render();
            return;
        }
        final int generation = searchGeneration.incrementAndGet();
        onlineLoading = true;
        render();
        List<MusicSource> enabled = new ArrayList<>();
        for (MusicSource s : sources) {
            if (s.enabled) enabled.add(s);
        }
        final List<MusicTrack> collected = Collections.synchronizedList(new ArrayList<>());
        final AtomicInteger remaining = new AtomicInteger(enabled.size());
        if (enabled.isEmpty()) {
            onlineLoading = false;
            render();
            return;
        }
        for (MusicSource source : enabled) {
            onlineExecutor.execute(() -> {
                try {
                    MusicSourceParser.SearchResult result =
                            MusicProvider.search(source, q, 1);
                    collected.addAll(result.tracks);
                } catch (Exception ignored) {
                }
                if (remaining.decrementAndGet() == 0) {
                    App.onMain(() -> {
                        if (generation != searchGeneration.get() || !onlineMode) return;
                        onlineLoading = false;
                        onlineResults = new ArrayList<>(collected);
                        render();
                    });
                } else {
                    App.onMain(() -> {
                        if (generation != searchGeneration.get() || !onlineMode) return;
                        onlineResults = new ArrayList<>(collected);
                        if (!onlineResults.isEmpty()) {
                            onlineLoading = false;
                            render();
                        }
                    });
                }
            });
        }
        handler.postDelayed(() -> {
            if (generation == searchGeneration.get() && onlineLoading) {
                searchGeneration.incrementAndGet();
                onlineLoading = false;
                render();
            }
        }, 10000);
    }

    private void showTrackMenu(MusicTrack track, List<MusicTrack> contextList) {
        boolean liked = track.likedAt > 0;
        String[] items = {"下一首播放", "加入队尾", liked ? "取消喜欢" : "喜欢",
                "加入歌单", "文件信息", "移出曲库"};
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
                case 4: {
                    String info = track.displayTitle() + "\n" + track.displayArtist()
                            + (track.album == null || track.album.isEmpty()
                                    ? "" : "\n" + track.album)
                            + (track.durationMs > 0
                                    ? "\n" + MusicLogic.formatTime(track.durationMs) : "")
                            + (track.isOnline()
                                    ? "\n" + sourceName(track.sourceId) : "\n本地文件");
                    GlassDialog.info(getContext(), "文件信息", info);
                    break;
                }
                case 5:
                    GlassDialog.confirmDanger(getContext(), "移出曲库",
                            "移出「" + track.displayTitle()
                                    + "」？只移除应用索引，不删除原文件。",
                            "移出", () -> ensureId(track, id -> App.io().execute(() -> {
                                dao.removeTrack(id);
                                App.onMain(this::reload);
                            })));
                    break;
                default:
                    break;
            }
        });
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
                new String[]{"选择音频文件", "添加目录", "导入音乐源", "重新扫描"},
                which -> {
                    Activity activity = (Activity) getContext();
                    if (which == 0) {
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
                    } else if (which == 2) {
                        getContext().startActivity(
                                new Intent(getContext(), MusicSourcesActivity.class));
                    } else {
                        rescanTrees();
                    }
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
        runImport(() -> MusicImporter.importUris(getContext(), uris,
                new AtomicBoolean(false), null));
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
        runImport(() -> MusicImporter.importTree(getContext(), treeUri,
                new AtomicBoolean(false), null));
    }

    private void rescanTrees() {
        String saved = Prefs.getString(getContext(), PREF_TREE_URIS, "");
        if (saved.isEmpty()) {
            Widgets.toast(getContext(), "还没有添加过目录");
            return;
        }
        runImport(() -> {
            MusicImporter.ImportResult total = new MusicImporter.ImportResult();
            for (String line : saved.split("\n")) {
                if (line.trim().isEmpty()) continue;
                MusicImporter.ImportResult part = MusicImporter.importTree(
                        getContext(), Uri.parse(line.trim()),
                        new AtomicBoolean(false), null);
                total.addedOrUpdated += part.addedOrUpdated;
                total.skipped += part.skipped;
                total.failed += part.failed;
            }
            return total;
        });
    }

    private interface ImportTask {
        MusicImporter.ImportResult run();
    }

    private void runImport(ImportTask task) {
        Widgets.toast(getContext(), "导入中…");
        App.io().execute(() -> {
            MusicImporter.ImportResult result = task.run();
            App.onMain(() -> {
                String message = "导入 " + result.addedOrUpdated + " 首";
                if (result.failed > 0) message += "，失败 " + result.failed;
                Widgets.toast(getContext(), message);
                reload();
            });
        });
    }
}
