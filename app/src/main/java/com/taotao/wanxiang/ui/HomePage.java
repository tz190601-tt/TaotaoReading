package com.taotao.wanxiang.ui;

import android.content.Context;
import android.content.Intent;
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
import com.taotao.wanxiang.data.Book;
import com.taotao.wanxiang.data.PlaybackTime;
import com.taotao.wanxiang.data.ReadingStats;
import com.taotao.wanxiang.data.ReadingStatsDao;
import com.taotao.wanxiang.data.ResumeState;
import com.taotao.wanxiang.music.MusicLogic;
import com.taotao.wanxiang.video.VideoPlayerActivity;
import com.taotao.wanxiang.data.BookDao;
import com.taotao.wanxiang.data.VideoDao;
import com.taotao.wanxiang.music.MusicDao;
import com.taotao.wanxiang.music.MusicPlayer;
import com.taotao.wanxiang.music.MusicTrack;
import com.taotao.wanxiang.music.MusicUi;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;
import com.taotao.wanxiang.util.Prefs;
import com.taotao.wanxiang.util.UiCopy;
import com.taotao.wanxiang.video.VideoDetailActivity;
import com.taotao.wanxiang.video.VideoPosterView;
import com.taotao.wanxiang.video.VideoSourcesActivity;
import com.taotao.wanxiang.video.WatchEntry;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

public class HomePage extends PageView {

    private static final String PREF_ORDER = "home_section_order";
    private static final String PREF_HIDDEN = "home_section_hidden";
    private static final String PREF_HIDDEN_ITEMS = "home_hidden_items";
    private static final String PREF_SEARCH_HISTORY = "home_search_history";
    private static final String[] FILTERS = {"全部", "书漫", "影视", "音乐"};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AtomicInteger loadGeneration = new AtomicInteger(0);
    private LinearLayout header;
    private LinearLayout listRoot;
    private ScrollView contentScroll;
    private EditText searchInput;
    private final TextView[] filterChips = new TextView[FILTERS.length];
    private int typeFilter = -1;
    private List<HomeLogic.Item> continueItems = new ArrayList<>();
    private List<HomeLogic.Item> favoriteItems = new ArrayList<>();
    private List<HomeLogic.Item> recentItems = new ArrayList<>();
    private final long[] today = new long[3];
    private List<HomeLogic.Item> reading = new ArrayList<>();
    private List<HomeLogic.Item> shows = new ArrayList<>();
    private GlobalSearch online;
    private int localLimit = 12;
    private volatile int filterGeneration;
    private List<HomeLogic.Item> musicPool;
    private LinearLayout onlineArea;
    private TextView onlineAction;
    private final Runnable refreshOnline = this::renderOnline;
    private List<HomeLogic.Item> cachedHits;
    private List<HomeLogic.Item> searchPool = new ArrayList<>();
    private boolean hasAnyContent;
    private Runnable pendingSearch;
    private android.widget.HorizontalScrollView historyScroll;
    private LinearLayout historyRow;

    public HomePage(Context context) {
        super(context);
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
        ImageView brand = new ImageView(ctx);
        brand.setImageDrawable(ctx.getApplicationInfo().loadIcon(ctx.getPackageManager()));
        int mark = Dimen.dp(ctx, 30);
        LinearLayout.LayoutParams brandLp = new LinearLayout.LayoutParams(mark, mark);
        brandLp.rightMargin = Dimen.dp(ctx, 9);
        titleRow.addView(brand, brandLp);
        titleRow.addView(Widgets.pageTitle(ctx, "万象"), new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        ImageView editButton = Widgets.headerAction(ctx, Icons.EDIT, "编辑首页");
        editButton.setOnClickListener(v -> showEditMenu());
        titleRow.addView(editButton);
        header.addView(titleRow);

        searchInput = Widgets.searchInput(ctx, "搜索书、影视、音乐");
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        searchLp.topMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
        header.addView(searchInput, searchLp);
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                resetSearch();
                if (pendingSearch != null) handler.removeCallbacks(pendingSearch);
                pendingSearch = HomePage.this::render;
                handler.postDelayed(pendingSearch, 250);
            }
        });

        LinearLayout filterRow = new LinearLayout(ctx);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < FILTERS.length; i++) {
            final int index = i;
            filterChips[i] = Widgets.chip(ctx, FILTERS[i], i == 0);
            filterChips[i].setOnClickListener(v -> {
                resetSearch();
                typeFilter = index == 0 ? -1 : index - 1;
                render();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = Dimen.dp(ctx, Design.SPACE_SM);
            filterRow.addView(filterChips[i], lp);
        }
        LinearLayout.LayoutParams filterLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        filterLp.topMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
        header.addView(filterRow, filterLp);
        historyScroll = new android.widget.HorizontalScrollView(ctx);
        historyScroll.setHorizontalScrollBarEnabled(false);
        historyRow = new LinearLayout(ctx);
        historyRow.setOrientation(LinearLayout.HORIZONTAL);
        historyScroll.addView(historyRow);
        LinearLayout.LayoutParams historyLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        historyLp.topMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
        header.addView(historyScroll, historyLp);
        searchInput.setImeOptions(
                android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            recordSearchHistory();
            render();
            return true;
        });
        searchInput.setOnFocusChangeListener((v, hasFocus) -> renderHistory());
        root.addView(header);

        ScrollView scroll = new ScrollView(ctx);
        contentScroll = scroll;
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
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) contentScroll.getLayoutParams();
            if (lp.bottomMargin != bottomSpacePx) {
                lp.bottomMargin = bottomSpacePx;
                contentScroll.setLayoutParams(lp);
            }
            listRoot.setPadding(0, Dimen.dp(getContext(), Design.SPACE_SM), 0,
                    Dimen.dp(getContext(), Design.BOTTOM_CLEARANCE));
        }
    }

    @Override
    public void onShown() {
        reload();
    }

    public boolean isSearchOpen() {
        return searchInput != null && (searchInput.hasFocus()
                || searchInput.getText().length() > 0 || typeFilter >= 0);
    }

    public void closeSearch() {
        typeFilter = -1;
        if (searchInput != null) {
            searchInput.setText("");
            searchInput.clearFocus();
        }
        render();
    }

    @Override
    public boolean handleBack() {
        if (!isSearchOpen()) return false;
        closeSearch();
        return true;
    }

    private String query() {
        return searchInput == null ? "" : searchInput.getText().toString().trim();
    }

    private void reload() {
        final int generation = loadGeneration.incrementAndGet();
        filterGeneration++;
        musicPool = null;
        final Context ctx = getContext().getApplicationContext();
        App.io().execute(() -> {
            if (generation != loadGeneration.get()) return;
            long[] times = {0, PlaybackTime.today(ctx, "video"), PlaybackTime.today(ctx, "music")};
            List<HomeLogic.Item> continueRaw = new ArrayList<>();
            List<HomeLogic.Item> favorites = new ArrayList<>();
            List<HomeLogic.Item> pool = new ArrayList<>();
            boolean any = false;
            try {
                times[0] = new ReadingStatsDao(ctx).todaySeconds();
            } catch (Exception ignored) {
            }
            try {
                for (Book book : new BookDao(ctx).listAll()) {
                    any = true;
                    HomeLogic.Item item = bookItem(book);
                    pool.add(item);
                    if (book.lastReadTime > 0) continueRaw.add(item);
                }
            } catch (Exception ignored) {
            }
            if (generation != loadGeneration.get()) return;
            try {
                VideoDao videoDao = new VideoDao(ctx);
                for (WatchEntry entry : videoDao.listHistory(30)) {
                    any = true;
                    HomeLogic.Item item = videoItem(entry);
                    continueRaw.add(item);
                    pool.add(item);
                }
                for (WatchEntry entry : videoDao.listFavorites()) {
                    any = true;
                    HomeLogic.Item item = videoItem(entry);
                    favorites.add(item);
                    pool.add(item);
                }
            } catch (Exception ignored) {
            }
            if (generation != loadGeneration.get()) return;
            List<HomeLogic.Item> recentRaw = new ArrayList<>();
            try {
                MusicDao musicDao = new MusicDao(ctx);
                List<MusicTrack> recent = musicDao.listRecentPlayed(10);
                if (!recent.isEmpty()) {
                    any = true;
                    HomeLogic.Item now = musicItem(recent.get(0));
                    now.time = recent.get(0).lastPlayedAt;
                    continueRaw.add(now);
                    long position = musicDao.resumePosition(now.trackId);
                    if (position > 0) {
                        now.progressLabel = "听至 " + MusicLogic.formatTime(position);
                        if (!recent.get(0).isOnline() && recent.get(0).durationMs > 0) {
                            now.progress = (int) Math.min(100, position * 100 / recent.get(0).durationMs);
                        }
                    }
                    for (MusicTrack track : recent) {
                        recentRaw.add(musicItem(track));
                    }
                }
                if (!any) any = musicDao.hasTracks();
                for (MusicTrack track : musicDao.homeFavorites()) favorites.add(musicItem(track));
                for (MusicDao.Playlist playlist : musicDao.listPlaylists()) {
                    any = true;
                    pool.add(playlistItem(playlist));
                }
            } catch (Exception ignored) {
            }
            if (generation != loadGeneration.get()) return;
            java.util.Map<String, Long> hiddenItems = HomeLogic.parseHiddenItems(
                    Prefs.getString(ctx, PREF_HIDDEN_ITEMS, ""));
            final List<HomeLogic.Item> continueFinal =
                    HomeLogic.continueVisible(continueRaw, hiddenItems, 8);
            List<HomeLogic.Item> books = new ArrayList<>();
            List<HomeLogic.Item> videos = new ArrayList<>();
            for (HomeLogic.Item item : HomeLogic.sortByTimeDesc(continueRaw)) {
                if (item.type == HomeLogic.TYPE_BOOK && books.size() < 9) books.add(item);
                if (item.type == HomeLogic.TYPE_VIDEO && videos.size() < 9 && !item.finished) videos.add(item);
            }
            List<HomeLogic.Item> favoritesSorted =
                    HomeLogic.sortByTimeDesc(favorites);
            final List<HomeLogic.Item> favoritesFinal = favoritesSorted.size() > 50
                    ? new ArrayList<>(favoritesSorted.subList(0, 50))
                    : favoritesSorted;
            final List<HomeLogic.Item> poolFinal =
                    HomeLogic.dedupeContinue(pool, 0);
            final boolean anyFinal = any;
            App.onMain(() -> {
                if (generation != loadGeneration.get()) return;
                System.arraycopy(times, 0, today, 0, 3);
                reading = books;
                shows = videos;
                continueItems = continueFinal;
                recentItems = recentRaw;
                favoriteItems = favoritesFinal;
                searchPool = poolFinal;
                cachedHits = null;
                hasAnyContent = anyFinal;
                if (isShown()) render();
            });
        });
    }

    private HomeLogic.Item bookItem(Book book) {
        HomeLogic.Item item = new HomeLogic.Item();
        item.type = HomeLogic.TYPE_BOOK;
        item.key = "book:" + book.id;
        item.title = book.name == null ? "" : book.name;
        item.subtitle = book.author == null ? "" : book.author;
        if (book.lastChapterTitle != null && !book.lastChapterTitle.isEmpty()) {
            item.subtitle = item.subtitle.isEmpty()
                    ? book.lastChapterTitle
                    : item.subtitle + " · " + book.lastChapterTitle;
        }
        item.coverUrl = book.coverUrl == null ? "" : book.coverUrl;
        item.time = Math.max(book.lastReadTime, book.addTime);
        item.bookId = book.id;
        if (book.lastReadTime > 0) {
            item.time = book.lastReadTime;
            item.progress = ResumeState.progress(getContext(), book);
            item.finished = item.progress == 100;
            item.progressLabel = item.finished ? "已读完" : "第 " + (book.lastChapterIndex + 1)
                    + " 章" + (item.progress >= 0 ? " · " + item.progress + "%" : "");
        }
        return item;
    }

    private HomeLogic.Item videoItem(WatchEntry entry) {
        HomeLogic.Item item = new HomeLogic.Item();
        item.type = HomeLogic.TYPE_VIDEO;
        item.key = "video:" + entry.siteKey + ":" + entry.vodId;
        item.title = entry.name == null ? "" : entry.name;
        item.subtitle = entry.episodeName == null ? "" : entry.episodeName;
        item.coverUrl = entry.pic == null ? "" : entry.pic;
        item.time = entry.updateTime;
        item.siteKey = entry.siteKey;
        item.vodId = entry.vodId;
        if (HomeLogic.isVideoFinished(entry.positionMs, entry.durationMs)) {
            String next = ResumeState.next(getContext(), entry);
            item.finished = next != null && next.isEmpty();
            item.progressLabel = next == null ? "查看后续" : item.finished ? "已看完" : "接着看 · " + next;
        } else if (entry.positionMs > 0) {
            item.progress = entry.durationMs > 0 ? entry.progressPercent() : -1;
            item.progressLabel = MusicLogic.formatTime(entry.positionMs)
                    + (entry.durationMs > 0 ? " / " + MusicLogic.formatTime(entry.durationMs) : "");
        }
        return item;
    }

    private HomeLogic.Item musicItem(MusicTrack track) {
        HomeLogic.Item item = new HomeLogic.Item();
        item.type = HomeLogic.TYPE_MUSIC;
        item.key = "music:" + track.sourceKey;
        item.title = track.displayTitle();
        item.subtitle = track.playbackArtist();
        item.coverUrl = track.coverUrl == null ? "" : track.coverUrl;
        item.time = Math.max(track.lastPlayedAt, track.likedAt);
        item.trackId = track.id;
        item.sourceKey = track.sourceKey == null ? "" : track.sourceKey;
        item.uri = track.uri == null ? "" : track.uri;
        item.kind = track.kind;
        return item;
    }

    private HomeLogic.Item playlistItem(MusicDao.Playlist playlist) {
        HomeLogic.Item item = new HomeLogic.Item();
        item.type = HomeLogic.TYPE_PLAYLIST;
        item.key = "playlist:" + playlist.id;
        item.title = playlist.name == null ? "" : playlist.name;
        item.subtitle = "歌单";
        item.time = playlist.updateTime;
        item.playlistId = playlist.id;
        return item;
    }

    private void loadResultCovers(MusicDao dao, List<HomeLogic.Item> results) {
        List<MusicDao.Playlist> lists = new ArrayList<>();
        for (HomeLogic.Item item : results) {
            if (item.type != HomeLogic.TYPE_PLAYLIST) continue;
            MusicDao.Playlist playlist = new MusicDao.Playlist();
            playlist.id = item.playlistId;
            lists.add(playlist);
        }
        if (lists.isEmpty()) return;
        java.util.Map<Long, List<MusicTrack>> covers = dao.playlistCovers(lists, 12);
        for (int i = 0; i < results.size(); i++) {
            HomeLogic.Item item = results.get(i);
            if (item.type != HomeLogic.TYPE_PLAYLIST) continue;
            List<MusicTrack> tracks = covers.get(item.playlistId);
            if (tracks == null || tracks.isEmpty()) continue;
            HomeLogic.Item copy = new HomeLogic.Item();
            copy.key = item.key;
            copy.type = item.type;
            copy.playlistId = item.playlistId;
            copy.time = item.time;
            copy.title = item.title;
            copy.subtitle = item.subtitle;
            copy.coverTracks = tracks;
            MusicTrack first = tracks.get(0);
            copy.coverUrl = first.coverUrl;
            copy.sourceKey = first.sourceKey;
            copy.uri = first.uri;
            copy.kind = first.kind;
            copy.trackId = first.id;
            results.set(i, copy);
        }
    }

    private void render() {
        if (listRoot == null) return;
        renderHistory();
        for (int i = 0; i < filterChips.length; i++) {
            int filter = i == 0 ? -1 : i - 1;
            Widgets.styleFilterChip(filterChips[i], filter == typeFilter);
        }
        listRoot.removeAllViews();
        String q = query();
        if (!q.isEmpty() || typeFilter >= 0) {
            renderSearch(q);
            return;
        }
        if (!hasAnyContent && today[0] + today[1] + today[2] == 0) {
            renderEmpty();
            return;
        }
        List<String> sections = HomeLogic.visibleSections(
                Prefs.getString(getContext(), PREF_ORDER, ""),
                Prefs.getString(getContext(), PREF_HIDDEN, ""));
        boolean rendered = false;
        boolean hasHero = sections.contains(HomeLogic.SECTION_CONTINUE) && !continueItems.isEmpty();
        for (String section : sections) {
            if (HomeLogic.SECTION_TODAY.equals(section)) {
                if (today[0] + today[1] + today[2] > 0) {
                    listRoot.addView(sectionHeader(section));
                    listRoot.addView(todayCard());
                    rendered = true;
                }
                continue;
            }
            List<HomeLogic.Item> items;
            if (HomeLogic.SECTION_CONTINUE.equals(section)) {
                items = continueItems;
            } else if (HomeLogic.SECTION_READING.equals(section) || HomeLogic.SECTION_SHOWS.equals(section)) {
                items = HomeLogic.SECTION_READING.equals(section) ? reading : shows;
                if (hasHero) items = HomeLogic.recentExcluding(items, continueItems.subList(0, 1), 8);
            } else if (HomeLogic.SECTION_RECENT.equals(section)) {
                items = hasHero ? HomeLogic.recentExcluding(recentItems,
                        java.util.Collections.singletonList(continueItems.get(0)), 10) : recentItems;
            } else {
                items = favoriteItems;
            }
            if (items.isEmpty()) continue;
            rendered = true;
            listRoot.addView(sectionHeader(section));
            if (HomeLogic.SECTION_CONTINUE.equals(section)) {
                listRoot.addView(heroCard(items.get(0)));
                List<HomeLogic.Item> more = new ArrayList<>();
                for (HomeLogic.Item item : items.subList(1, items.size())) {
                    if (item.type == HomeLogic.TYPE_MUSIC && sections.contains(HomeLogic.SECTION_RECENT)) continue;
                    if (item.type == HomeLogic.TYPE_BOOK && sections.contains(HomeLogic.SECTION_READING)) continue;
                    if (item.type == HomeLogic.TYPE_VIDEO && sections.contains(HomeLogic.SECTION_SHOWS)) continue;
                    more.add(item);
                }
                if (!more.isEmpty()) listRoot.addView(groupedRows(more, true));
            } else {
                listRoot.addView(shelf(items));
            }
        }
        if (!rendered) {
            if (sections.isEmpty()) {
                listRoot.addView(Widgets.emptyState(getContext(),
                        Icons.TAB_HOME, "板块已隐藏", ""));
                TextView edit = Widgets.primaryButton(getContext(), "编辑首页");
                edit.setOnClickListener(v -> showEditMenu());
                LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                editLp.gravity = Gravity.CENTER_HORIZONTAL;
                listRoot.addView(edit, editLp);
                return;
            }
            renderEmpty();
            return;
        }
        listRoot.addView(quickEntries());
    }

    private void resetSearch() {
        handler.removeCallbacks(refreshOnline);
        if (online != null) online.cancel();
        online = null;
        localLimit = 12;
        cachedHits = null;
        filterGeneration++;
    }

    public void stopOnlineSearch() {
        loadGeneration.incrementAndGet();
        filterGeneration++;
        musicPool = null;
        handler.removeCallbacks(refreshOnline);
        if (pendingSearch != null) handler.removeCallbacks(pendingSearch);
        if (online != null && online.running()) resetSearch();
    }

    private TextView heading(String title) {
        TextView label = Widgets.text(getContext(), title, 17f, Design.textPrimary, true);
        int gap = Dimen.dp(getContext(), Design.SPACE_PAGE);
        label.setPadding(gap, gap, gap, gap / 2);
        return label;
    }

    private TextView action(String title) {
        TextView button = Widgets.ghostButton(getContext(), title);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = Dimen.dp(getContext(), 10);
        button.setLayoutParams(lp);
        return button;
    }

    private void renderOnline() {
        if (online == null || onlineArea == null || !isShown()) return;
        onlineAction.setText(online.status());
        onlineArea.removeAllViews();
        String[] labels = {"在线书漫", "在线影视", "在线音乐"};
        for (int type = 0; type < labels.length; type++) {
            List<HomeLogic.Item> items = online.items(type);
            if (items.isEmpty()) continue;
            onlineArea.addView(heading(labels[type]));
            onlineArea.addView(groupedRows(items, false));
        }
    }

    private void renderSearch(String q) {
        onlineArea = null;
        if (!q.isEmpty()) {
            TextView button = action(online == null ? "搜索在线源" : online.status());
            button.setOnClickListener(v -> {
                if (online != null && online.noSources()) {
                    SourceOverview.show(v);
                    return;
                }
                if (online != null && online.running()) {
                    resetSearch();
                } else {
                    recordSearchHistory();
                    online = new GlobalSearch(getContext(), HomeLogic.cleanSearchQuery(q), typeFilter,
                            () -> {
                                handler.removeCallbacks(refreshOnline);
                                handler.postDelayed(refreshOnline, 80);
                            });
                }
                render();
            });
            onlineAction = button;
            listRoot.addView(button);
            onlineArea = new LinearLayout(getContext());
            onlineArea.setOrientation(LinearLayout.VERTICAL);
            listRoot.addView(onlineArea);
            renderOnline();
        }
        int generation = ++filterGeneration;
        List<HomeLogic.Item> pool = searchPool;
        int filter = typeFilter;
        if (cachedHits != null) {
            showLocal(cachedHits, q);
            return;
        }
        List<HomeLogic.Item> music = musicPool;
        Context app = getContext().getApplicationContext();
        App.io().execute(() -> {
            if (generation != filterGeneration) return;
            List<HomeLogic.Item> candidates = new ArrayList<>(pool);
            List<HomeLogic.Item> loaded = music == null ? new ArrayList<>() : music;
            boolean needMusic = HomeLogic.typeMatches(HomeLogic.TYPE_MUSIC, filter);
            MusicDao dao = new MusicDao(app);
            if (needMusic) {
                if (music == null) {
                    try {
                        for (MusicTrack track : dao.listTracks()) {
                            if (generation != filterGeneration) return;
                            loaded.add(musicItem(track));
                        }
                    } catch (RuntimeException ignored) {
                    }
                }
                candidates.addAll(loaded);
            }
            if (generation != filterGeneration) return;
            List<HomeLogic.Item> results = HomeLogic.filterSearch(candidates, q, filter);
            if (generation != filterGeneration) return;
            try {
                loadResultCovers(dao, results);
            } catch (RuntimeException ignored) {
            }
            App.onMain(() -> {
                if (generation != filterGeneration || !isShown()) return;
                if (needMusic) musicPool = loaded;
                cachedHits = results;
                showLocal(results, q);
            });
        });
    }

    private void showLocal(List<HomeLogic.Item> results, String q) {
        if (results.isEmpty()) {
            if (online == null) {
                listRoot.addView(Widgets.emptyState(getContext(), Icons.SEARCH,
                        q.isEmpty() ? UiCopy.noResult(q) : "本地暂无匹配", null));
                listRoot.addView(noResultEntries());
            }
            return;
        }
        if (!q.isEmpty()) listRoot.addView(heading("本地"));
        listRoot.addView(groupedRows(results.subList(0, Math.min(localLimit, results.size())), false));
        if (results.size() > localLimit) {
            TextView more = action("显示更多");
            more.setOnClickListener(v -> {
                localLimit += 12;
                render();
            });
            listRoot.addView(more);
        }
    }

    private void resume(HomeLogic.Item item) {
        if (item.type == HomeLogic.TYPE_VIDEO) {
            Intent intent = new Intent(getContext(), VideoPlayerActivity.class)
                    .putExtra(VideoPlayerActivity.EXTRA_SITE_KEY, item.siteKey)
                    .putExtra(VideoPlayerActivity.EXTRA_VOD_ID, item.vodId)
                    .putExtra(VideoPlayerActivity.EXTRA_CONTINUE, true);
            getContext().startActivity(intent);
        } else {
            openItem(item);
        }
    }

    private View todayCard() {
        Context ctx = getContext();
        LinearLayout card = Widgets.groupCard(ctx);
        card.setOrientation(LinearLayout.HORIZONTAL);
        int gap = Dimen.dp(ctx, Design.SPACE_PAGE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.leftMargin = lp.rightMargin = gap;
        card.setLayoutParams(lp);
        String[] labels = {"阅读", "观影", "听歌"};
        for (int i = 0; i < today.length; i++) {
            LinearLayout col = new LinearLayout(ctx);
            col.setGravity(Gravity.CENTER);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(0, gap, 0, gap);
            TextView name = Widgets.text(ctx, labels[i], Design.TEXT_SUB, Design.textSecondary, false);
            name.setGravity(Gravity.CENTER);
            col.addView(name);
            TextView value = Widgets.text(ctx, ReadingStats.formatDuration(today[i]),
                    Design.TEXT_BODY, Design.textPrimary, true);
            value.setGravity(Gravity.CENTER);
            col.addView(value);
            card.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        }
        return card;
    }

    private View shelf(List<HomeLogic.Item> items) {
        Context ctx = getContext();
        android.widget.HorizontalScrollView scroll = new android.widget.HorizontalScrollView(ctx);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = new LinearLayout(ctx);
        int gap = Dimen.dp(ctx, Design.SPACE_PAGE);
        strip.setPadding(gap, 0, gap, 0);
        scroll.addView(strip);
        for (HomeLogic.Item item : items) {
            LinearLayout tile = new LinearLayout(ctx);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(Design.accentSoft), null,
                    new android.graphics.drawable.ColorDrawable(android.graphics.Color.WHITE)));
            boolean square = item.type == HomeLogic.TYPE_PLAYLIST || item.type == HomeLogic.TYPE_MUSIC;
            int h = Dimen.dp(ctx, 126);
            int w = square ? h : item.type == HomeLogic.TYPE_BOOK ? h * 3 / 4 : h * 2 / 3;
            tile.addView(coverFor(item, null), new LinearLayout.LayoutParams(w, h));
            TextView title = Widgets.text(ctx, item.title, Design.TEXT_BODY, Design.textPrimary, true);
            title.setSingleLine(true);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            title.setPadding(0, Dimen.dp(ctx, 6), 0, 0);
            tile.addView(title);
            String caption = item.progressLabel.isEmpty() ? item.subtitle : item.progressLabel;
            if (item.type == HomeLogic.TYPE_VIDEO) {
                if (caption.startsWith("接着看 · ")) caption = caption.substring("接着看 · ".length()) + " · 待看";
                else if (!item.subtitle.isEmpty() && !item.progressLabel.isEmpty() && item.progress >= 0) {
                    caption = item.subtitle + " · " + item.progress + "%";
                }
            }
            TextView sub = Widgets.text(ctx, caption, Design.TEXT_SUB, Design.textSecondary, false);
            sub.setSingleLine(true);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tile.addView(sub);
            tile.setOnClickListener(v -> {
                if (item.type == HomeLogic.TYPE_VIDEO && !item.progressLabel.isEmpty()) resume(item);
                else openItem(item);
            });
            if (item.type == HomeLogic.TYPE_VIDEO) {
                tile.setOnLongClickListener(v -> {
                    openItem(item);
                    return true;
                });
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, -2);
            if (strip.getChildCount() > 0) lp.leftMargin = Dimen.dp(ctx, 14);
            strip.addView(tile, lp);
        }
        return scroll;
    }

    private LinearLayout groupedRows(List<HomeLogic.Item> items, boolean inContinue) {
        LinearLayout card = Widgets.groupCard(getContext());
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) card.addView(Widgets.insetDivider(getContext(), 66));
            card.addView(itemRow(items.get(i), inContinue));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Dimen.dp(getContext(), Design.SPACE_PAGE);
        lp.rightMargin = Dimen.dp(getContext(), Design.SPACE_PAGE);
        if (inContinue) lp.topMargin = Dimen.dp(getContext(), Design.SPACE_ITEM);
        card.setLayoutParams(lp);
        return card;
    }

    private LinearLayout heroCard(HomeLogic.Item item) {
        LinearLayout card = Widgets.groupCard(getContext());
        card.addView(itemRow(item, true, true));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Dimen.dp(getContext(), Design.SPACE_PAGE);
        lp.rightMargin = Dimen.dp(getContext(), Design.SPACE_PAGE);
        card.setLayoutParams(lp);
        return card;
    }

    private LinearLayout noResultEntries() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_HORIZONTAL);
        if (typeFilter < 0 || typeFilter == HomeLogic.TYPE_BOOK) {
            TextView book = Widgets.primaryButton(getContext(), "书漫搜索");
            book.setOnClickListener(v -> {
                if (getContext() instanceof MainActivity) {
                    ((MainActivity) getContext()).gotoDiscover();
                }
            });
            row.addView(book);
        }
        if (typeFilter < 0 || typeFilter == HomeLogic.TYPE_VIDEO) {
            TextView video = Widgets.ghostButton(getContext(), "去影视");
            video.setOnClickListener(v -> showPage(PageKeys.VIDEO));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            if (row.getChildCount() > 0) {
                lp.leftMargin = Dimen.dp(getContext(), Design.SPACE_ITEM);
            }
            row.addView(video, lp);
        }
        if (typeFilter < 0 || typeFilter == HomeLogic.TYPE_MUSIC) {
            TextView music = Widgets.ghostButton(getContext(), "去音乐");
            music.setOnClickListener(v -> showPage(PageKeys.MUSIC));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            if (row.getChildCount() > 0) {
                lp.leftMargin = Dimen.dp(getContext(), Design.SPACE_ITEM);
            }
            row.addView(music, lp);
        }
        return row;
    }

    private LinearLayout quickEntries() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.leftMargin = Dimen.dp(getContext(), Design.SPACE_PAGE);
        rowLp.rightMargin = Dimen.dp(getContext(), Design.SPACE_PAGE);
        rowLp.topMargin = Dimen.dp(getContext(), Design.SPACE_SECTION);
        row.setLayoutParams(rowLp);
        String[] labels = {"书架", "影视", "音乐"};
        int[] icons = {Icons.TAB_SHELF, Icons.TAB_VIDEO, Icons.TAB_MUSIC};
        String[] keys = {PageKeys.BOOKS, PageKeys.VIDEO, PageKeys.MUSIC};
        for (int i = 0; i < labels.length; i++) {
            final String key = keys[i];
            LinearLayout tile = new LinearLayout(getContext());
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(0, Dimen.dp(getContext(), 14), 0,
                    Dimen.dp(getContext(), 12));
            tile.setBackground(Widgets.pressBg(getContext(),
                    Widgets.translucentSurface(), Design.RADIUS_CARD));
            tile.setClickable(true);
            tile.setContentDescription(labels[i]);
            tile.addView(Widgets.iconTile(getContext(), icons[i], Design.accent,
                    Design.accentSoft, 44, 24));
            TextView label = Widgets.text(getContext(), labels[i],
                    Design.TEXT_SUB, Design.textPrimary, true);
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            labelLp.topMargin = Dimen.dp(getContext(), Design.SPACE_SM);
            tile.addView(label, labelLp);
            tile.setOnClickListener(v -> showPage(key));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = Dimen.dp(getContext(), Design.SPACE_ITEM);
            row.addView(tile, lp);
        }
        return row;
    }

    private void renderEmpty() {
        Context ctx = getContext();
        LinearLayout empty = Widgets.emptyState(ctx, Icons.TAB_HOME, "暂无内容", null);
        int inset = Dimen.dp(ctx, Design.SPACE_PAGE);
        empty.setPadding(inset, inset, inset, inset);
        listRoot.addView(empty);
        ActionRows buttons = new ActionRows(ctx);
        buttons.balancePairs();
        buttons.setPadding(inset, 0, inset, 0);
        TextView aggregate = Widgets.primaryButton(ctx, "聚合源导入");
        aggregate.setOnClickListener(v -> MinePage.startAggregateImport(ctx));
        buttons.addView(aggregate);
        TextView books = Widgets.ghostButton(ctx, "去书架");
        books.setOnClickListener(v -> showPage(PageKeys.BOOKS));
        buttons.addView(books);
        TextView video = Widgets.ghostButton(ctx, "导入影视源");
        video.setOnClickListener(v -> ctx.startActivity(new Intent(ctx, VideoSourcesActivity.class)));
        buttons.addView(video);
        TextView music = Widgets.ghostButton(ctx, "去音乐");
        music.setOnClickListener(v -> showPage(PageKeys.MUSIC));
        buttons.addView(music);
        listRoot.addView(buttons, new LinearLayout.LayoutParams(-1, -2));
    }

    private void showPage(String key) {
        if (getContext() instanceof MainActivity) {
            ((MainActivity) getContext()).showPageKey(key);
        }
    }

    private TextView sectionHeader(String section) {
        TextView view = Widgets.text(getContext(),
                HomeLogic.sectionTitle(section), 17f,
                Design.textPrimary, true);
        view.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE),
                Dimen.dp(getContext(), 22),
                Dimen.dp(getContext(), Design.SPACE_PAGE),
                Dimen.dp(getContext(), 10));
        view.setOnLongClickListener(v -> {
            showSectionMenu(section);
            return true;
        });
        return view;
    }

    public void openEditMenu() {
        showEditMenu();
    }

    public void focusSearch() {
        if (searchInput == null) return;
        searchInput.requestFocus();
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getContext()
                        .getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(searchInput,
                    android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        }
        renderHistory();
    }

    private List<String> searchHistory() {
        return HomeLogic.parseSearchHistory(
                Prefs.getString(getContext(), PREF_SEARCH_HISTORY, ""));
    }

    private void recordSearchHistory() {
        String q = query();
        if (q.isEmpty()) return;
        Prefs.putString(getContext(), PREF_SEARCH_HISTORY,
                HomeLogic.joinSearchHistory(
                        HomeLogic.addSearchHistory(searchHistory(), q)));
    }

    private void renderHistory() {
        if (historyScroll == null || historyRow == null) return;
        List<String> history = searchHistory();
        boolean show = query().isEmpty() && !history.isEmpty()
                && searchInput != null && searchInput.hasFocus();
        historyScroll.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        historyRow.removeAllViews();
        for (int i = 0; i < history.size(); i++) {
            final String value = history.get(i);
            TextView chip = Widgets.chip(getContext(), value, false);
            chip.setContentDescription("搜索 " + value);
            chip.setOnClickListener(v -> {
                searchInput.setText(value);
                searchInput.setSelection(value.length());
                recordSearchHistory();
                render();
            });
            chip.setOnLongClickListener(v -> {
                Prefs.putString(getContext(), PREF_SEARCH_HISTORY,
                        HomeLogic.joinSearchHistory(HomeLogic
                                .removeSearchHistory(searchHistory(), value)));
                renderHistory();
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = Dimen.dp(getContext(), Design.SPACE_SM);
            historyRow.addView(chip, lp);
        }
        TextView clear = Widgets.chip(getContext(), "清空", false);
        clear.setOnClickListener(v -> {
            Prefs.putString(getContext(), PREF_SEARCH_HISTORY, "");
            renderHistory();
        });
        LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        clearLp.leftMargin = Dimen.dp(getContext(), Design.SPACE_SM);
        historyRow.addView(clear, clearLp);
    }

    private View coverFor(HomeLogic.Item item, java.util.function.Consumer<android.graphics.Bitmap> tint) {
        if (item.type == HomeLogic.TYPE_PLAYLIST
                && item.coverTracks != null && !item.coverTracks.isEmpty()) {
            MusicUi.MosaicCoverView mosaic =
                    new MusicUi.MosaicCoverView(getContext());
            mosaic.setTracks(item.coverTracks);
            return mosaic;
        } else if (item.type == HomeLogic.TYPE_MUSIC
                || item.type == HomeLogic.TYPE_PLAYLIST) {
            MusicUi.CoverView cover = new MusicUi.CoverView(getContext());
            MusicTrack track = new MusicTrack();
            track.id = item.trackId;
            track.title = item.title;
            track.artist = item.subtitle;
            track.coverUrl = item.coverUrl;
            track.sourceKey = item.sourceKey;
            track.uri = item.uri;
            track.kind = item.kind;
            cover.setBitmapListener(tint);
            cover.setTrack(track);
            return cover;
        } else if (item.type == HomeLogic.TYPE_VIDEO) {
            VideoPosterView poster = new VideoPosterView(getContext());
            poster.setBitmapListener(tint);
            poster.setPoster(item.coverUrl, item.title);
            return poster;
        } else {
            CoverView cover = new CoverView(getContext());
            Book book = new Book();
            book.id = item.bookId;
            book.name = item.title;
            book.author = item.subtitle;
            book.coverUrl = item.coverUrl;
            cover.setBitmapListener(tint);
            cover.setBook(book);
            return cover;
        }
    }

    private LinearLayout itemRow(HomeLogic.Item item, boolean inContinue) {
        return itemRow(item, inContinue, false);
    }

    private LinearLayout itemRow(HomeLogic.Item item, boolean inContinue,
                                 boolean hero) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Dimen.dp(getContext(), hero ? 16 : 14),
                Dimen.dp(getContext(), hero ? 16 : 10),
                Dimen.dp(getContext(), 10),
                Dimen.dp(getContext(), hero ? 16 : 10));
        row.setBackground(Widgets.pressBg(getContext(),
                android.graphics.Color.TRANSPARENT, 0));
        int coverH = Dimen.dp(getContext(), hero ? 84 : 52);
        int coverW = item.type == HomeLogic.TYPE_BOOK
                ? coverH * 3 / 4
                : item.type == HomeLogic.TYPE_VIDEO ? coverH * 2 / 3 : coverH;
        row.setContentDescription(item.subtitle == null
                || item.subtitle.isEmpty()
                ? item.title : item.title + " " + item.subtitle);
        if (hero) GlassMotion.tint(row, Design.accent);
        row.addView(coverFor(item, hero ? bitmap ->
                GlassMotion.tint(row, MusicUi.averageColor(bitmap, Design.accent)) : null),
                new LinearLayout.LayoutParams(coverW, coverH));
        LinearLayout texts = new LinearLayout(getContext());
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = Dimen.dp(getContext(), Design.SPACE_ITEM);
        row.addView(texts, textsLp);
        TextView title = Widgets.text(getContext(), item.title,
                hero ? Design.TEXT_HEADING : Design.TEXT_BODY,
                Design.textPrimary, hero);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(title);
        if (item.subtitle != null && !item.subtitle.isEmpty()) {
            TextView sub = Widgets.text(getContext(), item.subtitle, Design.TEXT_SUB,
                    Design.textSecondary, false);
            sub.setSingleLine(true);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = Dimen.dp(getContext(), 3);
            texts.addView(sub, subLp);
        }
        if ((hero || inContinue) && !item.progressLabel.isEmpty()) {
            TextView status = Widgets.text(getContext(), item.progressLabel, Design.TEXT_SUB,
                    Design.accent, true);
            status.setSingleLine(true);
            status.setEllipsize(android.text.TextUtils.TruncateAt.END);
            texts.addView(status);
            if (item.progress >= 0) {
                android.widget.ProgressBar progress = new android.widget.ProgressBar(getContext(),
                        null, android.R.attr.progressBarStyleHorizontal);
                progress.setProgressTintList(android.content.res.ColorStateList.valueOf(Design.accent));
                progress.setProgress(item.progress);
                texts.addView(progress, new LinearLayout.LayoutParams(-1, Dimen.dp(getContext(), 8)));
            }
        }
        if (hero && item.type != HomeLogic.TYPE_BOOK) {
            ImageView play = new ImageView(getContext());
            play.setImageDrawable(Icons.ofFilled(getContext(), Icons.PLAY,
                    Design.accent, 28));
            int playSize = Dimen.dp(getContext(), 48);
            play.setContentDescription("继续播放 " + item.title);
            play.setBackground(Widgets.glassPillBg(getContext()));
            play.setOnClickListener(v -> resume(item));
            row.addView(play, new LinearLayout.LayoutParams(playSize, playSize));
        }
        ImageView chevron = new ImageView(getContext());
        chevron.setImageDrawable(Icons.of(getContext(), Icons.CHEVRON_RIGHT,
                Design.textTertiary, 20));
        int chevronSize = Dimen.dp(getContext(), 32);
        row.addView(chevron, new LinearLayout.LayoutParams(chevronSize, chevronSize));
        row.setOnClickListener(v -> openItem(item));
        if (inContinue) {
            row.setOnLongClickListener(v -> {
                GlassDialog.menu(getContext(), item.title,
                        new String[]{"从继续中隐藏"}, which -> {
                    java.util.Map<String, Long> hidden = HomeLogic.parseHiddenItems(
                            Prefs.getString(getContext(), PREF_HIDDEN_ITEMS, ""));
                    hidden.put(item.key, Math.max(item.time,
                            System.currentTimeMillis()));
                    Prefs.putString(getContext(), PREF_HIDDEN_ITEMS,
                            HomeLogic.joinHiddenItems(hidden));
                    reload();
                });
                return true;
            });
        }
        return row;
    }

    private void openItem(HomeLogic.Item item) {
        recordSearchHistory();
        if (item.openResult != null) {
            item.openResult.run();
        } else if (item.type == HomeLogic.TYPE_BOOK) {
            ReaderRouter.open(getContext(), item.bookId);
        } else if (item.type == HomeLogic.TYPE_VIDEO) {
            Intent intent = new Intent(getContext(), VideoDetailActivity.class);
            intent.putExtra(VideoDetailActivity.EXTRA_SITE_KEY, item.siteKey);
            intent.putExtra(VideoDetailActivity.EXTRA_VOD_ID, item.vodId);
            intent.putExtra(VideoDetailActivity.EXTRA_NAME, item.title);
            intent.putExtra(VideoDetailActivity.EXTRA_PIC, item.coverUrl);
            getContext().startActivity(intent);
        } else if (item.type == HomeLogic.TYPE_PLAYLIST) {
            if (getContext() instanceof MainActivity) {
                ((MainActivity) getContext()).showMusicPlaylist(item.playlistId);
            }
        } else {
            openMusic(item);
        }
    }

    private void openMusic(HomeLogic.Item item) {
        MusicPlayer.State state = MusicPlayer.state();
        if (state.hasQueue() && state.current != null) {
            List<Long> liveIds = new ArrayList<>();
            for (MusicTrack track : state.queueTracks) liveIds.add(track.id);
            int index = HomeLogic.queueRestoreIndex(liveIds, state.queueIndex,
                    item.trackId);
            if (index >= 0) {
                if (index == state.queueIndex) {
                    if (!state.playing) MusicPlayer.toggle(getContext());
                } else {
                    MusicPlayer.jumpTo(getContext(), index);
                }
                return;
            }
        }
        final Context ctx = getContext().getApplicationContext();
        final long trackId = item.trackId;
        App.io().execute(() -> {
            MusicDao.QueueSnapshot snap = null;
            try {
                snap = new MusicDao(ctx).loadQueue();
            } catch (Exception ignored) {
            }
            final MusicDao.QueueSnapshot snapshot = snap;
            App.onMain(() -> {
                if (snapshot != null) {
                    int currentIndex = -1;
                    for (int i = 0; i < snapshot.entryIds.size(); i++) {
                        if (snapshot.entryIds.get(i) == snapshot.currentEntryId) {
                            currentIndex = i;
                            break;
                        }
                    }
                    int index = HomeLogic.queueRestoreIndex(snapshot.trackIds,
                            currentIndex, trackId);
                    if (index >= 0) {
                        long position = index == currentIndex
                                ? snapshot.positionMs : 0;
                        MusicPlayer.playQueueAt(getContext(),
                                snapshot.trackIds, index, position);
                        return;
                    }
                }
                List<Long> ids = new ArrayList<>();
                ids.add(trackId);
                MusicPlayer.playQueue(getContext(), ids, 0);
            });
        });
    }

    private void showEditMenu() {
        List<String> order = HomeLogic.allSectionsInOrder(
                Prefs.getString(getContext(), PREF_ORDER, ""));
        Set<String> hidden = new HashSet<>(HomeLogic.parseCsv(
                Prefs.getString(getContext(), PREF_HIDDEN, "")));
        List<String> labels = new ArrayList<>();
        for (String section : order) {
            labels.add(HomeLogic.sectionTitle(section)
                    + (hidden.contains(section) ? "（已隐藏）" : ""));
        }
        labels.add("恢复默认");
        GlassDialog.menu(getContext(), "编辑首页",
                labels.toArray(new String[0]), which -> {
                    if (which == labels.size() - 1) {
                        Prefs.putString(getContext(), PREF_ORDER, "");
                        Prefs.putString(getContext(), PREF_HIDDEN, "");
                        Prefs.putString(getContext(), PREF_HIDDEN_ITEMS, "");
                        reload();
                        return;
                    }
                    showSectionMenu(order.get(which));
                });
    }

    private void showSectionMenu(String section) {
        List<String> order = HomeLogic.allSectionsInOrder(
                Prefs.getString(getContext(), PREF_ORDER, ""));
        Set<String> hidden = new HashSet<>(HomeLogic.parseCsv(
                Prefs.getString(getContext(), PREF_HIDDEN, "")));
        int index = order.indexOf(section);
        if (index < 0) return;
        String[] actions = {hidden.contains(section) ? "显示" : "隐藏",
                "上移", "下移"};
        GlassDialog.menu(getContext(),
                HomeLogic.sectionTitle(section), actions, action -> {
                    if (action == 0) {
                        if (hidden.contains(section)) {
                            hidden.remove(section);
                        } else {
                            List<String> visible = HomeLogic.visibleSections(
                                    Prefs.getString(getContext(), PREF_ORDER, ""),
                                    Prefs.getString(getContext(), PREF_HIDDEN, ""));
                            if (!HomeLogic.canHideSection(visible, section)) {
                                Widgets.toast(getContext(), "至少保留一个板块");
                                return;
                            }
                            hidden.add(section);
                        }
                        Prefs.putString(getContext(), PREF_HIDDEN,
                                HomeLogic.joinCsv(new ArrayList<>(hidden)));
                    } else {
                        int delta = action == 1 ? -1 : 1;
                        if (index + delta < 0 || index + delta >= order.size()) {
                            Widgets.toast(getContext(),
                                    delta < 0 ? "已在最前" : "已在最后");
                            return;
                        }
                        List<String> moved = HomeLogic.move(order, index, delta);
                        Prefs.putString(getContext(), PREF_ORDER,
                                HomeLogic.joinCsv(moved));
                    }
                    render();
                });
    }
}
