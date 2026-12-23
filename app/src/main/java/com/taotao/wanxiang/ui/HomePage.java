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
    private EditText searchInput;
    private final TextView[] filterChips = new TextView[FILTERS.length];
    private int typeFilter = -1;
    private List<HomeLogic.Item> continueItems = new ArrayList<>();
    private List<HomeLogic.Item> favoriteItems = new ArrayList<>();
    private List<HomeLogic.Item> recentItems = new ArrayList<>();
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
                    bottomSpacePx + Dimen.dp(getContext(), Design.BOTTOM_CLEARANCE));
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
        final Context ctx = getContext().getApplicationContext();
        App.io().execute(() -> {
            List<HomeLogic.Item> continueRaw = new ArrayList<>();
            List<HomeLogic.Item> favorites = new ArrayList<>();
            List<HomeLogic.Item> pool = new ArrayList<>();
            boolean any = false;
            try {
                for (Book book : new BookDao(ctx).listAll()) {
                    any = true;
                    HomeLogic.Item item = bookItem(book);
                    pool.add(item);
                    if (book.lastReadTime > 0) continueRaw.add(item);
                }
            } catch (Exception ignored) {
            }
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
            List<HomeLogic.Item> recentRaw = new ArrayList<>();
            try {
                MusicDao musicDao = new MusicDao(ctx);
                List<MusicTrack> recent = musicDao.listRecentPlayed(10);
                if (!recent.isEmpty()) {
                    any = true;
                    continueRaw.add(musicItem(recent.get(0)));
                    for (MusicTrack track : recent) {
                        recentRaw.add(musicItem(track));
                    }
                }
                for (MusicTrack track : musicDao.listTracks()) {
                    any = true;
                    pool.add(musicItem(track));
                }
                for (MusicTrack track : musicDao.listLiked()) {
                    favorites.add(musicItem(track));
                }
                for (MusicDao.Playlist playlist : musicDao.listPlaylists()) {
                    any = true;
                    pool.add(playlistItem(musicDao, playlist));
                }
            } catch (Exception ignored) {
            }
            java.util.Map<String, Long> hiddenItems = HomeLogic.parseHiddenItems(
                    Prefs.getString(ctx, PREF_HIDDEN_ITEMS, ""));
            final List<HomeLogic.Item> continueFinal =
                    HomeLogic.continueVisible(continueRaw, hiddenItems, 8);
            final List<HomeLogic.Item> recentFinal =
                    HomeLogic.recentExcluding(recentRaw, continueFinal, 10);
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
                continueItems = continueFinal;
                recentItems = recentFinal;
                favoriteItems = favoritesFinal;
                searchPool = poolFinal;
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
        item.finished = HomeLogic.isBookFinished(book.totalChapters,
                book.lastChapterIndex);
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
        item.finished = HomeLogic.isVideoFinished(entry.positionMs,
                entry.durationMs);
        return item;
    }

    private HomeLogic.Item musicItem(MusicTrack track) {
        HomeLogic.Item item = new HomeLogic.Item();
        item.type = HomeLogic.TYPE_MUSIC;
        item.key = "music:" + track.sourceKey;
        item.title = track.displayTitle();
        item.subtitle = track.displayArtist();
        item.coverUrl = track.coverUrl == null ? "" : track.coverUrl;
        item.time = Math.max(track.lastPlayedAt, track.likedAt);
        item.trackId = track.id;
        item.sourceKey = track.sourceKey == null ? "" : track.sourceKey;
        item.uri = track.uri == null ? "" : track.uri;
        item.kind = track.kind;
        return item;
    }

    private HomeLogic.Item playlistItem(MusicDao dao, MusicDao.Playlist playlist) {
        HomeLogic.Item item = new HomeLogic.Item();
        item.type = HomeLogic.TYPE_PLAYLIST;
        item.key = "playlist:" + playlist.id;
        item.title = playlist.name == null ? "" : playlist.name;
        item.subtitle = "歌单";
        item.time = playlist.updateTime;
        item.playlistId = playlist.id;
        try {
            List<MusicTrack> tracks = dao.playlistCoverTracks(playlist.id, 12);
            item.coverTracks = tracks;
            if (!tracks.isEmpty()) {
                MusicTrack first = tracks.get(0);
                item.coverUrl = first.coverUrl == null ? "" : first.coverUrl;
                item.sourceKey = first.sourceKey == null ? "" : first.sourceKey;
                item.uri = first.uri == null ? "" : first.uri;
                item.kind = first.kind;
                item.trackId = first.id;
            }
        } catch (Exception ignored) {
        }
        return item;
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
            List<HomeLogic.Item> results =
                    HomeLogic.filterSearch(searchPool, q, typeFilter);
            if (results.isEmpty()) {
                listRoot.addView(Widgets.emptyState(getContext(), Icons.SEARCH,
                        UiCopy.noResult(q), null));
                listRoot.addView(noResultEntries());
                return;
            }
            listRoot.addView(groupedRows(results, false));
            return;
        }
        if (!hasAnyContent) {
            renderEmpty();
            return;
        }
        List<String> sections = HomeLogic.visibleSections(
                Prefs.getString(getContext(), PREF_ORDER, ""),
                Prefs.getString(getContext(), PREF_HIDDEN, ""));
        boolean rendered = false;
        for (String section : sections) {
            List<HomeLogic.Item> items;
            if (HomeLogic.SECTION_CONTINUE.equals(section)) {
                items = continueItems;
            } else if (HomeLogic.SECTION_RECENT.equals(section)) {
                items = recentItems;
            } else {
                items = favoriteItems;
            }
            if (items.isEmpty()) continue;
            rendered = true;
            listRoot.addView(sectionHeader(section));
            if (HomeLogic.SECTION_CONTINUE.equals(section)) {
                listRoot.addView(heroCard(items.get(0)));
                if (items.size() > 1) {
                    listRoot.addView(groupedRows(
                            items.subList(1, items.size()), true));
                }
            } else {
                listRoot.addView(groupedRows(items, false));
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
            TextView music = Widgets.ghostButton(getContext(), "添加音乐");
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
        listRoot.addView(Widgets.emptyState(getContext(), Icons.TAB_HOME,
                "暂无内容", "导入书籍、添加音乐或影视源后，这里会汇总你的最近使用"));
        LinearLayout buttons = new LinearLayout(getContext());
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView importBook = Widgets.primaryButton(getContext(), "导入书籍");
        importBook.setOnClickListener(v -> showPage(PageKeys.BOOKS));
        buttons.addView(importBook);
        TextView addMusic = Widgets.ghostButton(getContext(), "添加音乐");
        addMusic.setOnClickListener(v -> showPage(PageKeys.MUSIC));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Dimen.dp(getContext(), Design.SPACE_ITEM);
        buttons.addView(addMusic, lp);
        TextView importVideo = Widgets.ghostButton(getContext(), "导入影视源");
        importVideo.setOnClickListener(v -> getContext().startActivity(
                new Intent(getContext(), VideoSourcesActivity.class)));
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp2.leftMargin = Dimen.dp(getContext(), Design.SPACE_ITEM);
        buttons.addView(importVideo, lp2);
        listRoot.addView(buttons);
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
        if (item.type == HomeLogic.TYPE_PLAYLIST
                && item.coverTracks != null && !item.coverTracks.isEmpty()) {
            MusicUi.MosaicCoverView mosaic =
                    new MusicUi.MosaicCoverView(getContext());
            mosaic.setTracks(item.coverTracks);
            row.addView(mosaic, new LinearLayout.LayoutParams(coverW, coverH));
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
            cover.setTrack(track);
            row.addView(cover, new LinearLayout.LayoutParams(coverW, coverH));
        } else if (item.type == HomeLogic.TYPE_VIDEO) {
            VideoPosterView poster = new VideoPosterView(getContext());
            poster.setPoster(item.coverUrl, item.title);
            row.addView(poster, new LinearLayout.LayoutParams(coverW, coverH));
        } else {
            CoverView cover = new CoverView(getContext());
            Book book = new Book();
            book.id = item.bookId;
            book.name = item.title;
            book.author = item.subtitle;
            book.coverUrl = item.coverUrl;
            cover.setBook(book);
            row.addView(cover, new LinearLayout.LayoutParams(coverW, coverH));
        }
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
        if (hero && item.type != HomeLogic.TYPE_BOOK) {
            ImageView play = new ImageView(getContext());
            play.setImageDrawable(Icons.ofFilled(getContext(), Icons.PLAY,
                    Design.accent, 28));
            int playSize = Dimen.dp(getContext(), 40);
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
        if (item.type == HomeLogic.TYPE_BOOK) {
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
