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
import com.taotao.wanxiang.video.VideoDetailActivity;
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
    private List<HomeLogic.Item> searchPool = new ArrayList<>();
    private boolean hasAnyContent;
    private Runnable pendingSearch;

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
        ImageView editButton = com.taotao.wanxiang.music.MusicUi.iconButton(
                ctx, Icons.EDIT, "编辑首页", 48);
        editButton.setOnClickListener(v -> showEditMenu());
        titleRow.addView(editButton);
        header.addView(titleRow);

        searchInput = new EditText(ctx);
        searchInput.setHint("搜索书、影视、音乐");
        searchInput.setSingleLine(true);
        searchInput.setTextSize(Design.TEXT_BODY);
        searchInput.setTextColor(Design.textPrimary);
        searchInput.setHintTextColor(Design.textTertiary);
        searchInput.setBackground(Widgets.chipBg(ctx, false));
        searchInput.setPadding(Dimen.dp(ctx, Design.SPACE_ITEM), Dimen.dp(ctx, 10),
                Dimen.dp(ctx, Design.SPACE_ITEM), Dimen.dp(ctx, 10));
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        searchLp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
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
        filterLp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
        header.addView(filterRow, filterLp);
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
    public void onShown() {
        reload();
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
            try {
                MusicDao musicDao = new MusicDao(ctx);
                List<MusicTrack> recent = musicDao.listRecentPlayed(1);
                if (!recent.isEmpty()) {
                    any = true;
                    continueRaw.add(musicItem(recent.get(0)));
                }
                for (MusicTrack track : musicDao.listTracks()) {
                    any = true;
                    pool.add(musicItem(track));
                }
                for (MusicTrack track : musicDao.listLiked()) {
                    favorites.add(musicItem(track));
                }
            } catch (Exception ignored) {
            }
            Set<String> hiddenItems = new HashSet<>(HomeLogic.parseCsv(
                    Prefs.getString(ctx, PREF_HIDDEN_ITEMS, "")));
            List<HomeLogic.Item> visibleContinue = new ArrayList<>();
            for (HomeLogic.Item item : continueRaw) {
                if (!hiddenItems.contains(item.key)) visibleContinue.add(item);
            }
            final List<HomeLogic.Item> continueFinal =
                    HomeLogic.dedupeContinue(visibleContinue, 8);
            final List<HomeLogic.Item> favoritesFinal =
                    HomeLogic.sortByTimeDesc(favorites);
            final List<HomeLogic.Item> poolFinal =
                    HomeLogic.dedupeContinue(pool, 0);
            final boolean anyFinal = any;
            App.onMain(() -> {
                if (generation != loadGeneration.get()) return;
                continueItems = continueFinal;
                favoriteItems = favoritesFinal;
                searchPool = poolFinal;
                hasAnyContent = anyFinal;
                render();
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
        return item;
    }

    private void render() {
        if (listRoot == null) return;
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
                        "没有找到", ""));
                return;
            }
            for (HomeLogic.Item item : results) listRoot.addView(itemRow(item, false));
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
            List<HomeLogic.Item> items = HomeLogic.SECTION_CONTINUE.equals(section)
                    ? continueItems : favoriteItems;
            if (items.isEmpty()) continue;
            rendered = true;
            listRoot.addView(sectionHeader(HomeLogic.sectionTitle(section)));
            for (int i = 0; i < items.size(); i++) {
                listRoot.addView(itemRow(items.get(i),
                        HomeLogic.SECTION_CONTINUE.equals(section)));
            }
        }
        if (!rendered) renderEmpty();
    }

    private void renderEmpty() {
        listRoot.addView(Widgets.emptyState(getContext(), Icons.TAB_HOME,
                "万象还空着", ""));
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

    private TextView sectionHeader(String title) {
        TextView view = Widgets.text(getContext(), title, Design.TEXT_HEADING,
                Design.textPrimary, true);
        view.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE),
                Dimen.dp(getContext(), Design.SPACE_SECTION),
                Dimen.dp(getContext(), Design.SPACE_PAGE),
                Dimen.dp(getContext(), Design.SPACE_SM));
        return view;
    }

    private LinearLayout itemRow(HomeLogic.Item item, boolean inContinue) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE),
                Dimen.dp(getContext(), 8), Dimen.dp(getContext(), Design.SPACE_PAGE),
                Dimen.dp(getContext(), 8));
        row.setBackground(Widgets.pressBg(getContext(),
                android.graphics.Color.TRANSPARENT, 0));
        int size = Dimen.dp(getContext(), 48);
        if (item.type == HomeLogic.TYPE_MUSIC) {
            MusicUi.CoverView cover = new MusicUi.CoverView(getContext());
            MusicTrack track = new MusicTrack();
            track.id = item.trackId;
            track.title = item.title;
            track.artist = item.subtitle;
            track.coverUrl = item.coverUrl;
            cover.setTrack(track);
            row.addView(cover, new LinearLayout.LayoutParams(size, size));
        } else {
            ImageView icon = new ImageView(getContext());
            icon.setImageDrawable(Icons.of(getContext(),
                    item.type == HomeLogic.TYPE_VIDEO
                            ? Icons.TAB_VIDEO : Icons.TAB_SHELF,
                    Design.textSecondary, 28));
            row.addView(icon, new LinearLayout.LayoutParams(size, size));
        }
        LinearLayout texts = new LinearLayout(getContext());
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = Dimen.dp(getContext(), Design.SPACE_ITEM);
        row.addView(texts, textsLp);
        TextView title = Widgets.text(getContext(), item.title, Design.TEXT_BODY,
                Design.textPrimary, false);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(title);
        if (item.subtitle != null && !item.subtitle.isEmpty()) {
            TextView sub = Widgets.text(getContext(), item.subtitle, Design.TEXT_SUB,
                    Design.textSecondary, false);
            sub.setSingleLine(true);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            texts.addView(sub);
        }
        row.setOnClickListener(v -> openItem(item));
        if (inContinue) {
            row.setOnLongClickListener(v -> {
                GlassDialog.menu(getContext(), item.title,
                        new String[]{"从继续中隐藏"}, which -> {
                    List<String> hidden = HomeLogic.parseCsv(
                            Prefs.getString(getContext(), PREF_HIDDEN_ITEMS, ""));
                    if (!hidden.contains(item.key)) hidden.add(item.key);
                    Prefs.putString(getContext(), PREF_HIDDEN_ITEMS,
                            HomeLogic.joinCsv(hidden));
                    reload();
                });
                return true;
            });
        }
        return row;
    }

    private void openItem(HomeLogic.Item item) {
        if (item.type == HomeLogic.TYPE_BOOK) {
            ReaderRouter.open(getContext(), item.bookId);
        } else if (item.type == HomeLogic.TYPE_VIDEO) {
            Intent intent = new Intent(getContext(), VideoDetailActivity.class);
            intent.putExtra(VideoDetailActivity.EXTRA_SITE_KEY, item.siteKey);
            intent.putExtra(VideoDetailActivity.EXTRA_VOD_ID, item.vodId);
            intent.putExtra(VideoDetailActivity.EXTRA_NAME, item.title);
            intent.putExtra(VideoDetailActivity.EXTRA_PIC, item.coverUrl);
            getContext().startActivity(intent);
        } else {
            List<Long> ids = new ArrayList<>();
            ids.add(item.trackId);
            MusicPlayer.playQueue(getContext(), ids, 0);
        }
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
                    String section = order.get(which);
                    String[] actions = {hidden.contains(section) ? "显示" : "隐藏",
                            "上移", "下移"};
                    GlassDialog.menu(getContext(),
                            HomeLogic.sectionTitle(section), actions, action -> {
                                if (action == 0) {
                                    if (hidden.contains(section)) {
                                        hidden.remove(section);
                                    } else {
                                        hidden.add(section);
                                    }
                                    Prefs.putString(getContext(), PREF_HIDDEN,
                                            HomeLogic.joinCsv(
                                                    new ArrayList<>(hidden)));
                                } else {
                                    List<String> moved = HomeLogic.move(order, which,
                                            action == 1 ? -1 : 1);
                                    Prefs.putString(getContext(), PREF_ORDER,
                                            HomeLogic.joinCsv(moved));
                                }
                                render();
                            });
                });
    }
}
